package de.herzchronik.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import de.herzchronik.R
import de.herzchronik.data.AppLocale
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

data class FoundDevice(val name: String?, val address: String, val bonded: Boolean = false)

data class BleUiState(
    val status: String = "",
    /** Ein BLE-Scan läuft gerade (automatische Suche oder Geräteliste). */
    val scanning: Boolean = false,
    val connected: Boolean = false,
    /** Automatische Dauersuche ist aktiv. */
    val auto: Boolean = false,
    /** Treffer der Geräteliste (nur gefüllt, solange der Auswahldialog offen ist). */
    val found: List<FoundDevice> = emptyList(),
    /** Dienste und Eigenschaften des Geräts bei der letzten Verbindung (zur Diagnose). */
    val deviceInfo: String = "",
    /** Ergebnis des letzten Versuchs, die Uhr des Geräts zu stellen. */
    val clockStatus: String = "",
    /** Zuletzt gelesener Akkustand des Messgeräts in Prozent (0..100). */
    val batteryPercent: Int? = null,
)

/** Zeit-Eigenschaft des Geräts, in die die Handyzeit geschrieben werden kann. */
private class ClockTarget(val ch: BluetoothGattCharacteristic, val kind: Int)

/**
 * BLE-Client für Blutdruckmessgeräte mit dem standardisierten Blood Pressure Service (0x1810).
 *
 * Das Gerät lässt sich nicht koppeln und stellt seine Daten erst nach einer abgeschlossenen
 * Messung ungekoppelt bereit. Deshalb gilt:
 *  - Solange die automatische Suche läuft (App im Vordergrund), scannt die App dauerhaft.
 *  - Sobald das gewählte Gerät (Adresse oder Name) oder, falls noch keines gewählt ist, ein Gerät
 *    mit Blutdruckdienst gesendet wird, verbindet sich die App direkt (ohne Kopplung/Bonding).
 *  - Nach der Übertragung wird getrennt und weitergesucht; kurz danach wird das Gerät ignoriert,
 *    damit dieselben Daten nicht gleich erneut abgeholt werden.
 *
 * Empfangene Messwerte kommen über [measurements].
 */
@SuppressLint("MissingPermission")
class BpBleManager(private val context: Context) {

    companion object {
        private fun uuid16(v: Int): UUID = UUID.fromString(String.format("%08x-0000-1000-8000-00805f9b34fb", v))
        val BP_SERVICE: UUID = uuid16(0x1810)
        val BP_MEASUREMENT: UUID = uuid16(0x2A35)
        val RACP: UUID = uuid16(0x2A52)
        val CCCD: UUID = uuid16(0x2902)
        val CURRENT_TIME_SERVICE: UUID = uuid16(0x1805)
        val CURRENT_TIME: UUID = uuid16(0x2A2B)
        val DATE_TIME: UUID = uuid16(0x2A08)
        val BATTERY_SERVICE: UUID = uuid16(0x180F)
        val BATTERY_LEVEL: UUID = uuid16(0x2A19)
        private val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")

        private const val CONNECT_TIMEOUT_MS = 15_000L
        private const val DATA_TIMEOUT_MS = 20_000L
        private const val FINISH_DELAY_MS = 4_000L
        private const val FINISH_AFTER_RACP_MS = 1_500L
        private const val COOLDOWN_AFTER_DATA_MS = 20_000L
        private const val COOLDOWN_NO_RECORDS_MS = 10_000L
        private const val COOLDOWN_NO_SERVICE_MS = 60_000L
        private const val RESCAN_DELAY_MS = 1_000L
        private const val SCAN_RETRY_MS = 30_000L
        private const val NEW_DEVICE_REPEAT_MS = 10 * 60_000L
    }

    private fun str(resId: Int, vararg args: Any): String =
        AppLocale.wrap(context).getString(resId, *args)

