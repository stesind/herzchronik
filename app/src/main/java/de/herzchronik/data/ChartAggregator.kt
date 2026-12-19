package de.herzchronik.data

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import kotlin.math.roundToInt

enum class ChartGranularity {
    INDIVIDUAL,
    DAILY,
    WEEKLY,
    MONTHLY,
    QUARTERLY,
}

data class ChartPoint(
    val key: String,
    val timestampMillis: Long,
    val systolic: Int,
    val diastolic: Int,
    val pulse: Int?,
    val weightKg: Float?,
    val count: Int,
    val medicationTaken: Boolean,
    val bucketStartDate: LocalDate,
    val bucketEndDate: LocalDate,
)

data class AggregatedChart(
    val granularity: ChartGranularity,
    val points: List<ChartPoint>,
    val totalMeasurements: Int,
)

/**
 * Verdichtet Messwerte für das Verlaufsdiagramm abhängig vom gewählten Zeitraum (und der
 * tatsächlichen Zeitspanne der Daten) zu Tages-, Wochen-, Monats- oder Quartalsdurchschnitten,
 * sodass auch bei hunderten oder tausenden Messungen ein gut lesbares Diagramm entsteht.
 */
object ChartAggregator {

    private const val MAX_INDIVIDUAL_POINTS = 35

    fun chooseGranularity(
        sortedMeasurements: List<Measurement>,
        rangeDays: Long?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): ChartGranularity {
        if (sortedMeasurements.isEmpty()) return ChartGranularity.INDIVIDUAL
        val firstDate = Instant.ofEpochMilli(sortedMeasurements.first().measuredAt).atZone(zone).toLocalDate()
        val lastDate = Instant.ofEpochMilli(sortedMeasurements.last().measuredAt).atZone(zone).toLocalDate()
        val spanDays = ChronoUnit.DAYS.between(firstDate, lastDate).coerceAtLeast(0L)

        return when (rangeDays) {
            7L -> if (sortedMeasurements.size <= MAX_INDIVIDUAL_POINTS) {
                ChartGranularity.INDIVIDUAL
            } else {
                ChartGranularity.DAILY
            }
            30L -> if (spanDays <= 14L && sortedMeasurements.size <= MAX_INDIVIDUAL_POINTS) {
                ChartGranularity.INDIVIDUAL
            } else {
                ChartGranularity.DAILY
            }
            90L -> when {
                spanDays > 35L -> ChartGranularity.WEEKLY
                spanDays > 14L || sortedMeasurements.size > MAX_INDIVIDUAL_POINTS -> ChartGranularity.DAILY
                else -> ChartGranularity.INDIVIDUAL
            }
            365L -> when {
                spanDays > 120L -> ChartGranularity.MONTHLY
                spanDays > 35L -> ChartGranularity.WEEKLY
                spanDays > 14L || sortedMeasurements.size > MAX_INDIVIDUAL_POINTS -> ChartGranularity.DAILY
                else -> ChartGranularity.INDIVIDUAL
            }
            else -> when {
                spanDays <= 14L && sortedMeasurements.size <= MAX_INDIVIDUAL_POINTS -> ChartGranularity.INDIVIDUAL
                spanDays <= 45L -> ChartGranularity.DAILY
                spanDays <= 180L -> ChartGranularity.WEEKLY
                spanDays <= 1_095L -> ChartGranularity.MONTHLY
                else -> ChartGranularity.QUARTERLY
            }
        }
    }

    fun aggregate(
        measurements: List<Measurement>,
        rangeDays: Long?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): AggregatedChart {
        val sorted = measurements.sortedBy { it.measuredAt }
        if (sorted.isEmpty()) {
            return AggregatedChart(ChartGranularity.INDIVIDUAL, emptyList(), 0)
        }
        val granularity = chooseGranularity(sorted, rangeDays, zone)
        if (granularity == ChartGranularity.INDIVIDUAL) {
            val points = sorted.map { m ->
                val date = Instant.ofEpochMilli(m.measuredAt).atZone(zone).toLocalDate()
                ChartPoint(
                    key = "m:${m.id}:${m.measuredAt}",
                    timestampMillis = m.measuredAt,
                    systolic = m.systolic,
                    diastolic = m.diastolic,
                    pulse = m.pulse,
                    weightKg = m.weightKg,
                    count = 1,
                    medicationTaken = m.medicationTaken,
                    bucketStartDate = date,
                    bucketEndDate = date,
                )
            }
            return AggregatedChart(granularity, points, sorted.size)
        }

        val weekFields = WeekFields.ISO
        data class BucketKey(val id: String, val start: LocalDate, val end: LocalDate)

        val grouped = LinkedHashMap<BucketKey, MutableList<Measurement>>()
        for (m in sorted) {
            val date = Instant.ofEpochMilli(m.measuredAt).atZone(zone).toLocalDate()
            val bucket = when (granularity) {
                ChartGranularity.DAILY -> BucketKey("d:$date", date, date)
                ChartGranularity.WEEKLY -> {
                    val wy = date.get(weekFields.weekBasedYear())
                    val wn = date.get(weekFields.weekOfWeekBasedYear())
                    val start = date.with(weekFields.dayOfWeek(), 1)
                    val end = start.plusDays(6)
                    BucketKey("w:$wy-$wn", start, end)
                }
                ChartGranularity.MONTHLY -> {
                    val ym = YearMonth.from(date)
                    BucketKey("mo:$ym", ym.atDay(1), ym.atEndOfMonth())
                }
                ChartGranularity.QUARTERLY -> {
                    val q = (date.monthValue - 1) / 3 + 1
                    val firstMonth = (q - 1) * 3 + 1
                    val start = LocalDate.of(date.year, firstMonth, 1)
                    val end = YearMonth.of(date.year, firstMonth + 2).atEndOfMonth()
                    BucketKey("q:${date.year}-Q$q", start, end)
                }
                ChartGranularity.INDIVIDUAL -> error("Handled above")
            }
            grouped.getOrPut(bucket) { mutableListOf() }.add(m)
        }

        val points = grouped.map { (bucket, list) ->
            val avgSys = list.map { it.systolic }.average().roundToInt()
            val avgDia = list.map { it.diastolic }.average().roundToInt()
            val pulses = list.mapNotNull { it.pulse }
            val avgPulse = if (pulses.isNotEmpty()) pulses.average().roundToInt() else null
            val weights = list.mapNotNull { it.weightKg }
            val avgWeight = if (weights.isNotEmpty()) {
                roundWeightTenths(weights.average().toFloat())
            } else {
                null
            }
            val repMillis = bucket.start.atStartOfDay(zone).toInstant().toEpochMilli()
            ChartPoint(
                key = bucket.id,
                timestampMillis = repMillis,
                systolic = avgSys,
                diastolic = avgDia,
                pulse = avgPulse,
                weightKg = avgWeight,
                count = list.size,
                medicationTaken = false,
                bucketStartDate = bucket.start,
                bucketEndDate = bucket.end,
            )
        }
        return AggregatedChart(granularity, points, sorted.size)
    }
}
