package de.herzchronik.data

import de.herzchronik.ble.FoundDevice
import de.herzchronik.sync.ReminderSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BackupCodecAndCryptoTest {

    private fun samplePayload(): BackupPayload = BackupPayload(
        schemaVersion = BackupPayload.CURRENT_SCHEMA_VERSION,
        exportedAt = 1_766_000_000_000L,
        profile = UserProfile(
            name = "Max \"Muster\" Müller",
            birthDate = LocalDate.of(1978, 5, 14),
            gender = Gender.MALE,
            weightKg = 75.4f,
            medication = "Ramipril 5 mg",
            medicationTakenDefault = true,
        ),
        settings = BackupSettings(
            autoScan = true,
            clockSync = true,
            writeBp = true,
            writePulse = false,
            writeWeight = true,
            themeMode = "dynamic",
            reminders = ReminderSettings(
                morningEnabled = true,
                morningHour = 7,
                morningMinute = 30,
                eveningEnabled = true,
                eveningHour = 20,
                eveningMinute = 15,
            ),
        ),
        knownDevices = listOf(
            FoundDevice(name = "1490BS", address = "00:11:22:33:44:55"),
        ),
        measurements = listOf(
            Measurement(
                systolic = 118,
                diastolic = 75,
                pulse = 63,
                meanArterial = 89,
                measuredAt = 1_765_900_000_000L,
                deviceTime = 1_765_900_000_000L,
                source = "1490BS",
                irregularPulse = false,
                bodyMovement = false,
                fingerprint = "fp-1",
                weightKg = 75.4f,
                medication = "Ramipril 5 mg",
                medicationTaken = true,
                note = "Morgens nach Ruhepause\nZweite Zeile mit \"Anführungszeichen\" \\ Backslash",
            ),
            Measurement(
                systolic = 129,
                diastolic = 82,
                pulse = null,
                measuredAt = 1_765_950_000_000L,
                source = "manuell",
                fingerprint = null,
                weightKg = null,
                medication = null,
                medicationTaken = false,
                note = null,
            ),
        ),
    )

    @Test
    fun plainJsonRoundTripPreservesAllFields() {
        val original = samplePayload()
        val encoded = BackupCodec.encode(original, password = null)

        assertFalse(BackupCodec.isEncrypted(encoded))
        val decoded = BackupCodec.decode(encoded, password = null)

        assertEquals(original.schemaVersion, decoded.schemaVersion)
        assertEquals(original.exportedAt, decoded.exportedAt)
        assertEquals(original.profile, decoded.profile)
        assertEquals(original.settings, decoded.settings)
        assertEquals(original.knownDevices, decoded.knownDevices)
        assertEquals(2, decoded.measurements.size)

        val first = decoded.measurements[0]
        assertEquals(118, first.systolic)
        assertEquals(75, first.diastolic)
        assertEquals(63, first.pulse)
        assertEquals(75.4f, first.weightKg)
        assertEquals("Ramipril 5 mg", first.medication)
        assertTrue(first.medicationTaken)
        assertEquals(original.measurements[0].note, first.note)
        assertEquals("fp-1", first.fingerprint)

        val second = decoded.measurements[1]
        assertEquals(129, second.systolic)
        assertEquals(82, second.diastolic)
        assertEquals(null, second.pulse)
        assertTrue(second.fingerprint?.startsWith("hc-bak:") == true)
    }

    @Test
    fun encryptedRoundTripAndWrongPasswordRejected() {
        val original = samplePayload()
        val encoded = BackupCodec.encode(original, password = "Geheimes-Passwort!42")

        assertTrue(BackupCodec.isEncrypted(encoded))
        assertFalse(encoded.contains("Ramipril"))
        assertFalse(encoded.contains("Müller"))

        val decoded = BackupCodec.decode(encoded, password = "Geheimes-Passwort!42")
        assertEquals(original.profile.name, decoded.profile.name)
        assertEquals(original.measurements.size, decoded.measurements.size)

        assertThrows(BackupDecryptionException::class.java) {
            BackupCodec.decode(encoded, password = "falsches-passwort")
        }
        assertThrows(BackupDecryptionException::class.java) {
            BackupCodec.decode(encoded, password = null)
        }
    }

    @Test
    fun filterNewMeasurementsDeduplicatesByFingerprintAndTimestamp() {
        val t0 = 1_765_900_000_000L
        val existing = listOf(
            Measurement(systolic = 120, diastolic = 80, measuredAt = t0, source = "1490BS", fingerprint = "fp-1"),
            Measurement(systolic = 130, diastolic = 85, measuredAt = t0 + 3_600_000L, source = "manuell", fingerprint = null),
        )
        val incoming = listOf(
            // Gleicher Fingerprint -> Duplikat
            Measurement(systolic = 120, diastolic = 80, measuredAt = t0, source = "backup", fingerprint = "fp-1"),
            // Gleicher Wert innerhalb ±60 s ohne gleichen Fingerprint -> semantisches Duplikat
            Measurement(systolic = 130, diastolic = 85, measuredAt = t0 + 3_600_000L + 15_000L, source = "Health Connect", fingerprint = "hc:abc"),
            // Wirklich neue Messung
            Measurement(systolic = 125, diastolic = 79, measuredAt = t0 + 7_200_000L, source = "Health Connect", fingerprint = "hc:def"),
        )

        val fresh = BackupCodec.filterNewMeasurements(existing, incoming)
        assertEquals(1, fresh.size)
        assertEquals("hc:def", fresh[0].fingerprint)
    }
}
