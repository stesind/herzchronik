package de.bpsync.ui

import androidx.annotation.StringRes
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import de.bpsync.R
import de.bpsync.data.AppLocale
import de.bpsync.data.BloodPressureClassifier
import de.bpsync.data.Measurement
import de.bpsync.data.ReportStats
import de.bpsync.data.UserProfile
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private enum class ChartRange(@StringRes val labelRes: Int, val days: Long?) {
    DAYS_7(R.string.chart_range_7d, 7),
    DAYS_30(R.string.chart_range_30d, 30),
    DAYS_90(R.string.chart_range_90d, 90),
    ALL(R.string.chart_range_all, null),
}

private val shortDateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.")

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
    var range by remember { mutableStateOf(ChartRange.ALL) }
    var showPulse by remember { mutableStateOf(true) }
    var selectedId by remember { mutableStateOf<Long?>(null) }

    val filtered = remember(measurements, range) {
        val now = System.currentTimeMillis()
        val cutoff = range.days?.let { now - it * 86_400_000L }
        measurements
            .filter { cutoff == null || it.measuredAt >= cutoff }
            .sortedBy { it.measuredAt }
    }

    val selected = remember(filtered, selectedId) {
        filtered.firstOrNull { it.id == selectedId } ?: filtered.lastOrNull()
    }

    val withWeight = remember(filtered) {
        filtered.filter { it.weightKg != null }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.chart_title)) },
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
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.chart_empty_title), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.chart_empty_body), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            } else {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(R.string.chart_bp_title),
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleMedium,
                                )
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
                                items = filtered,
                                showPulse = showPulse,
                                selectedId = selected?.id,
                                onSelect = { selectedId = it.id },
                            )

                            selected?.let { m ->
                                val assessment = BloodPressureClassifier.assess(m.systolic, m.diastolic, userProfile)
                                HorizontalDivider()
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        "${formatMillis(m.measuredAt)} · ${stringResource(assessment.category.labelRes)}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = Color(assessment.category.colorHex),
                                    )
                                    Text(
                                        "${m.systolic}/${m.diastolic} mmHg" +
                                            (m.pulse?.let { stringResource(R.string.main_pulse_bpm_inline, it) } ?: "") +
                                            (m.weightKg?.let { " · ${String.format(locale, "%.1f kg", it)}" } ?: "") +
                                            if (m.medicationTaken) stringResource(R.string.main_med_taken_short) else "",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }

                            HorizontalDivider()
                            val stats = remember(filtered, userProfile) {
                                ReportStats.compute(filtered, userProfile)
                            }
                            if (stats != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    StatBlock(stringResource(R.string.chart_stat_count), "${stats.count}")
                                    StatBlock(stringResource(R.string.chart_stat_avg_bp), "${stats.avgSys}/${stats.avgDia}")
                                    StatBlock(stringResource(R.string.chart_stat_minmax_sys), "${stats.minSys} / ${stats.maxSys}")
                                    stats.avgPulse?.let { StatBlock(stringResource(R.string.chart_stat_avg_pulse), "$it") }
                                }
                                HorizontalDivider()
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    StatBlock(
                                        stringResource(R.string.chart_stat_avg_morning),
                                        stats.morning?.let { "${it.avgSys}/${it.avgDia} (${it.count}×)" } ?: "–",
                                    )
                                    StatBlock(
                                        stringResource(R.string.chart_stat_avg_evening),
                                        stats.evening?.let { "${it.avgSys}/${it.avgDia} (${it.count}×)" } ?: "–",
                                    )
                                    StatBlock(
                                        stringResource(R.string.chart_stat_avg_7d),
                                        stats.last7Days?.let { "${it.avgSys}/${it.avgDia}" } ?: "–",
                                    )
                                }
                            }
                        }
                    }
                }

                if (withWeight.isNotEmpty()) {
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(stringResource(R.string.chart_weight_title), style = MaterialTheme.typography.titleMedium)
                                WeightLineChart(
                                    items = withWeight,
                                    locale = locale,
                                    selectedId = selected?.id,
                                    onSelect = { selectedId = it.id },
                                )
                                HorizontalDivider()
                                val weights = withWeight.mapNotNull { it.weightKg }
                                val avgW = weights.average()
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    StatBlock(stringResource(R.string.chart_stat_avg_weight), String.format(locale, "%.1f kg", avgW))
                                    StatBlock(stringResource(R.string.chart_stat_min), String.format(locale, "%.1f kg", weights.min()))
                                    StatBlock(stringResource(R.string.chart_stat_max), String.format(locale, "%.1f kg", weights.max()))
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
private fun StatBlock(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun BpLineChart(
    items: List<Measurement>,
    showPulse: Boolean,
    selectedId: Long?,
    onSelect: (Measurement) -> Unit,
) {
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val gridColor = MaterialTheme.colorScheme.outlineVariant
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

        val selIdx = items.indexOfFirst { it.id == selectedId }
        if (selIdx >= 0) {
            val sx = xForIndex(selIdx, items.size, leftPad, plotW)
            drawLine(
                color = selectionLineColor,
                start = Offset(sx, topPad),
                end = Offset(sx, topPad + plotH),
                strokeWidth = 1.5.dp.toPx(),
            )
        }

        fun drawSeries(values: List<Int?>, color: Color, dashed: Boolean = false) {
            val path = Path()
            var started = false
            val pts = mutableListOf<Pair<Int, Offset>>()
            values.forEachIndexed { idx, v ->
                if (v != null) {
                    val pt = Offset(xForIndex(idx, items.size, leftPad, plotW), yFor(v.toFloat()))
                    pts += idx to pt
                    if (!started) {
                        path.moveTo(pt.x, pt.y)
                        started = true
                    } else {
                        path.lineTo(pt.x, pt.y)
                    }
                }
            }
            if (pts.size >= 2) {
                drawPath(
                    path = path,
                    color = color,
                    style = Stroke(
                        width = if (dashed) 2.dp.toPx() else 2.5.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                        pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(12f, 8f)) else null,
                    ),
                )
            }
            pts.forEach { (idx, pt) ->
                val isSelected = items[idx].id == selectedId
                drawCircle(
                    color = color,
                    radius = if (isSelected) 5.5.dp.toPx() else 3.5.dp.toPx(),
                    center = pt,
                )
            }
        }

        drawSeries(items.map { it.systolic }, ColorSystolic)
        drawSeries(items.map { it.diastolic }, ColorDiastolic)
        if (showPulse) drawSeries(items.map { it.pulse }, ColorPulse, dashed = true)

        val labelIndices = when {
            items.size == 1 -> listOf(0)
            items.size == 2 -> listOf(0, 1)
            else -> listOf(0, items.size / 2, items.lastIndex)
        }
        labelIndices.distinct().forEach { idx ->
            val label = Instant.ofEpochMilli(items[idx].measuredAt).atZone(zone).format(shortDateFmt)
            val measured = textMeasurer.measure(label, labelStyle)
            val x = xForIndex(idx, items.size, leftPad, plotW)
            val drawX = (x - measured.size.width / 2f)
                .coerceIn(leftPad, (size.width - measured.size.width).coerceAtLeast(leftPad))
            drawText(measured, topLeft = Offset(drawX, topPad + plotH + 6.dp.toPx()))
        }
    }
}

