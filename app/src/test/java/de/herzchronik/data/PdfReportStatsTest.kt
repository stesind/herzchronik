package de.herzchronik.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime

class PdfReportStatsTest {

    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 18)
    private val nowMillis = ZonedDateTime.of(2026, 12, 18, 21, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val profile = UserProfile(
        name = "Max Mustermann",
        birthDate = LocalDate.of(1980, 5, 10),
        gender = Gender.MALE,
        weightKg = 80.0f,
        medication = "Ramipril 5 mg",
    )

    @Test
    fun emptyListReturnsNull() {
        assertNull(ReportStats.compute(emptyList(), profile, zone, today, nowMillis))
    }

    @Test
    fun computesAveragesBoundsMorningEveningAnd7DayStats() {
        val morningRecent = ZonedDateTime.of(2026, 12, 18, 8, 0, 0, 0, zone).toInstant().toEpochMilli()
        val eveningOld = ZonedDateTime.of(2026, 12, 1, 20, 0, 0, 0, zone).toInstant().toEpochMilli()
        val list = listOf(
            Measurement(
                id = 1,
                systolic = 118,
                diastolic = 76,
                pulse = 64,
                measuredAt = morningRecent,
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
                measuredAt = eveningOld,
                source = "aktuell",
                irregularPulse = true,
                weightKg = 80.4f,
                medication = "Ramipril 5 mg",
                medicationTaken = false,
            ),
        )
        val stats = ReportStats.compute(list, profile, zone, today, nowMillis)!!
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

        assertEquals(118, stats.morning!!.avgSys)
        assertEquals(1, stats.morning.count)
        assertEquals(142, stats.evening!!.avgSys)
        assertEquals(1, stats.evening.count)
        assertEquals(118, stats.last7Days!!.avgSys)
        assertEquals(1, stats.last7Days.count)
    }
}
