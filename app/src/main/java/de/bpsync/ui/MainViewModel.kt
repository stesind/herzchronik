package de.bpsync.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.health.connect.client.HealthConnectClient
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.bpsync.BpApp
import de.bpsync.ble.RawMeasurement
import de.bpsync.data.CsvExporter
import de.bpsync.data.Measurement
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.ZoneId

enum class ImportMode { CURRENT, HISTORY }
enum class HcState { CHECKING, UNAVAILABLE, UPDATE_REQUIRED, NEEDS_PERMISSION, READY }

data class DeviceInfo(val address: String?, val name: String?)

/** Ein vom Gerät empfangener, noch nicht gespeicherter Historien-Eintrag mit editierbarer Zeit. */
data class PendingItem(
    val key: Long,
    val raw: RawMeasurement,
    val measuredAt: Long,
    val selected: Boolean = true,
)

private sealed interface SyncOutcome {
    data class Synced(val count: Int) : SyncOutcome
    data object NothingToDo : SyncOutcome
    data object NotReady : SyncOutcome
    data object Failed : SyncOutcome
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val bpApp = app as BpApp
    private val dao = bpApp.db.measurementDao()
    private val ble = bpApp.ble
    private val hc = bpApp.hc
    private val prefs = app.getSharedPreferences("bpsync", Context.MODE_PRIVATE)
    private val zone: ZoneId get() = ZoneId.systemDefault()

    val measurements: StateFlow<List<Measurement>> =
        dao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val bleState = ble.state

    private val _mode = MutableStateFlow(ImportMode.CURRENT)
    val mode = _mode.asStateFlow()

    private val _pending = MutableStateFlow<List<PendingItem>>(emptyList())
    val pending = _pending.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    private val _hcState = MutableStateFlow(HcState.CHECKING)
    val hcState = _hcState.asStateFlow()

    private val _device = MutableStateFlow(
        DeviceInfo(prefs.getString("device_address", null), prefs.getString("device_name", null)),
    )
    val device = _device.asStateFlow()

    private val _writePulse = MutableStateFlow(prefs.getBoolean("write_pulse", true))
    val writePulse = _writePulse.asStateFlow()

    val hcPermissions get() = hc.permissions

    private val buffer = mutableListOf<RawMeasurement>()
    private var flushJob: Job? = null
    private var keyCounter = 0L
    private val syncMutex = Mutex()

    init {
        viewModelScope.launch {
            ble.measurements.collect { raw ->
                synchronized(buffer) { buffer += raw }
                flushJob?.cancel()
                // Das Gerät sendet mehrere Messwerte kurz hintereinander: erst nach einer Pause verarbeiten.
                flushJob = launch {
                    delay(2_500)
                    flush()
                }
            }
        }
        viewModelScope.launch {
            // Ist noch kein Gerät gewählt, merkt sich die App das erste erkannte Blutdruckgerät.
            ble.seenDevices.collect { seen ->
                if (_device.value.address == null) {
                    storeDevice(seen.address, seen.name)
                    _message.value = "Gerät erkannt und gespeichert: ${seen.name ?: seen.address}"
                }
            }
        }
        ble.setClockSync(prefs.getBoolean("clock_sync", false))
        refreshHc()
    }

    // ---------- Gerät / Modus ----------

    fun setMode(m: ImportMode) { _mode.value = m }

    private fun storeDevice(address: String, name: String?) {
        prefs.edit().putString("device_address", address).putString("device_name", name).apply()
        _device.value = DeviceInfo(address, name)
        ble.setTarget(address, name)
    }

    fun selectDevice(address: String, name: String?) {
        storeDevice(address, name)
        ble.stopScan()
    }

    fun startScan() = ble.startScan()
    fun stopScan() = ble.stopScan()

    // ---------- Automatische Dauersuche (nur im Vordergrund) ----------

    private val _autoEnabled = MutableStateFlow(prefs.getBoolean("auto_scan", true))
    val autoEnabled = _autoEnabled.asStateFlow()