    private val prefs = context.getSharedPreferences("herzchronik", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        BleUiState(
            status = str(R.string.ble_status_off),
            deviceInfo = prefs.getString("last_device_info", "").orEmpty(),
            batteryPercent = prefs.getInt("last_battery_percent", -1).takeIf { it in 0..100 },
        ),
    )
    val state: StateFlow<BleUiState> = _state.asStateFlow()

    private val _measurements = MutableSharedFlow<RawMeasurement>(extraBufferCapacity = 64)
    val measurements: SharedFlow<RawMeasurement> = _measurements

    /**
     * Ein noch unbekanntes Blutdruckgerät (sendet den Dienst 0x1810) wurde gesehen. Die App verbindet
     * sich damit NICHT, bevor es als bekanntes Gerät bestätigt wurde. Pro Gerät höchstens alle 10 Minuten.
     */
    private val _newDevices = MutableSharedFlow<FoundDevice>(extraBufferCapacity = 4)
    val newDevices: SharedFlow<FoundDevice> = _newDevices

    /** Name des Geräts der letzten Verbindung (für den Health-Connect-Eintrag). */
    var lastDeviceName: String? = null
        private set

    private val handler = Handler(Looper.getMainLooper())
    private val adapter: BluetoothAdapter? =
        context.getSystemService(BluetoothManager::class.java)?.adapter

    private var gatt: BluetoothGatt? = null
    private var autoOn = false
    private var dialogScan = false
    private var scanRunning = false
    private var known: List<FoundDevice> = emptyList()
    private var uiVisible = false
    private val askedAt = mutableMapOf<String, Long>()
    private var cooldownUntil = 0L
    private var sessionGotData = false
    private var clockSync = false

    // ---------- Öffentliche Steuerung (immer vom Hauptthread) ----------

    /** Wenn an, wird bei jeder Verbindung die Handyzeit in die Uhr des Geräts geschrieben (falls möglich). */
    fun setClockSync(enabled: Boolean) {
        clockSync = enabled
    }

    /** Bekannte Geräte: nur mit diesen verbindet sich die App automatisch. */
    fun setKnown(devices: List<FoundDevice>) {
        known = devices
        if (scanRunning) restartScan() // Scan-Filter neu setzen
    }

    /** Oberfläche sichtbar: schneller scannen; nur im Hintergrund (Dienst): stromsparender. */
    fun setUiVisible(visible: Boolean) {
        if (uiVisible == visible) return
        uiVisible = visible
        if (scanRunning) restartScan()
    }

    /** Startet die Dauersuche (idempotent). */
    fun startAuto() {
        autoOn = true
        _state.update { it.copy(auto = true) }
        refreshScan()
    }

    /** Beendet Dauersuche und eine laufende Verbindung. */
    fun stopAuto() {
        autoOn = false
        val off = str(R.string.ble_status_off)
        if (gatt != null) endSession(off, 0)
        refreshScan()
        _state.update { it.copy(auto = false, status = off) }
    }

    /** Geräteliste: zeigt Geräte in der Nähe an, solange der Dialog offen ist. */
    fun startScan() {
        dialogScan = true
        _state.update { it.copy(found = emptyList()) }
        restartScan() // ohne Filter, damit alle Geräte erscheinen
    }

    fun stopScan() {
        dialogScan = false
        restartScan() // zurück zum gefilterten Scan (oder aus)
    }

    fun close() {
        autoOn = false
        dialogScan = false
        handler.removeCallbacksAndMessages(null)
        gatt?.let {
            try {
                it.disconnect()
                it.close()
            } catch (_: Exception) {
            }
        }
        gatt = null
        stopScanInternal()
    }

    // ---------- Scan ----------

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val dev = result.device
            val name = result.scanRecord?.deviceName ?: dev.name

            if (dialogScan && !name.isNullOrBlank()) {
                _state.update { s ->
                    if (s.found.any { it.address == dev.address }) s
                    else s.copy(found = s.found + FoundDevice(name, dev.address))
                }
            }

