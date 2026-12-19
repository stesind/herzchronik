package de.herzchronik.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class ChartAggregatorTest {

    private val zone = ZoneId.of("Europe/Berlin")

    private fun reading(
        date: LocalDate,
        hour: Int,
        sys: Int,
        dia: Int,
        pulse: Int? = 65,
        weight: Float? = 75.0f,
    ): Measurement = Measurement(
        systolic = sys,
        diastolic = dia,
        pulse = pulse,
        measuredAt = date.atTime(LocalTime.of(hour, 0)).atZone(zone).toInstant().toEpochMilli(),
        source = "1490BS",
        weightKg = weight,
    )

    @Test
    fun sevenDaysUsesIndividualPoints() {
        val base = LocalDate.of(2026, 12, 12)
        val data = (0..6).flatMap { d ->
            listOf(
                reading(base.plusDays(d.toLong()), 8, 120, 80),
                reading(base.plusDays(d.toLong()), 20, 124, 82),
            )
        }
        val agg = ChartAggregator.aggregate(data, rangeDays = 7L, zone = zone)
        assertEquals(ChartGranularity.INDIVIDUAL, agg.granularity)
        assertEquals(14, agg.points.size)
        assertEquals(14, agg.totalMeasurements)
    }

    @Test
    fun thirtyDaysAggregatesToDailyAverages() {
        val base = LocalDate.of(2026, 11, 20)
        val data = (0..25).flatMap { d ->
            listOf(
                reading(base.plusDays(d.toLong()), 8, 120, 78, pulse = 60, weight = 75.0f),
                reading(base.plusDays(d.toLong()), 20, 130, 84, pulse = 70, weight = 75.4f),
            )
        }
        val agg = ChartAggregator.aggregate(data, rangeDays = 30L, zone = zone)
        assertEquals(ChartGranularity.DAILY, agg.granularity)
        assertEquals(26, agg.points.size)
        assertEquals(52, agg.totalMeasurements)
        assertEquals(125, agg.points.first().systolic)
        assertEquals(81, agg.points.first().diastolic)
        assertEquals(65, agg.points.first().pulse)
        assertEquals(75.2f, agg.points.first().weightKg)
        assertEquals(2, agg.points.first().count)
    }

    @Test
    fun ninetyDaysAggregatesToWeeklyAverages() {
        val base = LocalDate.of(2026, 9, 21) // Montag
        val data = (0..83).map { d ->
            reading(base.plusDays(d.toLong()), 8, 122, 79)
        }
        val agg = ChartAggregator.aggregate(data, rangeDays = 90L, zone = zone)
        assertEquals(ChartGranularity.WEEKLY, agg.granularity)
        assertEquals(12, agg.points.size)
        assertEquals(7, agg.points.first().count)
    }

    @Test
    fun oneYearAggregatesToMonthlyAverages() {
        val base = LocalDate.of(2026, 1, 10)
        val data = (0..11).flatMap { m ->
            val d = base.plusMonths(m.toLong())
            listOf(
                reading(d, 8, 120 + m, 76),
                reading(d.plusDays(10), 20, 124 + m, 80),
            )
        }
        val agg = ChartAggregator.aggregate(data, rangeDays = 365L, zone = zone)
        assertEquals(ChartGranularity.MONTHLY, agg.granularity)
        assertEquals(12, agg.points.size)
        assertEquals(122, agg.points.first().systolic)
        assertEquals(78, agg.points.first().diastolic)
        assertEquals(2, agg.points.first().count)
    }

    @Test
    fun multiYearAllRangeAggregatesToQuarterlyAverages() {
        val data = (0..3).flatMap { y ->
            listOf(2, 5, 8, 11).map { m ->
                reading(LocalDate.of(2023 + y, m, 15), 8, 126, 80)
            }
        }
        val agg = ChartAggregator.aggregate(data, rangeDays = null, zone = zone)
        assertEquals(ChartGranularity.QUARTERLY, agg.granularity)
        assertEquals(16, agg.points.size)
    }
}