@Composable
private fun WeightLineChart(
    items: List<Measurement>,
    locale: Locale,
    selectedId: Long?,
    onSelect: (Measurement) -> Unit,
) {
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val gridColor = MaterialTheme.colorScheme.outlineVariant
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

        val selIdx = items.indexOfFirst { it.id == selectedId }
        if (selIdx >= 0) {
            val sx = xForIndex(selIdx, items.size, leftPad, plotW)
            drawLine(
                color = selectionLineColor,
                start = Offset(sx, topPad),
                end = Offset(sx, topPad + plotH),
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
            drawPath(
                path = path,
                color = ColorWeight,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        pts.forEach { (idx, pt) ->
            val isSelected = items[idx].id == selectedId
            drawCircle(
                color = ColorWeight,
                radius = if (isSelected) 5.5.dp.toPx() else 3.5.dp.toPx(),
                center = pt,
            )
        }

        val labelIndices = when {
            items.size == 1 -> listOf(0)
            items.size == 2 -> listOf(0, 1)
            else -> listOf(0, items.size / 2, items.lastIndex)
        }
        labelIndices.distinct().forEach { idx ->
            val label = Instant.ofEpochMilli(items[idx].measuredAt).atZone(zone).format(shortDateFmt)
            val measured = textMeasurer.measure(label, labelStyle)
            val x = xForIndex(idx, items.size, leftPad, plotW)
            val drawX = (x - measured.size.width / 2f)
                .coerceIn(leftPad, (size.width - measured.size.width).coerceAtLeast(leftPad))
            drawText(measured, topLeft = Offset(drawX, topPad + plotH + 6.dp.toPx()))
        }
    }
}

private fun xForIndex(index: Int, count: Int, leftPad: Float, plotWidth: Float): Float =
    if (count <= 1) leftPad + plotWidth / 2f
    else leftPad + plotWidth * index / (count - 1).toFloat()
