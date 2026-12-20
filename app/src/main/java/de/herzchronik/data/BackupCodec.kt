package de.herzchronik.data

import de.herzchronik.ble.FoundDevice
import de.herzchronik.sync.ReminderSettings
import java.time.LocalDate

/** Alle in einem versionierten JSON-Backup gespeicherten Einstellungen. */
data class BackupSettings(
    val autoScan: Boolean = true,
    val clockSync: Boolean = false,
    val writeBp: Boolean = true,
    val writePulse: Boolean = true,
    val writeWeight: Boolean = false,
    val themeMode: String = "brand",
    val reminders: ReminderSettings = ReminderSettings(),
)

/** Vollständiger Inhalt eines HerzChronik-Backups (Schema v1). */
data class BackupPayload(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAt: Long = System.currentTimeMillis(),
    val profile: UserProfile = UserProfile(),
    val settings: BackupSettings = BackupSettings(),
    val knownDevices: List<FoundDevice> = emptyList(),
    val measurements: List<Measurement> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

/**
 * Serialisiert und deserialisiert versionierte HerzChronik-JSON-Backups
 * (wahlweise Klartext oder per [BackupCrypto] passwortverschlüsselt).
 */
object BackupCodec {

    private const val APP_NAME = "HerzChronik"

    fun isEncrypted(text: String): Boolean = BackupCrypto.isEncryptedEnvelope(text)

    fun encode(payload: BackupPayload, password: String? = null): String {
        val profileMap = linkedMapOf<String, Any?>(
            "name" to payload.profile.name,
            "birthDate" to payload.profile.birthDate?.toString(),
            "gender" to payload.profile.gender.key,
            "weightKg" to payload.profile.weightKg?.let { roundWeightTenths(it).toDouble() },
            "medication" to payload.profile.medication,
            "medicationTakenDefault" to payload.profile.medicationTakenDefault,
        )
        val remindersMap = linkedMapOf<String, Any?>(
            "morningEnabled" to payload.settings.reminders.morningEnabled,
            "morningHour" to payload.settings.reminders.morningHour,
            "morningMinute" to payload.settings.reminders.morningMinute,
            "eveningEnabled" to payload.settings.reminders.eveningEnabled,
            "eveningHour" to payload.settings.reminders.eveningHour,
            "eveningMinute" to payload.settings.reminders.eveningMinute,
        )
        val settingsMap = linkedMapOf<String, Any?>(
            "autoScan" to payload.settings.autoScan,
            "clockSync" to payload.settings.clockSync,
            "writeBp" to payload.settings.writeBp,
            "writePulse" to payload.settings.writePulse,
            "writeWeight" to payload.settings.writeWeight,
            "themeMode" to payload.settings.themeMode,
            "reminders" to remindersMap,
        )
        val devicesList = payload.knownDevices.map { d ->
            linkedMapOf<String, Any?>(
                "address" to d.address,
                "name" to d.name,
            )
        }
        val measurementsList = payload.measurements.sortedBy { it.measuredAt }.map { m ->
            linkedMapOf<String, Any?>(
                "systolic" to m.systolic,
                "diastolic" to m.diastolic,
                "pulse" to m.pulse,
                "meanArterial" to m.meanArterial,
                "measuredAt" to m.measuredAt,
                "deviceTime" to m.deviceTime,
                "source" to m.source,
                "userId" to m.userId,
                "irregularPulse" to m.irregularPulse,
                "bodyMovement" to m.bodyMovement,
                "fingerprint" to (m.fingerprint ?: fallbackFingerprint(m)),
                "weightKg" to m.weightKg?.let { roundWeightTenths(it).toDouble() },
                "medication" to m.medication,
                "medicationTaken" to m.medicationTaken,
                "note" to m.note,
            )
        }
        val root = linkedMapOf<String, Any?>(
            "app" to APP_NAME,
            "schemaVersion" to payload.schemaVersion,
            "exportedAt" to payload.exportedAt,
            "profile" to profileMap,
            "settings" to settingsMap,
            "knownDevices" to devicesList,
            "measurements" to measurementsList,
        )
        val plainJson = SimpleJson.encode(root)
        return if (!password.isNullOrEmpty()) {
            val chars = password.toCharArray()
            try {
                BackupCrypto.encrypt(plainJson, chars)
            } finally {
                chars.fill('\u0000')
            }
        } else {
            plainJson
        }
    }

    fun decode(text: String, password: String? = null): BackupPayload {
        val plainJson = if (isEncrypted(text)) {
            if (password.isNullOrEmpty()) {
                throw BackupDecryptionException("Password required")
            }
            val chars = password.toCharArray()
            try {
                BackupCrypto.decrypt(text, chars)
            } finally {
                chars.fill('\u0000')
            }
        } else {
            text
        }
        val root = SimpleJson.parseObject(plainJson)
        val app = root["app"] as? String
        if (app != APP_NAME) {
            throw IllegalArgumentException("Not a HerzChronik backup file")
        }
        val schemaVersion = root.int("schemaVersion")
            ?: throw IllegalArgumentException("Missing schemaVersion")
        if (schemaVersion < 1 || schemaVersion > BackupPayload.CURRENT_SCHEMA_VERSION) {
            throw IllegalArgumentException("Unsupported backup schemaVersion: $schemaVersion")
        }
        val exportedAt = root.long("exportedAt") ?: System.currentTimeMillis()

        val profileObj = root.obj("profile")
        val profile = UserProfile(
            name = profileObj?.str("name").orEmpty(),
            birthDate = profileObj?.str("birthDate")?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            gender = Gender.fromKey(profileObj?.str("gender")),
            weightKg = profileObj?.float("weightKg")?.takeIf { it in 20f..350f }?.let(::roundWeightTenths),
            medication = profileObj?.str("medication").orEmpty(),
            medicationTakenDefault = profileObj?.bool("medicationTakenDefault") ?: false,
        )

        val settingsObj = root.obj("settings")
        val remObj = settingsObj?.obj("reminders")
        val settings = BackupSettings(
            autoScan = settingsObj?.bool("autoScan") ?: true,
            clockSync = settingsObj?.bool("clockSync") ?: false,
            writeBp = settingsObj?.bool("writeBp") ?: true,
            writePulse = settingsObj?.bool("writePulse") ?: true,
            writeWeight = settingsObj?.bool("writeWeight") ?: false,
            themeMode = settingsObj?.str("themeMode") ?: "brand",
            reminders = ReminderSettings(
                morningEnabled = remObj?.bool("morningEnabled") ?: false,
                morningHour = (remObj?.int("morningHour") ?: 8).coerceIn(0, 23),
                morningMinute = (remObj?.int("morningMinute") ?: 0).coerceIn(0, 59),
                eveningEnabled = remObj?.bool("eveningEnabled") ?: false,
                eveningHour = (remObj?.int("eveningHour") ?: 20).coerceIn(0, 23),
                eveningMinute = (remObj?.int("eveningMinute") ?: 0).coerceIn(0, 59),
            ),
        )

        val devices = root.list("knownDevices").mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            @Suppress("UNCHECKED_CAST")
            val m = map as Map<String, Any?>
            val addr = m.str("address")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            FoundDevice(name = m.str("name")?.takeIf { it.isNotBlank() }, address = addr)
        }

        val now = System.currentTimeMillis()
        val measurements = root.list("measurements").mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            @Suppress("UNCHECKED_CAST")
            val m = map as Map<String, Any?>
            val sys = m.int("systolic")?.takeIf { it in 40..300 } ?: return@mapNotNull null
            val dia = m.int("diastolic")?.takeIf { it in 20..200 } ?: return@mapNotNull null
            val measuredAt = m.long("measuredAt")?.takeIf { it > 0L } ?: return@mapNotNull null
            val pulse = m.int("pulse")?.takeIf { it in 20..250 }
            val meanArterial = m.int("meanArterial")?.takeIf { it in 20..250 }
            val weightKg = m.float("weightKg")?.takeIf { it in 20f..350f }?.let(::roundWeightTenths)
            val medication = m.str("medication")?.trim()?.takeIf { it.isNotEmpty() }
            val entity = Measurement(
                systolic = sys,
                diastolic = dia,
                pulse = pulse,
                meanArterial = meanArterial,
                measuredAt = measuredAt,
                deviceTime = m.long("deviceTime"),
                source = m.str("source")?.takeIf { it.isNotBlank() } ?: "backup",
                userId = m.int("userId"),
                irregularPulse = m.bool("irregularPulse") ?: false,
                bodyMovement = m.bool("bodyMovement") ?: false,
                fingerprint = m.str("fingerprint")?.takeIf { it.isNotBlank() },
                syncedToHc = false,
                updatedAt = now,
                weightKg = weightKg,
                medication = medication,
                medicationTaken = medication != null && (m.bool("medicationTaken") ?: false),
                note = m.str("note")?.trim()?.takeIf { it.isNotEmpty() },
            )
            if (entity.fingerprint == null) entity.copy(fingerprint = fallbackFingerprint(entity)) else entity
        }

        return BackupPayload(
            schemaVersion = schemaVersion,
            exportedAt = exportedAt,
            profile = profile,
            settings = settings,
            knownDevices = devices,
            measurements = measurements,
        )
    }

    /** Stabiler Fingerprint für Messungen ohne eigenen Geräte-Fingerprint (z. B. manuelle Einträge). */
    fun fallbackFingerprint(m: Measurement): String =
        "hc-bak:${m.measuredAt}:${m.systolic}:${m.diastolic}:${m.pulse ?: -1}"

    /** Filtert Messungen heraus, die bereits per Fingerprint oder (Zeitstempel ±60 s + Sys/Dia) existieren. */
    fun filterNewMeasurements(
        existing: List<Measurement>,
        incoming: List<Measurement>,
    ): List<Measurement> {
        val existingFingerprints = existing.mapNotNull { it.fingerprint }.toHashSet()
        val seenIncomingFingerprints = HashSet<String>()
        val result = ArrayList<Measurement>()
        for (m in incoming) {
            val fp = m.fingerprint ?: fallbackFingerprint(m)
            if (fp in existingFingerprints || fp in seenIncomingFingerprints) continue
            val semanticDup = existing.any { ex ->
                ex.systolic == m.systolic &&
                    ex.diastolic == m.diastolic &&
                    kotlin.math.abs(ex.measuredAt - m.measuredAt) <= 60_000L
            }
            if (semanticDup) continue
            seenIncomingFingerprints += fp
            result += if (m.fingerprint == null) m.copy(fingerprint = fp) else m
        }
        return result
    }

    @Suppress("UNCHECKED_CAST")
    private fun Map<String, Any?>.obj(key: String): Map<String, Any?>? = this[key] as? Map<String, Any?>
    private fun Map<String, Any?>.list(key: String): List<Any?> = (this[key] as? List<Any?>).orEmpty()
    private fun Map<String, Any?>.str(key: String): String? = this[key] as? String
    private fun Map<String, Any?>.bool(key: String): Boolean? = this[key] as? Boolean
    private fun Map<String, Any?>.int(key: String): Int? = (this[key] as? Number)?.toInt()
    private fun Map<String, Any?>.long(key: String): Long? = (this[key] as? Number)?.toLong()
    private fun Map<String, Any?>.float(key: String): Float? = (this[key] as? Number)?.toFloat()
}
