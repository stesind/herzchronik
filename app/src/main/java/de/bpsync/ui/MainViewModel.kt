package de.bpsync.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.health.connect.client.HealthConnectClient
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.bpsync.BpApp
import de.bpsync.data.CsvExporter
import de.bpsync.data.CsvImporter
import de.bpsync.data.Gender
import de.bpsync.data.Measurement
import de.bpsync.data.PdfReportExporter
import de.bpsync.data.UserProfile
import de.bpsync.data.roundWeightTenths
import de.bpsync.data.stepWeightTenths
import de.bpsync.sync.Notifications
import de.bpsync.sync.PendingItem
import de.bpsync.sync.ReminderScheduler
import de.bpsync.sync.ReminderSettings
import de.bpsync.sync.SyncOutcome
import de.bpsync.sync.SyncService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

enum class HcState { CHECKING, UNAVAILABLE, UPDATE_REQUIRED, NEEDS_PERMISSION, READY }

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val bpApp = app as BpApp
    private val dao = bpApp.db.measurementDao()
    private val ble = bpApp.ble
    private val hc = bpApp.hc
    private val coordinator = bpApp.coordinator
    private val prefs = app.getSharedPreferences("bpsync", Context.MODE_PRIVATE)

    val measurements: StateFlow<List<Measurement>> =
        dao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val bleState = ble.state

    /** Bekannte Geräte (Rückfrage bestätigt oder manuell ausgewählt). */
    val knownDevices = bpApp.knownDevices.known

    /** Neu gefundenes Blutdruckgerät, über das noch entschieden werden muss (Dialog in der App). */
    val pendingNewDevice = bpApp.pendingNewDevice

    /** Ältere Messungen vom Gerät, die in der Tabelle geprüft und übernommen werden können. */
    val pending: StateFlow<List<PendingItem>> = coordinator.pendingOlder

    /** Persönliche Profildaten (Geburtsdatum, Geschlecht, Gewicht). */
    val userProfile: StateFlow<UserProfile> = bpApp.userProfile.profile

    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    private val _hcState = MutableStateFlow(HcState.CHECKING)
    val hcState = _hcState.asStateFlow()

    private val _writeBp = MutableStateFlow(prefs.getBoolean("write_bp", true))
    val writeBp = _writeBp.asStateFlow()

    private val _writePulse = MutableStateFlow(prefs.getBoolean("write_pulse", true))
    val writePulse = _writePulse.asStateFlow()

    private val _writeWeight = MutableStateFlow(prefs.getBoolean("write_weight", false))
    val writeWeight = _writeWeight.asStateFlow()

    private val _reminders = MutableStateFlow(ReminderScheduler.load(bpApp))
    val reminders = _reminders.asStateFlow()

    val hcPermissions get() = hc.permissionsFor(_writeBp.value, _writePulse.value, _writeWeight.value)

    init {
        viewModelScope.launch {
            coordinator.messages.collect { text -> if (coordinator.uiVisible) _message.value = text }
        }
        ble.setClockSync(prefs.getBoolean("clock_sync", false))
        refreshHc()
    }

    fun setName(name: String) = bpApp.userProfile.setName(name)
    fun setBirthDate(date: LocalDate?) = bpApp.userProfile.setBirthDate(date)
    fun setGender(gender: Gender) = bpApp.userProfile.setGender(gender)
    fun setWeightKg(weightKg: Float?) = bpApp.userProfile.setWeightKg(weightKg)
    fun setMedication(medication: String) = bpApp.userProfile.setMedication(medication)

    fun updateReminders(updated: ReminderSettings) {
        _reminders.value = updated
        ReminderScheduler.saveAndSync(bpApp, updated)
    }

    // ---------- Geräte ----------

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

    // ---------- Ältere Messungen (Tabelle) ----------

    fun setPendingTime(key: Long, newMillis: Long, shiftOthers: Boolean) =
        coordinator.setPendingTime(key, newMillis, shiftOthers)

    fun shiftAllPending(deltaMillis: Long) = coordinator.shiftAllPending(deltaMillis)

    fun setAllPendingToNow() = coordinator.setAllPendingToNow()

    fun togglePending(key: Long) = coordinator.togglePending(key)

    fun toggleAllPending(selected: Boolean) = coordinator.toggleAllPending(selected)

    fun discardPending() = coordinator.discardPending()

    fun commitPending() {
        viewModelScope.launch {
            _message.value = coordinator.commitPending()
            refreshHcNow()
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

    /** Ändert das Gewicht einer Messung in 0,1-kg-Schritten und speichert es in Datenbank & Einstellungen. */
    fun stepMeasurementWeight(m: Measurement, deltaTenths: Int) {
        val next = stepWeightTenths(m.weightKg, deltaTenths, fallback = bpApp.userProfile.profile.value.weightKg)
        setMeasurementWeight(m, next)
    }

    fun setMeasurementWeight(m: Measurement, weightKg: Float?) {
        viewModelScope.launch {
            val rounded = weightKg?.let(::roundWeightTenths)
            val needsResync = _writeWeight.value && rounded != null
            dao.update(
                m.copy(
                    weightKg = rounded,
                    syncedToHc = if (needsResync) false else m.syncedToHc,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            if (rounded != null) {
                bpApp.userProfile.setWeightKg(rounded)
            }
            if (needsResync) {
                syncUnsynced()
            }
        }
    }

    /** Speichert für eine Messung, ob das Medikament eingenommen wurde (Medikation selbst bleibt nur in den Einstellungen änderbar). */
    fun setMeasurementMedicationTaken(m: Measurement, taken: Boolean) {
        viewModelScope.launch {
            val med = m.medication ?: bpApp.userProfile.profile.value.medication.trim().takeIf { it.isNotEmpty() }
            dao.update(
                m.copy(
                    medication = med,
                    medicationTaken = taken,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    /** Speichert eine optionale Notiz zu einer Messung in der Datenbank. */
    fun updateNote(m: Measurement, note: String) {
        viewModelScope.launch {
            dao.update(
                m.copy(
                    note = note.trim().takeIf { it.isNotEmpty() },
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    /** Fügt eine manuell eingegebene Messung in die Datenbank ein und synchronisiert mit Health Connect. */
    fun addManualMeasurement(
        systolic: Int,
        diastolic: Int,
        pulse: Int?,
        measuredAt: Long,
        weightKg: Float?,
        medicationTaken: Boolean,
        note: String?,
    ) {
        viewModelScope.launch {
            val profile = bpApp.userProfile.profile.value
            val roundedWeight = weightKg?.let(::roundWeightTenths)
            val med = profile.medication.trim().takeIf { it.isNotEmpty() }
            val entity = Measurement(
                systolic = systolic,
                diastolic = diastolic,
                pulse = pulse,
                measuredAt = measuredAt,
                source = "manuell",
                weightKg = roundedWeight,
                medication = med,
                medicationTaken = med != null && medicationTaken,
                note = note?.trim()?.takeIf { it.isNotEmpty() },
                updatedAt = System.currentTimeMillis(),
            )
            dao.insert(entity)
            if (roundedWeight != null) {
                bpApp.userProfile.setWeightKg(roundedWeight)
            }
            val label = "$systolic/$diastolic"
            _message.value = when (val outcome = syncUnsynced()) {
                is SyncOutcome.Synced -> "Messung $label gespeichert und mit Health Connect synchronisiert"
                is SyncOutcome.Failed -> "Messung $label gespeichert. ${outcome.message}"
                else -> "Messung $label gespeichert"
            }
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
                if (runCatching { hc.hasPermissions(hcPermissions) }.getOrDefault(false)) HcState.READY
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

    fun setWriteBp(value: Boolean) {
        prefs.edit().putBoolean("write_bp", value).apply()
        _writeBp.value = value
        refreshHc()
    }

    fun setWritePulse(value: Boolean) {
        prefs.edit().putBoolean("write_pulse", value).apply()
        _writePulse.value = value
        refreshHc()
    }

    fun setWriteWeight(value: Boolean) {
        prefs.edit().putBoolean("write_weight", value).apply()
        _writeWeight.value = value
        refreshHc()
    }

    fun syncNow() {
        viewModelScope.launch {
            when (val outcome = syncUnsynced()) {
                is SyncOutcome.Synced -> _message.value = "${outcome.count} Messung(en) synchronisiert"
                SyncOutcome.NothingToDo -> _message.value = "Alles bereits synchronisiert"
                SyncOutcome.Disabled -> _message.value = "Health-Connect-Synchronisation ist deaktiviert"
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

    fun importCsv(uri: Uri) {
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use {
                        it.bufferedReader(Charsets.UTF_8).readText()
                    } ?: error("Datei konnte nicht gelesen werden")
                }
                val parsed = CsvImporter.parse(text)
                if (parsed.measurements.isEmpty()) {
                    _message.value = "Keine gültigen Messungen in der CSV-Datei gefunden"
                    return@launch
                }
                val ids = dao.insertAll(parsed.measurements)
                val inserted = ids.count { it != -1L }
                val duplicates = parsed.measurements.size - inserted
                val syncOutcome = if (inserted > 0) syncUnsynced() else SyncOutcome.NothingToDo
                val details = buildList {
                    add("$inserted Messung(en) importiert")
                    if (duplicates > 0) add("$duplicates bereits vorhanden")
                    if (parsed.skippedRows > 0) add("${parsed.skippedRows} ungültig")
                    if (syncOutcome is SyncOutcome.Synced) add("mit Health Connect synchronisiert")
                }.joinToString(" · ")
                _message.value = details
            } catch (e: Exception) {
                _message.value = "CSV-Import fehlgeschlagen: ${e.message}"
            }
        }
    }

    // ---------- Arztbericht (PDF) ----------

    private suspend fun reportItems(days: Long?): List<Measurement> {
        val all = dao.getAll()
        if (days == null) return all
        val cutoff = System.currentTimeMillis() - days * 86_400_000L
        return all.filter { it.measuredAt >= cutoff }
    }

    fun exportPdfReport(uri: Uri, days: Long?) {
        viewModelScope.launch {
            try {
                val items = reportItems(days)
                if (items.isEmpty()) {
                    _message.value = "Keine Messungen im gewählten Zeitraum vorhanden"
                    return@launch
                }
                val profile = bpApp.userProfile.profile.value
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        PdfReportExporter.write(items, profile, out)
                    } ?: error("Datei konnte nicht geöffnet werden")
                }
                _message.value = "Arztbericht (PDF) gespeichert"
            } catch (e: Exception) {
                _message.value = "PDF-Export fehlgeschlagen: ${e.message}"
            }
        }
    }

    fun sharePdfReport(days: Long?, onReady: (Uri) -> Unit) {
        viewModelScope.launch {
            try {
                val items = reportItems(days)
                if (items.isEmpty()) {
                    _message.value = "Keine Messungen im gewählten Zeitraum vorhanden"
                    return@launch
                }
                val profile = bpApp.userProfile.profile.value
                val ctx = getApplication<Application>()
                val uri = withContext(Dispatchers.IO) {
                    val dir = File(ctx.cacheDir, "reports").apply { mkdirs() }
                    val file = File(dir, "blutdruck_arztbericht_${LocalDate.now()}.pdf")
                    file.outputStream().use { out -> PdfReportExporter.write(items, profile, out) }
                    FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
                }
                onReady(uri)
            } catch (e: Exception) {
                _message.value = "PDF-Erstellung fehlgeschlagen: ${e.message}"
            }
        }
    }
}
