package de.herzchronik.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import de.herzchronik.HerzChronikApp
import de.herzchronik.R
import de.herzchronik.sync.Notifications
import de.herzchronik.sync.ReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class AutoBackupState(
    val folderUri: String? = null,
    val folderLabel: String? = null,
    val enabled: Boolean = false,
    val hasPassword: Boolean = false,
    val lastBackupAt: Long? = null,
    val lastError: String? = null,
)

data class RestoreSummary(
    val insertedMeasurements: Int,
    val duplicateMeasurements: Int,
    val restoredProfileAndSettings: Boolean,
)

/**
 * Verwaltet manuelle Backups, Wiederherstellungen und automatische Backups in einen per Android
 * Storage Access Framework (SAF / OpenDocumentTree) gewählten Ordner.
 *
 * Ein optionales Passwort für das automatische Backup wird nicht im Klartext gespeichert, sondern
 * über einen gerätegebundenen AES-256-GCM-Schlüssel im AndroidKeyStore verschlüsselt.
 */
class AutoBackupManager(private val app: HerzChronikApp) {

    private val prefs = app.getSharedPreferences("herzchronik", Context.MODE_PRIVATE)
    private val writeMutex = Mutex()
    private var debounceJob: Job? = null

    private val _state = MutableStateFlow(readState())
    val state: StateFlow<AutoBackupState> = _state.asStateFlow()

    // ---------- Aktuellen Stand sammeln & wiederherstellen ----------

    suspend fun buildCurrentPayload(): BackupPayload = withContext(Dispatchers.IO) {
        val measurements = app.db.measurementDao().getAll()
        val profile = app.userProfile.profile.value
        val devices = app.knownDevices.known.value
        val settings = BackupSettings(
            autoScan = prefs.getBoolean("auto_scan", true),
            clockSync = prefs.getBoolean("clock_sync", false),
            writeBp = prefs.getBoolean("write_bp", true),
            writePulse = prefs.getBoolean("write_pulse", true),
            writeWeight = prefs.getBoolean("write_weight", false),
            themeMode = prefs.getString("app_theme", "brand") ?: "brand",
            reminders = ReminderScheduler.load(app),
        )
        BackupPayload(
            schemaVersion = BackupPayload.CURRENT_SCHEMA_VERSION,
            exportedAt = System.currentTimeMillis(),
            profile = profile,
            settings = settings,
            knownDevices = devices,
            measurements = measurements,
        )
    }

    suspend fun applyRestoredPayload(
        payload: BackupPayload,
        restoreSettings: Boolean = true,
    ): RestoreSummary = withContext(Dispatchers.IO) {
        val dao = app.db.measurementDao()
        val existing = dao.getAll()
        val fresh = BackupCodec.filterNewMeasurements(existing, payload.measurements)
        val ids = if (fresh.isNotEmpty()) dao.insertAll(fresh) else emptyList()
        val inserted = ids.count { it != -1L }
        val duplicates = payload.measurements.size - inserted

        if (restoreSettings) {
            app.userProfile.setName(payload.profile.name)
            app.userProfile.setBirthDate(payload.profile.birthDate)
            app.userProfile.setGender(payload.profile.gender)
            app.userProfile.setWeightKg(payload.profile.weightKg)
            app.userProfile.setMedication(payload.profile.medication)
            app.userProfile.setMedicationTakenDefault(payload.profile.medicationTakenDefault)

            prefs.edit()
                .putBoolean("auto_scan", payload.settings.autoScan)
                .putBoolean("clock_sync", payload.settings.clockSync)
                .putBoolean("write_bp", payload.settings.writeBp)
                .putBoolean("write_pulse", payload.settings.writePulse)
                .putBoolean("write_weight", payload.settings.writeWeight)
                .putString("app_theme", payload.settings.themeMode)
                .apply()

            ReminderScheduler.saveAndSync(app, payload.settings.reminders)
            app.ble.setClockSync(payload.settings.clockSync)

            for (device in payload.knownDevices) {
                if (!app.knownDevices.isKnown(device.address)) {
                    app.knownDevices.add(device.address, device.name)
                }
            }
        }

        RestoreSummary(
            insertedMeasurements = inserted,
            duplicateMeasurements = duplicates,
            restoredProfileAndSettings = restoreSettings,
        )
    }

    // ---------- SAF-Ordner & Konfiguration ----------