            if (autoOn && gatt == null) {
                val knownMatch = known.firstOrNull { k ->
                    dev.address == k.address || (!k.name.isNullOrBlank() && k.name == name)
                }
                if (knownMatch != null) {
                    if (System.currentTimeMillis() >= cooldownUntil) connectTo(dev, knownMatch.name ?: name)
                } else if (result.scanRecord?.serviceUuids?.any { it.uuid == BP_SERVICE } == true) {
                    // Unbekanntes Blutdruckgerät: nur melden, nicht verbinden.
                    announceNewDevice(FoundDevice(name, dev.address))
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            scanRunning = false
            _state.update { it.copy(scanning = false, status = str(R.string.ble_status_scan_failed, errorCode)) }
            if (autoOn || dialogScan) handler.postDelayed(rescan, SCAN_RETRY_MS)
        }
    }

    private val rescan = Runnable { refreshScan() }

    private fun refreshScan() {
        if ((autoOn || dialogScan) && gatt == null) startScanInternal() else stopScanInternal()
    }

    /** Scan mit geänderter Konfiguration (Filter, Modus) neu starten. */
    private fun restartScan() {
        stopScanInternal()
        refreshScan()
    }

    private fun announceNewDevice(d: FoundDevice) {
        val now = System.currentTimeMillis()
        if (now - (askedAt[d.address] ?: 0L) < NEW_DEVICE_REPEAT_MS) return
        askedAt[d.address] = now
        _newDevices.tryEmit(d)
        _state.update { it.copy(status = str(R.string.ble_status_new_device, d.name ?: d.address)) }
    }

    /**
     * Ohne Filter liefert Android bei ausgeschaltetem Bildschirm keine Scan-Ergebnisse. Deshalb wird
     * nach bekannten Geräten (Adresse, Name) und nach Geräten mit Blutdruckdienst gefiltert.
     * Die Geräteliste (Dialog) scannt ohne Filter.
     */
    private fun buildFilters(): List<ScanFilter>? {
        if (dialogScan) return null
        val filters = mutableListOf<ScanFilter>()
        for (k in known) {
            if (BluetoothAdapter.checkBluetoothAddress(k.address)) {
                filters += ScanFilter.Builder().setDeviceAddress(k.address).build()
            }
            if (!k.name.isNullOrBlank()) filters += ScanFilter.Builder().setDeviceName(k.name).build()
        }
        filters += ScanFilter.Builder().setServiceUuid(ParcelUuid(BP_SERVICE)).build()
        return filters
    }

    private fun startScanInternal() {
        if (scanRunning) return
        val ad = adapter
        if (ad == null || !ad.isEnabled) {
            _state.update { it.copy(status = str(R.string.ble_status_bt_off)) }
            return
        }
        val scanner = ad.bluetoothLeScanner ?: return
        try {
            val mode = if (uiVisible) ScanSettings.SCAN_MODE_LOW_LATENCY else ScanSettings.SCAN_MODE_BALANCED
            scanner.startScan(
                buildFilters(),
                ScanSettings.Builder().setScanMode(mode).build(),
                scanCallback,
            )
            scanRunning = true
            val inCooldown = System.currentTimeMillis() < cooldownUntil
            _state.update {
                it.copy(
                    scanning = true,
                    status = if (autoOn && !inCooldown) str(R.string.ble_status_scanning) else it.status,
                )
            }
        } catch (e: SecurityException) {
            _state.update { it.copy(status = str(R.string.ble_status_perm_missing)) }
        }
    }

