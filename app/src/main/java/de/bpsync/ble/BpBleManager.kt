package de.bpsync.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

data class FoundDevice(val name: String?, val address: String, val bonded: Boolean)

data class BleUiState(
    val status: String = "Nicht verbunden",
    val scanning: Boolean = false,
    val connected: Boolean = false,
    val keepConnecting: Boolean = false,
    val found: List<FoundDevice> = emptyList(),
)

/**
 * BLE-Client für Blutdruckmessgeräte mit dem standardisierten Blood Pressure Service (0x1810).
 *
 * Ablauf: Verbinden -> Dienste suchen -> Indications für 0x2A35 aktivieren (-> optional RACP
 * aktivieren und "alle gespeicherten Messungen melden" anfordern). Jeder empfangene Messwert wird
 * über [measurements] ausgegeben. Die App muss dabei im Vordergrund laufen.
 */
@SuppressLint("MissingPermission")
class BpBleManager(private val context: Context) {

    companion object {
        private fun uuid16(v: Int): UUID = UUID.fromString(String.format("%08x-0000-1000-8000-00805f9b34fb", v))
        val BP_SERVICE: UUID = uuid16(0x1810)
        val BP_MEASUREMENT: UUID = uuid16(0x2A35)
        val RACP: UUID = uuid16(0x2A52)
        val CCCD: UUID = uuid16(0x2902)
        private const val SCAN_TIMEOUT_MS = 15_000L
        private const val RECONNECT_DELAY_MS = 1_500L
    }

    private val _state = MutableStateFlow(BleUiState())
    val state: StateFlow<BleUiState> = _state.asStateFlow()

    private val _measurements = MutableSharedFlow<RawMeasurement>(extraBufferCapacity = 64)
    val measurements: SharedFlow<RawMeasurement> = _measurements

    private val handler = Handler(Looper.getMainLooper())
    private val adapter: BluetoothAdapter? =
        context.getSystemService(BluetoothManager::class.java)?.adapter

    private var gatt: BluetoothGatt? = null
    private var keepConnecting = false

