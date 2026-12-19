package de.herzchronik.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import de.herzchronik.R
import de.herzchronik.data.AppLocale
import de.herzchronik.data.BloodPressureClassifier
import de.herzchronik.data.ChartAggregator
import de.herzchronik.data.ChartGranularity
import de.herzchronik.data.ChartPoint
import de.herzchronik.data.Measurement
import de.herzchronik.data.ReportStats
import de.herzchronik.data.UserProfile
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private enum class ChartRange(@StringRes val labelRes: Int, val days: Long?) {
    DAYS_7(R.string.chart_range_7d, 7),
    DAYS_30(R.string.chart_range_30d, 30),
    DAYS_90(R.string.chart_range_90d, 90),
    YEAR_1(R.string.chart_range_1y, 365),
    ALL(R.string.chart_range_all, null),
}

private val shortDateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.")
private val fullDateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
private val monthYearAxisFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("MM/yy")

private val ColorSystolic = Color(0xFFD32F2F)
private val ColorDiastolic = Color(0xFF1976D2)
private val ColorPulse = Color(0xFF7B1FA2)
private val ColorWeight = Color(0xFF00796B)
private val ColorGuideGood = Color(0xFF2E7D32)
private val ColorGuideHigh = Color(0xFFEF6C00)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChartScreen(
    measurements: List<Measurement>,
    userProfile: UserProfile,
    onBack: () -> Unit,
) {
    val locale = AppLocale.activeLocale(LocalContext.current)
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var range by remember { mutableStateOf(ChartRange.ALL) }
    var showPulse by remember { mutableStateOf(true) }
    var selectedKey by remember { mutableStateOf<String?>(null) }

    val filtered = remember(measurements, range) {
        val now = System.currentTimeMillis()
        val cutoff = range.days?.let { now - it * 86_400_000L }
        measurements
            .filter { cutoff == null || it.measuredAt >= cutoff }
            .sortedBy { it.measuredAt }
    }

    val aggregated = remember(filtered, range) {
        ChartAggregator.aggregate(filtered, range.days)
    }

    val selected = remember(aggregated, selectedKey) {
        aggregated.points.firstOrNull { it.key == selectedKey } ?: aggregated.points.lastOrNull()
    }

    val withWeight = remember(filtered) {
        filtered.filter { it.weightKg != null }
    }

    val weightPoints = remember(aggregated) {
        aggregated.points.filter { it.weightKg != null }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.chart_title), fontWeight = FontWeight.SemiBold) },
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(padding),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ChartRange.entries.forEach { r ->
                        FilterChip(
                            selected = range == r,
                            onClick = { range = r },
                            label = { Text(stringResource(r.labelRes)) },
                        )
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                stringResource(R.string.chart_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                stringResource(R.string.chart_empty_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        stringResource(R.string.chart_bp_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = when (aggregated.granularity) {
                                            ChartGranularity.INDIVIDUAL -> stringResource(
                                                R.string.chart_granularity_individual,
                                                aggregated.totalMeasurements,
                                            )
                                            ChartGranularity.DAILY -> stringResource(
                                                R.string.chart_granularity_daily,
                                                aggregated.points.size,
                                                aggregated.totalMeasurements,
                                            )
                                            ChartGranularity.WEEKLY -> stringResource(
                                                R.string.chart_granularity_weekly,
                                                aggregated.points.size,
                                                aggregated.totalMeasurements,
                                            )
                                            ChartGranularity.MONTHLY -> stringResource(
                                                R.string.chart_granularity_monthly,
                                                aggregated.points.size,
                                                aggregated.totalMeasurements,
                                            )
                                            ChartGranularity.QUARTERLY -> stringResource(
                                                R.string.chart_granularity_quarterly,
                                                aggregated.points.size,
                                                aggregated.totalMeasurements,
                                            )
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                FilterChip(
                                    selected = showPulse,
                                    onClick = { showPulse = !showPulse },
                                    label = { Text(stringResource(R.string.chart_pulse_chip)) },
                                )
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                LegendItem(ColorSystolic, stringResource(R.string.chart_legend_sys))
                                LegendItem(ColorDiastolic, stringResource(R.string.chart_legend_dia))
                                if (showPulse) LegendItem(ColorPulse, stringResource(R.string.chart_legend_pulse))
                            }

                            BpLineChart(
                                items = aggregated.points,
                                granularity = aggregated.granularity,
                                showPulse = showPulse,
                                selectedKey = selected?.key,
                                onSelect = { selectedKey = it.key },
                            )

                            selected?.let { p ->
                                val assessment = BloodPressureClassifier.assess(p.systolic, p.diastolic, userProfile)
                                val catColor = Color(assessment.category.colorHex)
                                val isAggregated = aggregated.granularity != ChartGranularity.INDIVIDUAL
                                val headerLabel = formatPointLabel(p, aggregated.granularity, locale)
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    color = catColor.copy(alpha = 0.10f),
                                ) {
                                    Column(
                                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                headerLabel,
                                                modifier = Modifier.weight(1f),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Text(
                                                stringResource(assessment.category.labelRes),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = catColor,
                                            )
                                        }
                                        val prefix = if (isAggregated) "Ø " else ""
                                        Text(
                                            "$prefix${p.systolic}/${p.diastolic} mmHg" +
                                                (p.pulse?.let { stringResource(R.string.main_pulse_bpm_inline, it) } ?: "") +
                                                (p.weightKg?.let { " · ${String.format(locale, "%.1f kg", it)}" } ?: "") +
                                                if (!isAggregated && p.medicationTaken) {
                                                    stringResource(R.string.main_med_taken_short)
                                                } else {
                                                    ""
                                                },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }

                            val stats = remember(filtered, userProfile) {
                                ReportStats.compute(filtered, userProfile)
                            }
                            if (stats != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    StatTile(
                                        label = stringResource(R.string.chart_stat_avg_bp),
                                        value = "${stats.avgSys}/${stats.avgDia}",
                                        modifier = Modifier.weight(1f),
                                    )
                                    StatTile(
                                        label = stringResource(R.string.chart_stat_minmax_sys),
                                        value = "${stats.minSys}/${stats.maxSys}",
                                        modifier = Modifier.weight(1f),
                                    )
                                    StatTile(
                                        label = if (stats.avgPulse != null) stringResource(R.string.chart_stat_avg_pulse)
                                        else stringResource(R.string.chart_stat_count),
                                        value = stats.avgPulse?.toString() ?: "${stats.count}",
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    StatTile(
                                        label = stringResource(R.string.chart_stat_avg_morning),
                                        value = stats.morning?.let { "${it.avgSys}/${it.avgDia}" } ?: "–",
                                        modifier = Modifier.weight(1f),
                                    )
                                    StatTile(
                                        label = stringResource(R.string.chart_stat_avg_evening),
                                        value = stats.evening?.let { "${it.avgSys}/${it.avgDia}" } ?: "–",
                                        modifier = Modifier.weight(1f),
                                    )
                                    StatTile(
                                        label = stringResource(R.string.chart_stat_avg_7d),
                                        value = stats.last7Days?.let { "${it.avgSys}/${it.avgDia}" } ?: "–",
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }

                if (withWeight.isNotEmpty()) {
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    stringResource(R.string.chart_weight_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                WeightLineChart(
                                    items = weightPoints,
                                    granularity = aggregated.granularity,
                                    locale = locale,
                                    selectedKey = selected?.key,
                                    onSelect = { selectedKey = it.key },
                                )
                                val weights = withWeight.mapNotNull { it.weightKg }
                                val avgW = weights.average()
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    StatTile(
                                        label = stringResource(R.string.chart_stat_avg_weight),
                                        value = String.format(locale, "%.1f kg", avgW),
                                        modifier = Modifier.weight(1f),
                                    )
                                    StatTile(
                                        label = stringResource(R.string.chart_stat_min),
                                        value = String.format(locale, "%.1f kg", weights.min()),
                                        modifier = Modifier.weight(1f),
                                    )
                                    StatTile(
                                        label = stringResource(R.string.chart_stat_max),
                                        value = String.format(locale, "%.1f kg", weights.max()),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun formatPointLabel(
    point: ChartPoint,
    granularity: ChartGranularity,
    locale: Locale,
): String {
    val base = when (granularity) {
        ChartGranularity.INDIVIDUAL -> return formatMillis(point.timestampMillis)
        ChartGranularity.DAILY -> point.bucketStartDate.format(fullDateFmt)
        ChartGranularity.WEEKLY -> {
            val wn = point.bucketStartDate.get(WeekFields.ISO.weekOfWeekBasedYear())
            stringResource(
                R.string.chart_bucket_week,
                wn,
                point.bucketStartDate.format(shortDateFmt),
                point.bucketEndDate.format(fullDateFmt),
            )
        }
        ChartGranularity.MONTHLY -> {
            val fmt = DateTimeFormatter.ofPattern("MMMM yyyy", locale)
            point.bucketStartDate.format(fmt).replaceFirstChar { it.titlecase(locale) }
        }
        ChartGranularity.QUARTERLY -> {
            val q = (point.bucketStartDate.monthValue - 1) / 3 + 1
            stringResource(R.string.chart_bucket_quarter, q, point.bucketStartDate.year)
        }
    }
    return if (point.count > 1) {
        "$base · ${stringResource(R.string.chart_bucket_count, point.count)}"
    } else {
        base
    }
}

private fun formatAxisLabel(
    point: ChartPoint,
    granularity: ChartGranularity,
    zone: ZoneId,
): String = when (granularity) {
    ChartGranularity.MONTHLY, ChartGranularity.QUARTERLY -> point.bucketStartDate.format(monthYearAxisFmt)
    else -> Instant.ofEpochMilli(point.timestampMillis).atZone(zone).format(shortDateFmt)
}

@Composable
private fun BpLineChart(
    items: List<ChartPoint>,
    granularity: ChartGranularity,
    showPulse: Boolean,
    selectedKey: String?,
    onSelect: (ChartPoint) -> Unit,
) {
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    val selectionLineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
    val zone = ZoneId.systemDefault()

    val allValues = buildList {
        items.forEach { m ->
            add(m.systolic)
            add(m.diastolic)
            if (showPulse) m.pulse?.let { add(it) }
        }
        add(80)
        add(140)
    }
    val minVal = ((allValues.min() - 10).coerceAtLeast(40) / 10) * 10
    val maxVal = (((allValues.max() + 10) + 9) / 10) * 10
    val span = (maxVal - minVal).coerceAtLeast(20).toFloat()

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .pointerInput(items) {
                detectTapGestures { offset ->
                    if (items.isEmpty()) return@detectTapGestures
                    val leftPad = 40.dp.toPx()
                    val rightPad = 12.dp.toPx()
                    val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                    val nearest = items.indices.minByOrNull { idx ->
                        val x = xForIndex(idx, items.size, leftPad, plotW)
                        abs(x - offset.x)
                    }
                    if (nearest != null) onSelect(items[nearest])
                }
            },
    ) {
        val leftPad = 40.dp.toPx()
        val rightPad = 12.dp.toPx()
        val topPad = 12.dp.toPx()
        val bottomPad = 24.dp.toPx()
        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
        val plotBottom = topPad + plotH

        fun yFor(v: Float): Float = topPad + plotH * (1f - (v - minVal) / span)

        val steps = 4
        for (i in 0..steps) {
            val value = minVal + (span * i / steps).roundToInt()
            val y = yFor(value.toFloat())
            drawLine(gridColor, Offset(leftPad, y), Offset(leftPad + plotW, y), strokeWidth = 1.dp.toPx())
            val measured = textMeasurer.measure(value.toString(), labelStyle)
            drawText(
                measured,
                topLeft = Offset(
                    (leftPad - measured.size.width - 6.dp.toPx()).coerceAtLeast(0f),
                    y - measured.size.height / 2f,
                ),
            )
        }

        val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
        for ((refVal, refColor) in listOf(120 to ColorGuideGood, 140 to ColorGuideHigh, 90 to ColorGuideHigh)) {
            if (refVal in minVal..maxVal) {
                val y = yFor(refVal.toFloat())
                drawLine(
                    color = refColor.copy(alpha = 0.45f),
                    start = Offset(leftPad, y),
                    end = Offset(leftPad + plotW, y),
                    strokeWidth = 1.2.dp.toPx(),
                    pathEffect = dash,
                )
            }
        }

        val selIdx = items.indexOfFirst { it.key == selectedKey }
        if (selIdx >= 0) {
            val sx = xForIndex(selIdx, items.size, leftPad, plotW)
            drawLine(
                color = selectionLineColor,
                start = Offset(sx, topPad),
                end = Offset(sx, plotBottom),
                strokeWidth = 1.5.dp.toPx(),
            )
        }

        fun drawSeries(values: List<Int?>, color: Color, dashed: Boolean = false, fillArea: Boolean = false) {
            val path = Path()
            val pts = mutableListOf<Pair<Int, Offset>>()
            values.forEachIndexed { idx, v ->
                if (v != null) {
                    val pt = Offset(xForIndex(idx, items.size, leftPad, plotW), yFor(v.toFloat()))
                    pts += idx to pt
                    if (pts.size == 1) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                }
            }
            if (fillArea && pts.size >= 2) {
                val area = Path().apply {
                    addPath(path)
                    lineTo(pts.last().second.x, plotBottom)
                    lineTo(pts.first().second.x, plotBottom)
                    close()
                }
                drawPath(
                    path = area,
                    brush = Brush.verticalGradient(
                        colors = listOf(color.copy(alpha = 0.16f), Color.Transparent),
                        startY = topPad,
                        endY = plotBottom,
                    ),
                )
            }
            if (pts.size >= 2) {
                drawPath(
                    path = path,
                    color = color,
                    style = Stroke(
                        width = if (dashed) 2.dp.toPx() else 2.6.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                        pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(12f, 8f)) else null,
                    ),
                )
            }
            pts.forEach { (idx, pt) ->
                val isSelected = items[idx].key == selectedKey
                if (isSelected) {
                    drawCircle(color = color.copy(alpha = 0.25f), radius = 9.dp.toPx(), center = pt)
                }
                drawCircle(
                    color = color,
                    radius = if (isSelected) 5.dp.toPx() else if (items.size > 24) 2.5.dp.toPx() else 3.5.dp.toPx(),
                    center = pt,
                )
            }
        }

        drawSeries(items.map { it.systolic }, ColorSystolic, fillArea = true)
        drawSeries(items.map { it.diastolic }, ColorDiastolic, fillArea = true)
        if (showPulse) drawSeries(items.map { it.pulse }, ColorPulse, dashed = true)

        val labelIndices = when {
            items.size == 1 -> listOf(0)
            items.size == 2 -> listOf(0, 1)
            else -> listOf(0, items.size / 2, items.lastIndex)
        }
        labelIndices.distinct().forEach { idx ->
            val label = formatAxisLabel(items[idx], granularity, zone)
            val measured = textMeasurer.measure(label, labelStyle)
            val x = xForIndex(idx, items.size, leftPad, plotW)
            val drawX = (x - measured.size.width / 2f)
                .coerceIn(leftPad, (size.width - measured.size.width).coerceAtLeast(leftPad))
            drawText(measured, topLeft = Offset(drawX, plotBottom + 6.dp.toPx()))
        }
    }
}

@Composable
private fun WeightLineChart(
    items: List<ChartPoint>,
    granularity: ChartGranularity,
    locale: Locale,
    selectedKey: String?,
    onSelect: (ChartPoint) -> Unit,
) {
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    val selectionLineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
    val zone = ZoneId.systemDefault()

    val weights = items.mapNotNull { it.weightKg }
    val minW = floor((weights.min() - 0.5f).toDouble()).toFloat().coerceAtLeast(0f)
    val maxW = ceil((weights.max() + 0.5f).toDouble()).toFloat()
    val span = (maxW - minW).coerceAtLeast(1f)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(160.dp)
            .pointerInput(items) {
                detectTapGestures { offset ->
                    if (items.isEmpty()) return@detectTapGestures
                    val leftPad = 44.dp.toPx()
                    val rightPad = 12.dp.toPx()
                    val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                    val nearest = items.indices.minByOrNull { idx ->
                        val x = xForIndex(idx, items.size, leftPad, plotW)
                        abs(x - offset.x)
                    }
                    if (nearest != null) onSelect(items[nearest])
                }
            },
    ) {
        val leftPad = 44.dp.toPx()
        val rightPad = 12.dp.toPx()
        val topPad = 12.dp.toPx()
        val bottomPad = 24.dp.toPx()
        val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
        val plotBottom = topPad + plotH

        fun yFor(v: Float): Float = topPad + plotH * (1f - (v - minW) / span)

        val steps = 3
        for (i in 0..steps) {
            val value = minW + span * i / steps
            val y = yFor(value)
            drawLine(gridColor, Offset(leftPad, y), Offset(leftPad + plotW, y), strokeWidth = 1.dp.toPx())
            val text = String.format(locale, "%.1f", value)
            val measured = textMeasurer.measure(text, labelStyle)
            drawText(
                measured,
                topLeft = Offset(
                    (leftPad - measured.size.width - 6.dp.toPx()).coerceAtLeast(0f),
                    y - measured.size.height / 2f,
                ),
            )
        }

        val selIdx = items.indexOfFirst { it.key == selectedKey }
        if (selIdx >= 0) {
            val sx = xForIndex(selIdx, items.size, leftPad, plotW)
            drawLine(
                color = selectionLineColor,
                start = Offset(sx, topPad),
                end = Offset(sx, plotBottom),
                strokeWidth = 1.5.dp.toPx(),
            )
        }

        val path = Path()
        val pts = mutableListOf<Pair<Int, Offset>>()
        items.forEachIndexed { idx, m ->
            val w = m.weightKg ?: return@forEachIndexed
            val pt = Offset(xForIndex(idx, items.size, leftPad, plotW), yFor(w))
            pts += idx to pt
            if (pts.size == 1) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
        }
        if (pts.size >= 2) {
            val area = Path().apply {
                addPath(path)
                lineTo(pts.last().second.x, plotBottom)
                lineTo(pts.first().second.x, plotBottom)
                close()
            }
            drawPath(
                path = area,
                brush = Brush.verticalGradient(
                    colors = listOf(ColorWeight.copy(alpha = 0.22f), Color.Transparent),
                    startY = topPad,
                    endY = plotBottom,
                ),
            )
            drawPath(
                path = path,
                color = ColorWeight,
                style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        pts.forEach { (idx, pt) ->
            val isSelected = items[idx].key == selectedKey
            if (isSelected) {
                drawCircle(color = ColorWeight.copy(alpha = 0.25f), radius = 9.dp.toPx(), center = pt)
            }
            drawCircle(
                color = ColorWeight,
                radius = if (isSelected) 5.dp.toPx() else if (items.size > 24) 2.5.dp.toPx() else 3.5.dp.toPx(),
                center = pt,
            )
        }

        val labelIndices = when {
            items.size == 1 -> listOf(0)
            items.size == 2 -> listOf(0, 1)
            else -> listOf(0, items.size / 2, items.lastIndex)
        }
        labelIndices.distinct().forEach { idx ->
            val label = formatAxisLabel(items[idx], granularity, zone)
            val measured = textMeasurer.measure(label, labelStyle)
            val x = xForIndex(idx, items.size, leftPad, plotW)
            val drawX = (x - measured.size.width / 2f)
                .coerceIn(leftPad, (size.width - measured.size.width).coerceAtLeast(leftPad))
            drawText(measured, topLeft = Offset(drawX, plotBottom + 6.dp.toPx()))
        }
    }
}

private fun xForIndex(index: Int, count: Int, leftPad: Float, plotWidth: Float): Float =
    if (count <= 1) leftPad + plotWidth / 2f
    else leftPad + plotWidth * index / (count - 1).toFloat()
