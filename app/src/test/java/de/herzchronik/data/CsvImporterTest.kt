package de.herzchronik.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class CsvImporterTest {

    @Test
    fun roundTripPreservesAllFieldsIncludingQuotes() {
        val original = listOf(
            Measurement(
                id = 1,
                systolic = 124,
                diastolic = 78,
                pulse = 66,
                meanArterial = 93,
                measuredAt = 1_766_050_000_000L,
                source = "aktuell",
                irregularPulse = true,
                syncedToHc = true,
                weightKg = 80.3f,
                medication = "Ramipril 5 mg",
                medicationTaken = true,
                note = "nach Sport; \"linker Arm\"",
            ),
            Measurement(
                id = 2,
                systolic = 118,
                diastolic = 74,
                pulse = null,
                measuredAt = 1_766_090_000_000L,
                source = "manuell",
                weightKg = null,
                medication = null,
                medicationTaken = false,
                note = null,
            ),
        )

        val csv = CsvExporter.toCsv(original, ZoneOffset.UTC)
        val parsed = CsvImporter.parse(csv, ZoneOffset.UTC)

        assertEquals(0, parsed.skippedRows)
        assertEquals(2, parsed.measurements.size)

        val first = parsed.measurements[0]
        assertEquals(124, first.systolic)
        assertEquals(78, first.diastolic)
        assertEquals(66, first.pulse)
        assertEquals(93, first.meanArterial)
        assertEquals(80.3f, first.weightKg!!, 0.0001f)
        assertEquals("Ramipril 5 mg", first.medication)
        assertTrue(first.medicationTaken)
        assertEquals("nach Sport; \"linker Arm\"", first.note)
        assertTrue(first.irregularPulse)
        assertTrue(first.syncedToHc)

        val second = parsed.measurements[1]
        assertEquals(118, second.systolic)
        assertEquals(74, second.diastolic)
        assertEquals(null, second.pulse)
        assertEquals(null, second.weightKg)
        assertFalse(second.medicationTaken)
    }

    @Test
    fun skipsInvalidRowsGracefully() {
        val csv = """
            datum;uhrzeit;systolisch_mmHg;diastolisch_mmHg
            18.12.2026;08:15;120;80
            ungueltig;08:15;abc;80
        """.trimIndent()
        val parsed = CsvImporter.parse(csv, ZoneOffset.UTC)
        assertEquals(1, parsed.measurements.size)
        assertEquals(1, parsed.skippedRows)
        assertEquals(120, parsed.measurements[0].systolic)
    }
}