    fun setFolder(treeUri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { app.contentResolver.takePersistableUriPermission(treeUri, flags) }
        val label = resolveFolderLabel(treeUri)
        prefs.edit()
            .putString(KEY_URI, treeUri.toString())
            .putString(KEY_LABEL, label)
            .putBoolean(KEY_ENABLED, true)
            .remove(KEY_LAST_ERROR)
            .apply()
        _state.value = readState()
        scheduleBackup(debounceMs = 0L)
    }

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        _state.value = readState()
        if (enabled && _state.value.folderUri != null) {
            scheduleBackup(debounceMs = 0L)
        }
    }

    fun clearFolder() {
        val oldUri = prefs.getString(KEY_URI, null)?.let { runCatching { Uri.parse(it) }.getOrNull() }
        if (oldUri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { app.contentResolver.releasePersistableUriPermission(oldUri, flags) }
        }
        prefs.edit()
            .remove(KEY_URI)
            .remove(KEY_LABEL)
            .putBoolean(KEY_ENABLED, false)
            .remove(KEY_LAST_ERROR)
            .apply()
        _state.value = readState()
    }

    fun setAutoBackupPassword(password: String?) {
        if (password.isNullOrEmpty()) {
            prefs.edit().remove(KEY_PW_IV).remove(KEY_PW_ENC).apply()
        } else {
            val secretKey = getOrCreateKeystoreKey()
            val cipher = Cipher.getInstance(KEYSTORE_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val encrypted = cipher.doFinal(password.toByteArray(Charsets.UTF_8))
            val b64 = Base64.getEncoder()
            prefs.edit()
                .putString(KEY_PW_IV, b64.encodeToString(cipher.iv))
                .putString(KEY_PW_ENC, b64.encodeToString(encrypted))
                .apply()
        }
        _state.value = readState()
        if (_state.value.enabled && _state.value.folderUri != null) {
            scheduleBackup(debounceMs = 0L)
        }
    }

    fun hasAutoBackupPassword(): Boolean =
        !prefs.getString(KEY_PW_IV, null).isNullOrEmpty() &&
            !prefs.getString(KEY_PW_ENC, null).isNullOrEmpty()

    private fun readAutoBackupPassword(): String? {
        val ivB64 = prefs.getString(KEY_PW_IV, null) ?: return null
        val encB64 = prefs.getString(KEY_PW_ENC, null) ?: return null
        return runCatching {
            val b64 = Base64.getDecoder()
            val iv = b64.decode(ivB64)
            val enc = b64.decode(encB64)
            val secretKey = getOrCreateKeystoreKey()
            val cipher = Cipher.getInstance(KEYSTORE_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            String(cipher.doFinal(enc), Charsets.UTF_8)
        }.getOrNull()
    }

    /** Plant ein verzögertes automatisches Backup (z. B. nach neuer Messung oder Profiländerung). */
    fun scheduleBackup(debounceMs: Long = 2_000L) {
        val current = _state.value
        if (!current.enabled || current.folderUri == null) return
        debounceJob?.cancel()
        debounceJob = app.appScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            runBackupNow()
        }
    }

    /** Führt das SAF-Ordner-Backup sofort aus und aktualisiert Zeitstempel / Fehlerstatus. */
    suspend fun runBackupNow(): Result<String> = writeMutex.withLock {
        val uriStr = prefs.getString(KEY_URI, null)
            ?: return@withLock Result.failure(IllegalStateException("No backup folder configured"))
        val treeUri = Uri.parse(uriStr)

        return@withLock try {
            val password = readAutoBackupPassword()
            val payload = buildCurrentPayload()
            val content = withContext(Dispatchers.Default) {
                BackupCodec.encode(payload, password)
            }
            val fileName = if (!password.isNullOrEmpty()) AUTO_FILE_ENCRYPTED else AUTO_FILE_PLAIN
            withContext(Dispatchers.IO) {
                writeFileInTree(treeUri, fileName, content.toByteArray(Charsets.UTF_8))
            }
            val now = System.currentTimeMillis()
            prefs.edit()
                .putLong(KEY_LAST_AT, now)
                .remove(KEY_LAST_ERROR)
                .apply()
            _state.value = readState()
            val msg = AppLocale.wrap(app).getString(R.string.msg_auto_backup_done, fileName)
            Notifications.showBackup(app, msg)
            Result.success(fileName)
        } catch (e: Exception) {
            val err = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            prefs.edit().putString(KEY_LAST_ERROR, err).apply()
            _state.value = readState()
            Result.failure(e)
        }
    }

    // ---------- SAF DocumentsContract Hilfsfunktionen ----------

    private fun writeFileInTree(treeUri: Uri, fileName: String, bytes: ByteArray) {
        val resolver = app.contentResolver
        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
        val existingDocUri = findChildDocument(treeUri, treeDocId, fileName)
        val targetUri = existingDocUri
            ?: DocumentsContract.createDocument(resolver, parentDocUri, "application/json", fileName)
            ?: error("Could not create backup file in selected folder")

        resolver.openOutputStream(targetUri, "wt")?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: error("Could not open backup file for writing")
    }

    private fun findChildDocument(treeUri: Uri, parentDocId: String, displayName: String): Uri? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        )
        app.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            while (cursor.moveToNext()) {
                if (nameIdx >= 0 && idIdx >= 0 && cursor.getString(nameIdx) == displayName) {
                    val docId = cursor.getString(idIdx)
                    return DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                }
            }
        }
        return null
    }

    private fun resolveFolderLabel(treeUri: Uri): String {
        runCatching {
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
            app.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(0)
                    if (!name.isNullOrBlank()) return name
                }
            }
            val cleaned = treeDocId.substringAfter(':', treeDocId)
            if (cleaned.isNotBlank()) return cleaned
        }
        return treeUri.lastPathSegment?.substringAfter(':') ?: treeUri.toString()
    }

    private fun getOrCreateKeystoreKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun readState(): AutoBackupState {
        val lastAt = prefs.getLong(KEY_LAST_AT, 0L).takeIf { it > 0L }
        return AutoBackupState(
            folderUri = prefs.getString(KEY_URI, null),
            folderLabel = prefs.getString(KEY_LABEL, null),
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            hasPassword = hasAutoBackupPassword(),
            lastBackupAt = lastAt,
            lastError = prefs.getString(KEY_LAST_ERROR, null),
        )
    }

    private companion object {
        const val KEY_URI = "auto_backup_uri"
        const val KEY_LABEL = "auto_backup_label"
        const val KEY_ENABLED = "auto_backup_enabled"
        const val KEY_LAST_AT = "auto_backup_last_at"
        const val KEY_LAST_ERROR = "auto_backup_last_error"
        const val KEY_PW_IV = "auto_backup_pw_iv"
        const val KEY_PW_ENC = "auto_backup_pw_enc"

        const val AUTO_FILE_PLAIN = "herzchronik-auto-backup.json"
        const val AUTO_FILE_ENCRYPTED = "herzchronik-auto-backup.enc.json"

        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEYSTORE_ALIAS = "herzchronik_auto_backup_pw_key"
        const val KEYSTORE_TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