    private fun stopScanInternal() {
        if (!scanRunning) return
        try {
            adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
        scanRunning = false
        _state.update { it.copy(scanning = false) }
    }

    // ---------- Verbindung (ohne Kopplung) ----------

    private val connectTimeout = Runnable {
        if (gatt != null && !_state.value.connected) {
            endSession(str(R.string.ble_status_connect_timeout), 0)
        }
    }

    private val dataTimeout = Runnable {
        if (gatt != null && !sessionGotData) {
            endSession(str(R.string.ble_status_no_data), COOLDOWN_NO_RECORDS_MS)
        }
    }

    private val finishSoon = Runnable {
        if (sessionGotData) endSession(str(R.string.ble_status_transferred), COOLDOWN_AFTER_DATA_MS)
        else endSession(str(R.string.ble_status_no_new_records), COOLDOWN_NO_RECORDS_MS)
    }

    private fun scheduleFinish(delayMs: Long) {
        handler.removeCallbacks(finishSoon)
        handler.postDelayed(finishSoon, delayMs)
    }

    private fun connectTo(dev: BluetoothDevice, name: String?) {
        stopScanInternal()
        synchronized(ops) { ops.clear(); busy = false }
        sessionGotData = false
        lastDeviceName = name
        _state.update { it.copy(status = str(R.string.ble_status_connecting)) }
        // autoConnect = false: direkter, schneller Verbindungsaufbau, passend für ein Gerät,
        // das nach der Messung nur kurz sendet. createBond() wird bewusst nie aufgerufen.
        gatt = dev.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        if (gatt == null) {
            endSession(str(R.string.ble_status_connect_failed), 0)
            return
        }
        handler.postDelayed(connectTimeout, CONNECT_TIMEOUT_MS)
    }

    /** Beendet die laufende Verbindung und setzt die Suche nach [cooldownMs] Ignorierzeit fort. */
    private fun endSession(message: String, cooldownMs: Long) {
        handler.removeCallbacks(connectTimeout)
        handler.removeCallbacks(dataTimeout)
        handler.removeCallbacks(finishSoon)
        gatt?.let {
            try {
                it.disconnect()
                it.close()
            } catch (_: Exception) {
            }
        }
        gatt = null
        synchronized(ops) { ops.clear(); busy = false }
        cooldownUntil = System.currentTimeMillis() + cooldownMs
        _state.update { it.copy(connected = false, status = message) }
        val wait = maxOf(cooldownMs, RESCAN_DELAY_MS)
        handler.removeCallbacks(rescan)
        handler.postDelayed(rescan, RESCAN_DELAY_MS)
        handler.postDelayed({
            if (autoOn && gatt == null && !_state.value.connected) {
                _state.update { it.copy(status = str(R.string.ble_status_scanning)) }
            }
        }, wait)
    }

    // ---------- GATT-Operationen nacheinander ausführen ----------

    private val ops = ArrayDeque<(BluetoothGatt) -> Boolean>()
    private var busy = false

    private fun enqueue(op: (BluetoothGatt) -> Boolean) {
        synchronized(ops) { ops.addLast(op) }
        pump()
    }

    private fun pump() {
        val g = gatt ?: return
        val op = synchronized(ops) {
            if (busy || ops.isEmpty()) return
            busy = true
            ops.removeFirst()
        }
        if (!op(g)) {
            synchronized(ops) { busy = false }
            pump()
        }
    }

    private fun opDone() {
        synchronized(ops) { busy = false }
        pump()
    }

    private fun enableIndication(ch: BluetoothGattCharacteristic): (BluetoothGatt) -> Boolean = { g ->
        val indicate = (ch.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
        val value = if (indicate) BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        else BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        val d = ch.getDescriptor(CCCD)
        if (d == null) {
            false
        } else {
            g.setCharacteristicNotification(ch, true)
            writeDescriptor(g, d, value)
        }
    }

    @Suppress("DEPRECATION")
    private fun writeDescriptor(g: BluetoothGatt, d: BluetoothGattDescriptor, value: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(d, value) == BluetoothStatusCodes.SUCCESS
        } else {
            d.value = value
            g.writeDescriptor(d)
        }

    @Suppress("DEPRECATION")
    private fun writeCharacteristic(
        g: BluetoothGatt,
        ch: BluetoothGattCharacteristic,
        value: ByteArray,
        writeType: Int = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
    ): Boolean =
        if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(ch, value, writeType) == BluetoothStatusCodes.SUCCESS
        } else {
            ch.writeType = writeType
            ch.value = value
            g.writeCharacteristic(ch)
        }

    // ---------- Uhr des Geräts stellen ----------

    /** Sucht eine beschreibbare Zeit-Eigenschaft: zuerst "Current Time" (0x2A2B), dann "Date Time" (0x2A08). */
    private fun findClockTarget(g: BluetoothGatt): ClockTarget? {
        fun writable(ch: BluetoothGattCharacteristic) =
            (ch.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or
                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) != 0

        g.getService(CURRENT_TIME_SERVICE)?.getCharacteristic(CURRENT_TIME)
            ?.takeIf { writable(it) }?.let { return ClockTarget(it, ClockEncoder.KIND_CURRENT_TIME) }
        for (s in g.services) {
            s.getCharacteristic(DATE_TIME)?.takeIf { writable(it) }
                ?.let { return ClockTarget(it, ClockEncoder.KIND_DATE_TIME) }
        }
        return null
    }

    private fun writeClock(g: BluetoothGatt, target: ClockTarget): Boolean {
        val noResponseOnly =
            (target.ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) == 0
        val type = if (noResponseOnly) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        val ok = writeCharacteristic(g, target.ch, ClockEncoder.encode(target.kind, LocalDateTime.now()), type)
        if (!ok) _state.update { it.copy(clockStatus = str(R.string.ble_clock_write_failed)) }
        return ok
    }

    private fun shortUuid(u: UUID): String {
        val s = u.toString()
        return if (s.startsWith("0000") && s.endsWith("-0000-1000-8000-00805f9b34fb")) {
            "0x" + s.substring(4, 8).uppercase()
        } else {
            s
        }
    }

    private fun describeProps(p: Int): String {
        val names = mutableListOf<String>()
        if (p and BluetoothGattCharacteristic.PROPERTY_READ != 0) names += str(R.string.ble_info_prop_read)
        if (p and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) names += str(R.string.ble_info_prop_write)
        if (p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) names += str(R.string.ble_info_prop_write_nr)
        if (p and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) names += str(R.string.ble_info_prop_notify)
        if (p and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) names += str(R.string.ble_info_prop_indicate)
        return names.joinToString(", ")
    }

    /** Textliste aller Dienste und Eigenschaften des Geräts, zur Diagnose in der App. */
    private fun describeServices(g: BluetoothGatt, clock: ClockTarget?): String = buildString {
        for (s in g.services) {
            appendLine(str(R.string.ble_info_service, shortUuid(s.uuid)))
            for (c in s.characteristics) {
                appendLine("  ${shortUuid(c.uuid)}: ${describeProps(c.properties)}")
            }
        }
        append(
            if (clock != null) str(R.string.ble_info_clock_possible, shortUuid(clock.ch.uuid))
            else str(R.string.ble_info_clock_none),
        )
    }

    // ---------- Callbacks ----------

    private val callback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            handler.post {
                if (g !== gatt) {
                    // Rest einer früheren Sitzung
                    try { g.close() } catch (_: Exception) {}
                    return@post
                }
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        handler.removeCallbacks(connectTimeout)
                        _state.update { it.copy(connected = true, status = str(R.string.ble_status_connected)) }
                        handler.postDelayed(dataTimeout, DATA_TIMEOUT_MS)
                        g.discoverServices()
                    }
                    BluetoothProfile.STATE_DISCONNECTED -> {
                        if (sessionGotData) endSession(str(R.string.ble_status_transferred), COOLDOWN_AFTER_DATA_MS)
                        else endSession(str(R.string.ble_status_disconnected), 0)
                    }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            handler.post {
                if (g !== gatt) return@post
                val service = g.getService(BP_SERVICE)
                val measurement = service?.getCharacteristic(BP_MEASUREMENT)
                val clock = findClockTarget(g)
                val info = describeServices(g, clock)
                prefs.edit().putString("last_device_info", info).apply()
                _state.update { it.copy(deviceInfo = info) }
                if (service == null || measurement == null) {
                    val list = g.services.joinToString(", ") { it.uuid.toString().substring(0, 8) }
                    endSession(
                        str(R.string.ble_status_no_bp_service, list),
                        COOLDOWN_NO_SERVICE_MS,
                    )
                    return@post
                }
                _state.update { it.copy(status = str(R.string.ble_status_waiting_values)) }
                enqueue(enableIndication(measurement))
                val racp = service.getCharacteristic(RACP)
                if (racp != null) {
                    enqueue(enableIndication(racp))
                    // Opcode 0x01 = "Report stored records", Operator 0x01 = "All records"
                    enqueue { gg -> writeCharacteristic(gg, racp, byteArrayOf(0x01, 0x01)) }
                }
                // Uhr und Akkustand nach den Messwerten lesen/stellen, damit die Übertragung Vorrang hat.
                val battery = g.getService(BATTERY_SERVICE)?.getCharacteristic(BATTERY_LEVEL)
                if (battery != null && (battery.properties and BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
                    enqueue { gg -> gg.readCharacteristic(battery) }
                }
                if (clockSync) {
                    if (clock != null) {
                        enqueue { gg -> writeClock(gg, clock) }
                    } else {
                        _state.update {
                            it.copy(clockStatus = str(R.string.ble_clock_not_supported))
                        }
                    }
                }
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            handler.post {
                if (g !== gatt) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    // 5 = Authentifizierung, 15 = Verschlüsselung nötig: das Gerät verlangt dann doch eine Kopplung
                    _state.update {
                        it.copy(status = str(R.string.ble_status_indicate_failed, status))
                    }
                }
                opDone()
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            handler.post {
                if (g !== gatt) return@post
                if (ch.uuid == CURRENT_TIME || ch.uuid == DATE_TIME) {
                    val result = if (status == BluetoothGatt.GATT_SUCCESS) {
                        str(R.string.ble_clock_set_ok, LocalDateTime.now().format(clockFormat))
                    } else {
                        str(R.string.ble_clock_rejected, status)
                    }
                    _state.update { it.copy(clockStatus = result) }
                }
                opDone()
            }
        }

        @Deprecated("Für API < 33")
        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            val v = ch.value ?: ByteArray(0)
            handler.post { if (g === gatt) handleRead(ch.uuid, v, status) }
        }

        override fun onCharacteristicRead(
            g: BluetoothGatt,
            ch: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int,
        ) {
            handler.post { if (g === gatt) handleRead(ch.uuid, value, status) }
        }

        @Deprecated("Für API < 33")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            val v = ch.value ?: return
            handler.post { if (g === gatt) handleChanged(ch.uuid, v) }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray) {
            handler.post { if (g === gatt) handleChanged(ch.uuid, value) }
        }
    }

    private fun handleRead(uuid: UUID, value: ByteArray, status: Int) {
        if (status == BluetoothGatt.GATT_SUCCESS && uuid == BATTERY_LEVEL) {
            val pct = value.firstOrNull()?.toInt()?.and(0xFF)?.takeIf { it in 0..100 }
            if (pct != null) {
                prefs.edit().putInt("last_battery_percent", pct).apply()
                _state.update { it.copy(batteryPercent = pct) }
            }
        }
        opDone()
    }

    private fun handleChanged(uuid: UUID, value: ByteArray) {
        when (uuid) {
            BP_MEASUREMENT -> {
                val m = BpParser.parse(value)
                if (m != null) {
                    sessionGotData = true
                    handler.removeCallbacks(dataTimeout)
                    _measurements.tryEmit(m)
                    _state.update { it.copy(status = str(R.string.ble_status_value_received, m.systolic, m.diastolic)) }
                    scheduleFinish(FINISH_DELAY_MS)
                } else {
                    _state.update { it.copy(status = str(R.string.ble_status_unknown_format)) }
                }
            }
            RACP -> {
                // Response Code: [0x06, 0x00, <angeforderter Opcode>, <Ergebnis>]
                if (value.size >= 4 && value[0].toInt() == 0x06) {
                    scheduleFinish(FINISH_AFTER_RACP_MS)
                }
            }
        }
    }
}
