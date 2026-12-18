package de.bpsync.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.health.connect.client.HealthConnectClient
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.bpsync.BpApp
import de.bpsync.ble.RawMeasurement
import de.bpsync.data.CsvExporter
import de.bpsync.data.Measurement
import de.bpsync.sync.Notifications
import de.bpsync.sync.SyncOutcome
import de.bpsync.sync.SyncService
import de.bpsync.sync.toEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

enum class ImportMode { CURRENT, HISTORY }
enum class HcState { CHECKING, UNAVAILABLE, UPDATE_REQUIRED, NEEDS_PERMISSION, READY }

/** Ein vom Gerät empfangener, noch nicht gespeicherter Historien-Eintrag mit editierbarer Zeit. */
data class PendingItem(
    val key: Long,
    val raw: RawMeasurement,
    val measuredAt: Long,
    val selected: Boolean = true,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val bpApp = app as BpApp
    private val dao = bpApp.db.measurementDao()
    private val ble = bpApp.ble
    private val hc = bpApp.hc
    private val coordinator = bpApp.coordinator
    private val prefs = app.getSharedPreferences("bpsync", Context.MODE_PRIVATE)
    private val zone: ZoneId get() = ZoneId.systemDefault()

    val measurements: StateFlow<List<Measurement>> =
        dao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val bleState = ble.state

    /** Bekannte Geräte (Rückfrage bestätigt oder manuell ausgewählt). */
    val knownDevices = bpApp.knownDevices.known

    /** Neu gefundenes Blutdruckgerät, über das noch entschieden werden muss (Dialog in der App). */
    val pendingNewDevice = bpApp.pendingNewDevice

    private val _mode = MutableStateFlow(ImportMode.CURRENT)
    val mode = _mode.asStateFlow()

    private val _pending = MutableStateFlow<List<PendingItem>>(emptyList())
    val pending = _pending.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    private val _hcState = MutableStateFlow(HcState.CHECKING)
    val hcState = _hcState.asStateFlow()

    private val _writePulse = MutableStateFlow(prefs.getBoolean("write_pulse", true))
    val writePulse = _writePulse.asStateFlow()

    val hcPermissions get() = hc.permissions

    private var keyCounter = 0L

    init {
        // Im Modus "Historie" übernimmt die offene App den Stapel selbst (Zeiten prüfen und anpassen);
        // sonst speichert der Koordinator die neueste Messung als "aktuelle Messung".
        coordinator.historyHandler = { batch ->
            if (_mode.value == ImportMode.HISTORY && coordinator.uiVisible) {
                stageHistory(batch)
                true
            } else {
                false
            }
        }
        viewModelScope.launch {
            coordinator.messages.collect { text -> if (coordinator.uiVisible) _message.value = text }
        }
        ble.setClockSync(prefs.getBoolean("clock_sync", false))
        refreshHc()
    }

    // ---------- Geräte / Modus ----------

    fun setMode(m: ImportMode) { _mode.value = m }

    /** Manuelle Auswahl in der Geräteliste zählt als Bestätigung. */
    fun selectDevice(address: String, name: String?) {
        bpApp.knownDevices.add(address, name)
        ble.stopScan()
        _message.value = "${name ?: address} als bekanntes Gerät hinzugefügt"
    }

    fun removeKnownDevice(address: String) {
        bpApp.knownDevices.remove(address)
    }

    /** Antwort auf den Dialog "Neues Blutdruckgerät gefunden". */
    fun answerNewDevice(add: Boolean) {
        val device = pendingNewDevice.value ?: return
        bpApp.decideNewDevice(device.address, device.name, add)
        _message.value = if (add) {
            "${device.name ?: device.address} hinzugefügt. Die Messung wird synchronisiert, sobald das Gerät sendet."
        } else {
            "${device.name ?: device.address} wird ignoriert."
        }
    }

    fun startScan() = ble.startScan()
    fun stopScan() = ble.stopScan()

    // ---------- Automatische Dauersuche (nur bei sichtbarer App) ----------

    private val _autoEnabled = MutableStateFlow(prefs.getBoolean("auto_scan", true))
    val autoEnabled = _autoEnabled.asStateFlow()

    fun setAutoEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("auto_scan", enabled).apply()
        _autoEnabled.value = enabled
        bpApp.reconcileScanning()
    }

    // ---------- Hintergrunddienst ----------

    private val _serviceEnabled = MutableStateFlow(bpApp.serviceEnabled)
    val serviceEnabled = _serviceEnabled.asStateFlow()

    /** Schalter "Im Hintergrund auf das Gerät warten". Berechtigungen fragt die Oberfläche vorher ab. */
    fun setServiceEnabled(enabled: Boolean) {
        bpApp.serviceEnabled = enabled
        _serviceEnabled.value = enabled
        val ctx = getApplication<Application>()
        if (enabled) startService() else ctx.stopService(Intent(ctx, SyncService::class.java))
    }

    private fun startService() {
        val ctx = getApplication<Application>()
        try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, SyncService::class.java))
        } catch (e: Exception) {
            _message.value = "Hintergrunddienst konnte nicht starten: ${e.message}"
        }
    }

    /** Aktualisiert die Dienst-Benachrichtigung sofort (z. B. nachdem die Berechtigung erteilt wurde). */
    fun refreshServiceNotification() {
        if (bpApp.serviceRunning) {
            Notifications.updateService(bpApp, ble.state.value.status)
        }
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

    // ---------- Lebenszyklus ----------

    /** App kommt in den Vordergrund: schneller scannen, Suche und Dienst bei Bedarf starten. */
    fun onForeground() {
        coordinator.uiVisible = true
        ble.setUiVisible(true)
        _serviceEnabled.value = bpApp.serviceEnabled // der Dienst kann über seine Benachrichtigung beendet worden sein
        if (bpApp.serviceEnabled && !bpApp.serviceRunning) startService()
        refreshServiceNotification()
        bpApp.reconcileScanning()
    }

    /** App verlässt den Vordergrund: die Suche läuft nur weiter, wenn der Hintergrunddienst läuft. */
    fun onBackground() {
        coordinator.uiVisible = false
        ble.setUiVisible(false)
        bpApp.reconcileScanning()
    }

    fun showMessage(text: String) { _message.value = text }
    fun consumeMessage() { _message.value = null }

    override fun onCleared() {
        coordinator.historyHandler = null
        super.onCleared()
    }

    // ---------- Import (Historie) ----------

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
            val ids = dao.insertAll(items.map { it.raw.toEntity(it.measuredAt, "historie") })
            val inserted = ids.count { it != -1L }
            _pending.value = emptyList()
            _message.value = when (val outcome = syncUnsynced()) {
                is SyncOutcome.Synced -> "$inserted Messung(en) importiert und mit Health Connect synchronisiert"
                is SyncOutcome.Failed -> "$inserted Messung(en) importiert. ${outcome.message}"
                else -> "$inserted Messung(en) importiert"
            }
        }
    }

    // ---------- Gespeicherte Messungen bearbeiten ----------

    fun updateTime(m: Measurement, newMillis: Long) {
        viewModelScope.launch {
            dao.update(m.copy(measuredAt = newMillis, syncedToHc = false, updatedAt = System.currentTimeMillis()))
            val outcome = syncUnsynced()
            if (outcome is SyncOutcome.Failed) _message.value = outcome.message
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
                is SyncOutcome.Failed -> _message.value = outcome.message
            }
        }
    }

    /** Synchronisiert über den gemeinsamen Koordinator (derselbe wie im Hintergrunddienst). */
    private suspend fun syncUnsynced(): SyncOutcome {
        val outcome = coordinator.syncUnsynced()
        refreshHcNow()
        return outcome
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