    // ---------- Scan ----------

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName ?: result.device.name
            if (name.isNullOrBlank()) return
            _state.update { s ->
                if (s.found.any { it.address == result.device.address }) s
                else s.copy(found = s.found + FoundDevice(name, result.device.address, false))
            }
        }

        override fun onScanFailed(errorCode: Int) {
            _state.update { it.copy(scanning = false, status = "Scan fehlgeschlagen (Code $errorCode)") }
        }
    }

    fun startScan() {
        val ad = adapter
        if (ad == null || !ad.isEnabled) {
            _state.update { it.copy(status = "Bluetooth ist ausgeschaltet") }
            return
        }
        val bonded = try {
            ad.bondedDevices.orEmpty().map { FoundDevice(it.name, it.address, true) }
        } catch (e: SecurityException) {
            emptyList()
        }
        _state.update { it.copy(scanning = true, found = bonded, status = "Suche Geräte …") }
        try {
            ad.bluetoothLeScanner.startScan(
                null,
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
                scanCallback,
            )
            handler.postDelayed({ stopScan() }, SCAN_TIMEOUT_MS)
        } catch (e: SecurityException) {
            _state.update { it.copy(scanning = false, status = "Bluetooth-Berechtigung fehlt") }
        }
    }

    fun stopScan() {
        handler.removeCallbacksAndMessages(null)
        try {
            adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
        _state.update { if (it.scanning) it.copy(scanning = false, status = "Suche beendet") else it }
    }

    // ---------- Verbindung ----------

    fun connect(address: String) {
        val ad = adapter
        if (ad == null || !ad.isEnabled) {
            _state.update { it.copy(status = "Bluetooth ist ausgeschaltet") }
            return
        }
        stopScan()
        disconnectInternal()
        keepConnecting = true
        synchronized(ops) { ops.clear(); busy = false }
        _state.update { it.copy(keepConnecting = true, status = "Verbinde … (ggf. Messung am Gerät starten)") }
        try {
            val device = ad.getRemoteDevice(address)
            // autoConnect = true: Android verbindet, sobald das Gerät in Reichweite ist/sendet.
            gatt = device.connectGatt(context, true, callback, android.bluetooth.BluetoothDevice.TRANSPORT_LE)
        } catch (e: Exception) {
            _state.update { it.copy(keepConnecting = false, status = "Verbindung nicht möglich: ${e.message}") }
            keepConnecting = false
        }
    }

    fun disconnect() {
        keepConnecting = false
        disconnectInternal()
        _state.update { it.copy(connected = false, keepConnecting = false, status = "Getrennt") }
    }

    private fun disconnectInternal() {
        handler.removeCallbacksAndMessages(null)
        gatt?.let {
            try {
                it.disconnect()
                it.close()
            } catch (_: Exception) {
            }
        }
        gatt = null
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
    private fun writeCharacteristic(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(ch, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) ==
                BluetoothStatusCodes.SUCCESS
        } else {
            ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            ch.value = value
            g.writeCharacteristic(ch)
        }

    // ---------- Callbacks ----------

    private val callback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            handler.post {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    _state.update { it.copy(connected = true, status = "Verbunden – suche Dienste …") }
                    g.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    synchronized(ops) { ops.clear(); busy = false }
                    _state.update { it.copy(connected = false) }
                    if (keepConnecting && gatt === g) {
                        _state.update {
                            it.copy(status = "Warte auf Gerät … (Messung starten bzw. Bluetooth am Gerät aktivieren)")
                        }
                        handler.postDelayed({
                            if (keepConnecting && gatt === g) g.connect()
                        }, RECONNECT_DELAY_MS)
                    } else {
                        g.close()
                    }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            handler.post {
                val service = g.getService(BP_SERVICE)
                val measurement = service?.getCharacteristic(BP_MEASUREMENT)
                if (service == null || measurement == null) {
                    val list = g.services.joinToString(", ") { it.uuid.toString().substring(0, 8) }
                    _state.update {
                        it.copy(
                            status = "Gerät bietet keinen Standard-Blutdruckdienst (0x1810). " +
                                "Gefundene Dienste: $list",
                        )
                    }
                    return@post
                }
                _state.update { it.copy(status = "Warte auf Messwerte …") }
                enqueue(enableIndication(measurement))
                val racp = service.getCharacteristic(RACP)
                if (racp != null) {
                    enqueue(enableIndication(racp))
                    // Opcode 0x01 = "Report stored records", Operator 0x01 = "All records"
                    enqueue { gg -> writeCharacteristic(gg, racp, byteArrayOf(0x01, 0x01)) }
                }
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            handler.post {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    _state.update {
                        it.copy(
                            status = "Aktivieren der Datenübertragung fehlgeschlagen (Code $status). " +
                                "Gerät ggf. zuerst in den Android-Bluetooth-Einstellungen koppeln.",
                        )
                    }
                }
                opDone()
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            handler.post { opDone() }
        }

        @Deprecated("Für API < 33")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            val v = ch.value ?: return
            handler.post { handleChanged(ch.uuid, v) }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray) {
            handler.post { handleChanged(ch.uuid, value) }
        }
    }

    private fun handleChanged(uuid: UUID, value: ByteArray) {
        when (uuid) {
            BP_MEASUREMENT -> {
                val m = BpParser.parse(value)
                if (m != null) {
                    _measurements.tryEmit(m)
                    _state.update { it.copy(status = "Messwert empfangen: ${m.systolic}/${m.diastolic}") }
                } else {
                    _state.update { it.copy(status = "Messwert in unbekanntem Format empfangen") }
                }
            }
            RACP -> {
                // Response Code: [0x06, 0x00, <angeforderter Opcode>, <Ergebnis>]
                if (value.size >= 4 && value[0].toInt() == 0x06) {
                    val text = when (value[3].toInt()) {
                        0x01 -> "Übertragung abgeschlossen"
                        0x06 -> "Keine gespeicherten Messungen im Gerät"
                        else -> "Gerät meldet Status ${value[3].toInt()}"
                    }
                    _state.update { it.copy(status = text) }
                }
            }
        }
    }
}
