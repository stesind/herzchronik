package de.herzchronik.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class WeightAndCsvTest {

    @Test
    fun stepWeightTenthsIsExactWithoutFloatDrift() {
        var w: Float? = 80.0f
        repeat(3) { w = stepWeightTenths(w, +1) }
        assertEquals(80.3f, w!!, 0.0001f)
        repeat(5) { w = stepWeightTenths(w, -1) }
        assertEquals(79.8f, w!!, 0.0001f)
    }

    @Test
    fun stepWeightUsesFallbackAndBounds() {
        assertEquals(75.1f, stepWeightTenths(null, +1, fallback = 75.0f), 0.0001f)
        assertEquals(20.0f, stepWeightTenths(20.0f, -1), 0.0001f)
        assertEquals(350.0f, stepWeightTenths(350.0f, +1), 0.0001f)
    }

    @Test
    fun csvExportsWeightAndMedicationColumns() {
        val m = Measurement(
            id = 1,
            systolic = 122,
            diastolic = 78,
            pulse = 68,
            measuredAt = 1_700_000_000_000L,
            source = "aktuell",
            weightKg = 80.3f,
            medication = "Ramipril 5 mg",
            medicationTaken = true,
            note = "nach Sport",
        )
        val csv = CsvExporter.toCsv(listOf(m), ZoneOffset.UTC)
        assertTrue(csv.contains(";gewicht_kg;medikation;medikament_eingenommen;notiz;"))
        assertTrue(csv.contains(";80,3;Ramipril 5 mg;ja;nach Sport;"))
    }
}