    /** Schalter in der Oberfläche; Start/Stopp der Suche folgt dem Lebenszyklus (siehe onForeground). */
    fun setAutoEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("auto_scan", enabled).apply()
        _autoEnabled.value = enabled
    }

    // ---------- Uhr des Geräts stellen ----------

    private val _clockSync = MutableStateFlow(prefs.getBoolean("clock_sync", false))
    val clockSync = _clockSync.asStateFlow()

    /** Schreibt bei jeder Verbindung die Handyzeit in die Uhr des Geräts (falls es das erlaubt). */
    fun setClockSync(enabled: Boolean) {
        prefs.edit().putBoolean("clock_sync", enabled).apply()
        _clockSync.value = enabled
        ble.setClockSync(enabled)
    }

    /** App kommt in den Vordergrund (oder Schalter wurde eingeschaltet): Dauersuche starten. */
    fun onForeground() {
        if (_autoEnabled.value) ble.startAuto(_device.value.address, _device.value.name)
    }

    /** App verlässt den Vordergrund (oder Schalter wurde ausgeschaltet): Suche und Verbindung beenden. */
    fun onBackground() = ble.stopAuto()

    fun showMessage(text: String) { _message.value = text }
    fun consumeMessage() { _message.value = null }

    override fun onCleared() {
        ble.close()
        super.onCleared()
    }

    // ---------- Import ----------

    private fun toMeasurement(raw: RawMeasurement, measuredAt: Long, source: String) = Measurement(
        systolic = raw.systolic,
        diastolic = raw.diastolic,
        pulse = raw.pulse,
        meanArterial = raw.meanArterial,
        measuredAt = measuredAt,
        deviceTime = raw.deviceTime?.atZone(zone)?.toInstant()?.toEpochMilli(),
        source = source,
        userId = raw.userId,
        irregularPulse = raw.irregularPulse,
        bodyMovement = raw.bodyMovement,
        fingerprint = raw.fingerprint(),
        updatedAt = System.currentTimeMillis(),
    )

    private suspend fun flush() = withContext(NonCancellable) {
        val batch = synchronized(buffer) { buffer.toList().also { buffer.clear() } }
        if (batch.isEmpty()) return@withContext
        when (_mode.value) {
            ImportMode.CURRENT -> importCurrent(batch)
            ImportMode.HISTORY -> stageHistory(batch)
        }
    }

    /** Aktuelle Messung: neuester Eintrag, Zeitpunkt wird automatisch auf "jetzt" gesetzt. */
    private suspend fun importCurrent(batch: List<RawMeasurement>) {
        val latest = batch.filter { it.deviceTime != null }
            .maxByOrNull { it.deviceTime!!.toEpochSecond(java.time.ZoneOffset.UTC) }
            ?: batch.last()
        val id = dao.insert(toMeasurement(latest, System.currentTimeMillis(), "aktuell"))
        if (id == -1L) {
            _message.value = "Diese Messung (${latest.systolic}/${latest.diastolic}) wurde bereits importiert."
            return
        }
        val outcome = syncUnsynced()
        if (outcome !is SyncOutcome.Failed) {
            _message.value = "Aktuelle Messung ${latest.systolic}/${latest.diastolic} gespeichert" +
                if (outcome is SyncOutcome.Synced) " und mit Health Connect synchronisiert" else ""
        }
    }

    /** Historie: Einträge landen zur Kontrolle (und Zeitkorrektur) in der Importliste. */
    private suspend fun stageHistory(batch: List<RawMeasurement>) {
        val knownPending = _pending.value.mapNotNull { it.raw.fingerprint() }.toSet()
        val fresh = batch.filter { raw ->
            val fp = raw.fingerprint()
            fp == null || (fp !in knownPending && dao.countByFingerprint(fp) == 0)
        }
        if (fresh.isEmpty()) {
            _message.value = "Keine neuen Messungen im Gerät gefunden."
            return
        }
        val now = System.currentTimeMillis()
        val items = fresh.map { raw ->
            PendingItem(
                key = keyCounter++,
                raw = raw,
                measuredAt = raw.deviceTime?.atZone(zone)?.toInstant()?.toEpochMilli() ?: now,
            )
        }
        _pending.value = (_pending.value + items).sortedBy { it.measuredAt }
        _message.value = "${items.size} Messung(en) empfangen – Zeiten prüfen und importieren."
    }

    fun setPendingTime(key: Long, newMillis: Long, shiftOthers: Boolean) {
        val old = _pending.value.firstOrNull { it.key == key } ?: return
        val delta = newMillis - old.measuredAt
        _pending.value = _pending.value.map {
            when {
                it.key == key -> it.copy(measuredAt = newMillis)
                shiftOthers -> it.copy(measuredAt = it.measuredAt + delta)
                else -> it
            }
        }.sortedBy { it.measuredAt }
    }

    fun shiftAllPending(deltaMillis: Long) {
        _pending.value = _pending.value.map { it.copy(measuredAt = it.measuredAt + deltaMillis) }
            .sortedBy { it.measuredAt }
    }

    fun setAllPendingToNow() {
        val now = System.currentTimeMillis()
        _pending.value = _pending.value.map { it.copy(measuredAt = now) }
    }

    fun togglePending(key: Long) {
        _pending.value = _pending.value.map { if (it.key == key) it.copy(selected = !it.selected) else it }
    }

    fun discardPending() { _pending.value = emptyList() }

    fun commitPending() {
        val items = _pending.value.filter { it.selected }
        if (items.isEmpty()) {
            _message.value = "Keine Messung ausgewählt"
            return
        }
        viewModelScope.launch {
            val ids = dao.insertAll(items.map { toMeasurement(it.raw, it.measuredAt, "historie") })
            val inserted = ids.count { it != -1L }
            _pending.value = emptyList()
            val outcome = syncUnsynced()
            if (outcome !is SyncOutcome.Failed) {
                _message.value = "$inserted Messung(en) importiert" +
                    if (outcome is SyncOutcome.Synced) " und mit Health Connect synchronisiert" else ""
            }
        }
    }

    // ---------- Gespeicherte Messungen bearbeiten ----------

    fun updateTime(m: Measurement, newMillis: Long) {
        viewModelScope.launch {
            dao.update(m.copy(measuredAt = newMillis, syncedToHc = false, updatedAt = System.currentTimeMillis()))
            syncUnsynced()
        }
    }

    fun delete(m: Measurement) {
        viewModelScope.launch {
            if (m.syncedToHc && refreshHcNow() == HcState.READY) {
                runCatching { hc.delete(m.id) }
            }
            dao.delete(m)
            _message.value = "Messung gelöscht"
        }
    }

    // ---------- Health Connect ----------

    fun refreshHc() { viewModelScope.launch { refreshHcNow() } }

    private suspend fun refreshHcNow(): HcState {
        val state = when (hc.sdkStatus()) {
            HealthConnectClient.SDK_AVAILABLE ->
                if (runCatching { hc.hasPermissions() }.getOrDefault(false)) HcState.READY
                else HcState.NEEDS_PERMISSION
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HcState.UPDATE_REQUIRED
            else -> HcState.UNAVAILABLE
        }
        _hcState.value = state
        return state
    }

    fun onHcPermissionResult() {
        viewModelScope.launch {
            if (refreshHcNow() == HcState.READY) syncNow() else {
                _message.value = "Health-Connect-Berechtigungen wurden nicht erteilt"
            }
        }
    }

    fun setWritePulse(value: Boolean) {
        prefs.edit().putBoolean("write_pulse", value).apply()
        _writePulse.value = value
    }

    fun syncNow() {
        viewModelScope.launch {
            when (val outcome = syncUnsynced()) {
                is SyncOutcome.Synced -> _message.value = "${outcome.count} Messung(en) synchronisiert"
                SyncOutcome.NothingToDo -> _message.value = "Alles bereits synchronisiert"
                SyncOutcome.NotReady -> _message.value = "Health Connect ist noch nicht eingerichtet"
                SyncOutcome.Failed -> Unit // Fehlermeldung wurde bereits gesetzt
            }
        }
    }

    private suspend fun syncUnsynced(): SyncOutcome = syncMutex.withLock {
        if (refreshHcNow() != HcState.READY) return@withLock SyncOutcome.NotReady
        val items = dao.getUnsynced()
        if (items.isEmpty()) return@withLock SyncOutcome.NothingToDo
        try {
            hc.write(items, _device.value.name, _writePulse.value)
            dao.markSynced(items.map { it.id })
            SyncOutcome.Synced(items.size)
        } catch (e: Exception) {
            _message.value = "Health-Connect-Fehler: ${e.message}"
            SyncOutcome.Failed
        }
    }

    // ---------- CSV ----------

    fun exportCsv(uri: Uri) {
        viewModelScope.launch {
            try {
                val csv = CsvExporter.toCsv(dao.getAll())
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use {
                        it.write(csv.toByteArray(Charsets.UTF_8))
                    } ?: error("Datei konnte nicht geöffnet werden")
                }
                _message.value = "CSV exportiert"
            } catch (e: Exception) {
                _message.value = "Export fehlgeschlagen: ${e.message}"
            }
        }
    }
}
