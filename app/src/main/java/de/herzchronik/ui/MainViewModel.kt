package de.herzchronik.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.health.connect.client.HealthConnectClient
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.herzchronik.HerzChronikApp
import de.herzchronik.R
import de.herzchronik.data.AppLanguage
import de.herzchronik.data.AppLocale
import de.herzchronik.data.AutoBackupState
import de.herzchronik.data.BackupCodec
import de.herzchronik.data.BackupDecryptionException
import de.herzchronik.data.CsvExporter
import de.herzchronik.data.CsvImporter
import de.herzchronik.data.Gender
import de.herzchronik.data.Measurement
import de.herzchronik.data.PdfReportExporter
import de.herzchronik.data.UserProfile
import de.herzchronik.data.roundWeightTenths
import de.herzchronik.data.stepWeightTenths
import de.herzchronik.sync.Notifications
import de.herzchronik.sync.PendingItem
import de.herzchronik.sync.ReminderScheduler
import de.herzchronik.sync.ReminderSettings
import de.herzchronik.sync.SyncOutcome
import de.herzchronik.sync.SyncService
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

    private val herzChronikApp = app as HerzChronikApp
    private val dao = herzChronikApp.db.measurementDao()
    private val ble = herzChronikApp.ble
    private val hc = herzChronikApp.hc
    private val autoBackup = herzChronikApp.autoBackup
    private val coordinator = herzChronikApp.coordinator
    private val prefs = app.getSharedPreferences("herzchronik", Context.MODE_PRIVATE)

    val measurements: StateFlow<List<Measurement>> =
        dao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val bleState = ble.state

    /** Bekannte Geräte (Rückfrage bestätigt oder manuell ausgewählt). */
    val knownDevices = herzChronikApp.knownDevices.known

    /** Neu gefundenes Blutdruckgerät, über das noch entschieden werden muss (Dialog in der App). */
    val pendingNewDevice = herzChronikApp.pendingNewDevice

    /** Ältere Messungen vom Gerät, die in der Tabelle geprüft und übernommen werden können. */
    val pending: StateFlow<List<PendingItem>> = coordinator.pendingOlder

    /** Persönliche Profildaten (Geburtsdatum, Geschlecht, Gewicht). */
    val userProfile: StateFlow<UserProfile> = herzChronikApp.userProfile.profile

    /** Status des automatischen SAF-Ordner-Backups. */
    val autoBackupState: StateFlow<AutoBackupState> = autoBackup.state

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

    private val _reminders = MutableStateFlow(ReminderScheduler.load(herzChronikApp))
    val reminders = _reminders.asStateFlow()

    private val _themeMode = MutableStateFlow(loadThemeMode(herzChronikApp))
    val themeMode = _themeMode.asStateFlow()

    val hcPermissions get() = hc.permissionsFor(_writeBp.value, _writePulse.value, _writeWeight.value)

    private fun str(resId: Int, vararg args: Any): String =
        AppLocale.wrap(herzChronikApp).getString(resId, *args)

    init {
        viewModelScope.launch {
            coordinator.messages.collect { text -> if (coordinator.uiVisible) _message.value = text }
        }
        ble.setClockSync(prefs.getBoolean("clock_sync", false))
        refreshHc()
    }

    fun setName(name: String) {
        herzChronikApp.userProfile.setName(name)
        autoBackup.scheduleBackup()
    }

    fun setBirthDate(date: LocalDate?) {
        herzChronikApp.userProfile.setBirthDate(date)
        autoBackup.scheduleBackup()
    }

    fun setGender(gender: Gender) {
        herzChronikApp.userProfile.setGender(gender)
        autoBackup.scheduleBackup()
    }

    fun setWeightKg(weightKg: Float?) {
        herzChronikApp.userProfile.setWeightKg(weightKg)
        autoBackup.scheduleBackup()
    }

    fun setMedication(medication: String) {
        herzChronikApp.userProfile.setMedication(medication)
        autoBackup.scheduleBackup()
    }

    fun updateReminders(updated: ReminderSettings) {
        _reminders.value = updated
        ReminderScheduler.saveAndSync(herzChronikApp, updated)
        autoBackup.scheduleBackup()
    }

    // ---------- Geräte ----------

    /** Manuelle Auswahl in der Geräteliste zählt als Bestätigung. */
    fun selectDevice(address: String, name: String?) {
        herzChronikApp.knownDevices.add(address, name)
        ble.stopScan()
        autoBackup.scheduleBackup()
        _message.value = str(R.string.msg_device_added, name ?: address)
    }

    fun removeKnownDevice(address: String) {
        herzChronikApp.knownDevices.remove(address)
        autoBackup.scheduleBackup()
    }

    /** Antwort auf den Dialog "Neues Blutdruckgerät gefunden". */
    fun answerNewDevice(add: Boolean) {
        val device = pendingNewDevice.value ?: return
        herzChronikApp.decideNewDevice(device.address, device.name, add)
        if (add) autoBackup.scheduleBackup()
        val label = device.name ?: device.address
        _message.value = if (add) str(R.string.msg_device_added_wait, label) else str(R.string.msg_device_ignored, label)
    }

    fun startScan() = ble.startScan()
    fun stopScan() = ble.stopScan()

    // ---------- Automatische Dauersuche (nur bei sichtbarer App) ----------

    private val _autoEnabled = MutableStateFlow(prefs.getBoolean("auto_scan", true))
    val autoEnabled = _autoEnabled.asStateFlow()

    fun setAutoEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("auto_scan", enabled).apply()
        _autoEnabled.value = enabled
        herzChronikApp.reconcileScanning()
        autoBackup.scheduleBackup()
    }

    // ---------- Hintergrunddienst ----------

    private val _serviceEnabled = MutableStateFlow(herzChronikApp.serviceEnabled)
    val serviceEnabled = _serviceEnabled.asStateFlow()

    /** Schalter "Im Hintergrund auf das Gerät warten". Berechtigungen fragt die Oberfläche vorher ab. */
    fun setServiceEnabled(enabled: Boolean) {
        herzChronikApp.serviceEnabled = enabled
        _serviceEnabled.value = enabled
        val ctx = getApplication<Application>()
        if (enabled) startService() else ctx.stopService(Intent(ctx, SyncService::class.java))
    }

    private fun startService() {
        val ctx = getApplication<Application>()
        try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, SyncService::class.java))
        } catch (e: Exception) {
            _message.value = str(R.string.msg_service_start_failed, e.message.orEmpty())
        }
    }

    /** Aktualisiert die Dienst-Benachrichtigung sofort (z. B. nachdem die Berechtigung erteilt wurde). */
    fun refreshServiceNotification() {
        if (herzChronikApp.serviceRunning) {
            Notifications.updateService(herzChronikApp, ble.state.value.status)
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
        autoBackup.scheduleBackup()
    }

    // ---------- Lebenszyklus ----------

    /** App kommt in den Vordergrund: schneller scannen, Suche und Dienst bei Bedarf starten. */
    fun onForeground() {
        coordinator.uiVisible = true
        ble.setUiVisible(true)
        _serviceEnabled.value = herzChronikApp.serviceEnabled // der Dienst kann über seine Benachrichtigung beendet worden sein
        if (herzChronikApp.serviceEnabled && !herzChronikApp.serviceRunning) startService()
        refreshServiceNotification()
        herzChronikApp.reconcileScanning()
    }

    /** App verlässt den Vordergrund: die Suche läuft nur weiter, wenn der Hintergrunddienst läuft. */
    fun onBackground() {
        coordinator.uiVisible = false
        ble.setUiVisible(false)
        herzChronikApp.reconcileScanning()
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
            autoBackup.scheduleBackup()
            val outcome = syncUnsynced()
            if (outcome is SyncOutcome.Failed) _message.value = outcome.message
        }
    }

    /** Ändert das Gewicht einer Messung in 0,1-kg-Schritten und speichert es in Datenbank & Einstellungen. */
    fun stepMeasurementWeight(m: Measurement, deltaTenths: Int) {
        val next = stepWeightTenths(m.weightKg, deltaTenths, fallback = herzChronikApp.userProfile.profile.value.weightKg)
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
                herzChronikApp.userProfile.setWeightKg(rounded)
            }
            autoBackup.scheduleBackup()
            if (needsResync) {
                syncUnsynced()
            }
        }
    }

    /** Speichert für eine Messung, ob das Medikament eingenommen wurde (Medikation selbst bleibt nur in den Einstellungen änderbar). */
    fun setMeasurementMedicationTaken(m: Measurement, taken: Boolean) {
        viewModelScope.launch {
            val med = m.medication ?: herzChronikApp.userProfile.profile.value.medication.trim().takeIf { it.isNotEmpty() }
            dao.update(
                m.copy(
                    medication = med,
                    medicationTaken = taken,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            herzChronikApp.userProfile.setMedicationTakenDefault(taken)
            autoBackup.scheduleBackup()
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
            autoBackup.scheduleBackup()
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
            val profile = herzChronikApp.userProfile.profile.value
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
                herzChronikApp.userProfile.setWeightKg(roundedWeight)
            }
            if (med != null) {
                herzChronikApp.userProfile.setMedicationTakenDefault(medicationTaken)
            }
            autoBackup.scheduleBackup()
            val label = "$systolic/$diastolic"
            _message.value = when (val outcome = syncUnsynced()) {
                is SyncOutcome.Synced -> str(R.string.msg_saved_and_synced, label, "")
                is SyncOutcome.Failed -> str(R.string.msg_saved_hc_failed, label, outcome.message, "")
                else -> str(R.string.msg_saved_only, label, "")
            }
        }
    }

    fun delete(m: Measurement) {
        viewModelScope.launch {
            if (m.syncedToHc && refreshHcNow() == HcState.READY) {
                runCatching { hc.delete(m.id) }
            }
            dao.delete(m)
            autoBackup.scheduleBackup()
            _message.value = str(R.string.msg_measurement_deleted)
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
                _message.value = str(R.string.msg_hc_perms_denied)
            }
        }
    }

    fun setWriteBp(value: Boolean) {
        prefs.edit().putBoolean("write_bp", value).apply()
        _writeBp.value = value
        autoBackup.scheduleBackup()
        refreshHc()
    }

    fun setWritePulse(value: Boolean) {
        prefs.edit().putBoolean("write_pulse", value).apply()
        _writePulse.value = value
        autoBackup.scheduleBackup()
        refreshHc()
    }

    fun setWriteWeight(value: Boolean) {
        prefs.edit().putBoolean("write_weight", value).apply()
        _writeWeight.value = value
        autoBackup.scheduleBackup()
        refreshHc()
    }

    fun syncNow() {
        viewModelScope.launch {
            when (val outcome = syncUnsynced()) {
                is SyncOutcome.Synced -> _message.value = str(R.string.msg_hc_synced_count, outcome.count)
                SyncOutcome.NothingToDo -> _message.value = str(R.string.msg_hc_already_synced)
                SyncOutcome.Disabled -> _message.value = str(R.string.msg_hc_sync_disabled)
                SyncOutcome.NotReady -> _message.value = str(R.string.msg_hc_not_ready)
                is SyncOutcome.Failed -> _message.value = outcome.message
            }
        }
    }

    /** Importiert vorhandene Messungen aus Health Connect (fordert ggf. zuerst Lese-Berechtigungen an). */
    fun importFromHealthConnect(onNeedsPermissions: (Set<String>) -> Unit) {
        viewModelScope.launch {
            if (hc.sdkStatus() != HealthConnectClient.SDK_AVAILABLE) {
                _message.value = str(R.string.msg_hc_not_ready)
                return@launch
            }
            if (!hc.hasReadBloodPressurePermission()) {
                onNeedsPermissions(hc.readPermissions())
                return@launch
            }
            performHealthConnectImport()
        }
    }

    fun onHcImportPermissionResult() {
        viewModelScope.launch {
            if (hc.hasReadBloodPressurePermission()) {
                performHealthConnectImport()
            } else {
                _message.value = str(R.string.msg_hc_read_perms_denied)
            }
        }
    }

    private suspend fun performHealthConnectImport() {
        try {
            val fromHc = withContext(Dispatchers.IO) { hc.readMeasurements() }
            if (fromHc.isEmpty()) {
                _message.value = str(R.string.msg_hc_import_none)
                return
            }
            val existing = withContext(Dispatchers.IO) { dao.getAll() }
            val fresh = BackupCodec.filterNewMeasurements(existing, fromHc)
            val ids = if (fresh.isNotEmpty()) withContext(Dispatchers.IO) { dao.insertAll(fresh) } else emptyList()
            val inserted = ids.count { it != -1L }
            val duplicates = fromHc.size - inserted
            if (inserted > 0) autoBackup.scheduleBackup()
            val summary = if (inserted == 0 && duplicates > 0) {
                "${str(R.string.msg_hc_import_none)} · ${str(R.string.msg_csv_duplicates_count, duplicates)}"
            } else {
                buildList {
                    add(str(R.string.msg_hc_import_done, inserted))
                    if (duplicates > 0) add(str(R.string.msg_csv_duplicates_count, duplicates))
                }.joinToString(" · ")
            }
            _message.value = summary
            if (inserted > 0) Notifications.showHcImport(herzChronikApp, summary)
        } catch (e: Exception) {
            _message.value = str(R.string.msg_hc_import_failed, e.message.orEmpty())
        }
    }

    /** Synchronisiert über den gemeinsamen Koordinator (derselbe wie im Hintergrunddienst). */
    private suspend fun syncUnsynced(): SyncOutcome {
        val outcome = coordinator.syncUnsynced()
        refreshHcNow()
        return outcome
    }

    // ---------- Versioniertes JSON-Backup & Automatisches SAF-Ordner-Backup ----------

    fun exportBackup(uri: Uri, password: String?) {
        viewModelScope.launch {
            try {
                val payload = autoBackup.buildCurrentPayload()
                val encoded = withContext(Dispatchers.Default) {
                    BackupCodec.encode(payload, password?.takeIf { it.isNotEmpty() })
                }
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use {
                        it.write(encoded.toByteArray(Charsets.UTF_8))
                    } ?: error(str(R.string.msg_file_open_failed))
                }
                val msg = str(
                    if (password.isNullOrEmpty()) R.string.msg_backup_exported
                    else R.string.msg_backup_exported_encrypted,
                )
                _message.value = msg
                Notifications.showBackup(herzChronikApp, msg)
            } catch (e: Exception) {
                _message.value = str(R.string.msg_backup_export_failed, e.message.orEmpty())
            }
        }
    }

    fun inspectBackupFile(uri: Uri, onLoaded: (content: String, isEncrypted: Boolean) -> Unit) {
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use {
                        it.bufferedReader(Charsets.UTF_8).readText()
                    } ?: error(str(R.string.msg_file_read_failed))
                }
                val encrypted = BackupCodec.isEncrypted(text)
                onLoaded(text, encrypted)
            } catch (e: Exception) {
                _message.value = str(R.string.msg_backup_restore_failed, e.message.orEmpty())
            }
        }
    }

    fun restoreBackupContent(
        text: String,
        password: String?,
        restoreSettings: Boolean,
        onResult: (success: Boolean) -> Unit,
    ) {
        viewModelScope.launch {
            try {
                val payload = withContext(Dispatchers.Default) {
                    BackupCodec.decode(text, password?.takeIf { it.isNotEmpty() })
                }
                val summary = autoBackup.applyRestoredPayload(payload, restoreSettings)
                if (restoreSettings) {
                    _autoEnabled.value = payload.settings.autoScan
                    _clockSync.value = payload.settings.clockSync
                    _writeBp.value = payload.settings.writeBp
                    _writePulse.value = payload.settings.writePulse
                    _writeWeight.value = payload.settings.writeWeight
                    _reminders.value = payload.settings.reminders
                    _themeMode.value = loadThemeMode(herzChronikApp)
                    herzChronikApp.reconcileScanning()
                    refreshHc()
                }
                val syncOutcome = if (summary.insertedMeasurements > 0) syncUnsynced() else SyncOutcome.NothingToDo
                if (summary.insertedMeasurements > 0 || restoreSettings) {
                    autoBackup.scheduleBackup()
                }
                val details = buildList {
                    add(str(R.string.msg_backup_restored_count, summary.insertedMeasurements))
                    if (summary.duplicateMeasurements > 0) {
                        add(str(R.string.msg_csv_duplicates_count, summary.duplicateMeasurements))
                    }
                    if (summary.restoredProfileAndSettings) {
                        add(str(R.string.msg_backup_restored_settings))
                    }
                    if (syncOutcome is SyncOutcome.Synced) {
                        add(str(R.string.msg_csv_synced_suffix))
                    }
                }.joinToString(" · ")
                _message.value = details
                Notifications.showBackup(herzChronikApp, details)
                onResult(true)
            } catch (_: BackupDecryptionException) {
                _message.value = str(R.string.msg_backup_wrong_password)
                onResult(false)
            } catch (e: Exception) {
                _message.value = str(R.string.msg_backup_restore_failed, e.message.orEmpty())
                onResult(false)
            }
        }
    }

    fun setAutoBackupFolder(treeUri: Uri) {
        autoBackup.setFolder(treeUri)
        val label = autoBackup.state.value.folderLabel ?: treeUri.toString()
        _message.value = str(R.string.msg_auto_backup_folder_set, label)
    }

    fun setAutoBackupEnabled(enabled: Boolean) {
        autoBackup.setEnabled(enabled)
    }

    fun clearAutoBackupFolder() {
        autoBackup.clearFolder()
        _message.value = str(R.string.msg_auto_backup_folder_cleared)
    }

    fun setAutoBackupPassword(password: String?) {
        autoBackup.setAutoBackupPassword(password)
        _message.value = str(
            if (password.isNullOrEmpty()) R.string.msg_auto_backup_pw_cleared
            else R.string.msg_auto_backup_pw_saved,
        )
    }

    fun runAutoBackupNow() {
        viewModelScope.launch {
            val result = autoBackup.runBackupNow()
            _message.value = result.fold(
                onSuccess = { fileName -> str(R.string.msg_auto_backup_done, fileName) },
                onFailure = { e -> str(R.string.msg_auto_backup_failed, e.message.orEmpty()) },
            )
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
                    } ?: error(str(R.string.msg_file_open_failed))
                }
                _message.value = str(R.string.msg_csv_exported)
            } catch (e: Exception) {
                _message.value = str(R.string.msg_export_failed, e.message.orEmpty())
            }
        }
    }

    fun importCsv(uri: Uri) {
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use {
                        it.bufferedReader(Charsets.UTF_8).readText()
                    } ?: error(str(R.string.msg_file_read_failed))
                }
                val parsed = CsvImporter.parse(text)
                if (parsed.measurements.isEmpty()) {
                    _message.value = str(R.string.msg_csv_empty)
                    return@launch
                }
                val ids = dao.insertAll(parsed.measurements)
                val inserted = ids.count { it != -1L }
                val duplicates = parsed.measurements.size - inserted
                val syncOutcome = if (inserted > 0) syncUnsynced() else SyncOutcome.NothingToDo
                val details = buildList {
                    add(str(R.string.msg_csv_imported_count, inserted))
                    if (duplicates > 0) add(str(R.string.msg_csv_duplicates_count, duplicates))
                    if (parsed.skippedRows > 0) add(str(R.string.msg_csv_invalid_count, parsed.skippedRows))
                    if (syncOutcome is SyncOutcome.Synced) add(str(R.string.msg_csv_synced_suffix))
                }.joinToString(" · ")
                _message.value = details
            } catch (e: Exception) {
                _message.value = str(R.string.msg_csv_import_failed, e.message.orEmpty())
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
                    _message.value = str(R.string.msg_pdf_no_data_range)
                    return@launch
                }
                val profile = herzChronikApp.userProfile.profile.value
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        PdfReportExporter.write(herzChronikApp, items, profile, out)
                    } ?: error(str(R.string.msg_file_open_failed))
                }
                _message.value = str(R.string.msg_pdf_saved)
            } catch (e: Exception) {
                _message.value = str(R.string.msg_pdf_export_failed, e.message.orEmpty())
            }
        }
    }

    fun sharePdfReport(days: Long?, onReady: (Uri) -> Unit) {
        viewModelScope.launch {
            try {
                val items = reportItems(days)
                if (items.isEmpty()) {
                    _message.value = str(R.string.msg_pdf_no_data_range)
                    return@launch
                }
                val profile = herzChronikApp.userProfile.profile.value
                val ctx = getApplication<Application>()
                val uri = withContext(Dispatchers.IO) {
                    val dir = File(ctx.cacheDir, "reports").apply { mkdirs() }
                    val file = File(dir, "blutdruck_arztbericht_${LocalDate.now()}.pdf")
                    file.outputStream().use { out -> PdfReportExporter.write(ctx, items, profile, out) }
                    FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
                }
                onReady(uri)
            } catch (e: Exception) {
                _message.value = str(R.string.msg_pdf_create_failed, e.message.orEmpty())
            }
        }
    }

    fun onLanguageChanged(language: AppLanguage, activity: android.app.Activity?) {
        AppLocale.set(herzChronikApp, language, activity)
        Notifications.ensureChannels(herzChronikApp)
    }

    fun setThemeMode(mode: AppThemeMode) {
        saveThemeMode(herzChronikApp, mode)
        _themeMode.value = mode
        autoBackup.scheduleBackup()
    }
}
