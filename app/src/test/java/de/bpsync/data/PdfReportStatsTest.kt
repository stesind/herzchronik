package de.bpsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class PdfReportStatsTest {

    private val today = LocalDate.of(2026, 12, 18)
    private val profile = UserProfile(
        birthDate = LocalDate.of(1980, 5, 10),
        gender = Gender.MALE,
        weightKg = 80.0f,
        medication = "Ramipril 5 mg",
    )

    @Test
    fun emptyListReturnsNull() {
        assertNull(ReportStats.compute(emptyList(), profile, today))
    }

    @Test
    fun computesAveragesBoundsAndCounts() {
        val list = listOf(
            Measurement(
                id = 1,
                systolic = 118,
                diastolic = 76,
                pulse = 64,
                measuredAt = 1_000L,
                source = "aktuell",
                weightKg = 80.0f,
                medication = "Ramipril 5 mg",
                medicationTaken = true,
            ),
            Measurement(
                id = 2,
                systolic = 142,
                diastolic = 92,
                pulse = 76,
                measuredAt = 2_000L,
                source = "aktuell",
                irregularPulse = true,
                weightKg = 80.4f,
                medication = "Ramipril 5 mg",
                medicationTaken = false,
            ),
        )
        val stats = ReportStats.compute(list, profile, today)!!
        assertEquals(2, stats.count)
        assertEquals(130, stats.avgSys)
        assertEquals(84, stats.avgDia)
        assertEquals(118, stats.minSys)
        assertEquals(142, stats.maxSys)
        assertEquals(76, stats.minDia)
        assertEquals(92, stats.maxDia)
        assertEquals(70, stats.avgPulse)
        assertEquals(64, stats.minPulse)
        assertEquals(76, stats.maxPulse)
        assertEquals(80.2f, stats.avgWeight!!, 0.0001f)
        assertEquals(1, stats.irregularPulseCount)
        assertEquals(2, stats.medicationRecordedCount)
        assertEquals(1, stats.medicationTakenCount)
        assertEquals(1, stats.categoryCounts[BpCategory.OPTIMAL])
        assertEquals(1, stats.categoryCounts[BpCategory.GRADE_1])
    }
}
