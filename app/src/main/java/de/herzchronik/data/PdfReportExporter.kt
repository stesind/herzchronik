package de.herzchronik.data

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import de.herzchronik.R
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

data class BpAverage(
    val count: Int,
    val avgSys: Int,
    val avgDia: Int,
    val avgPulse: Int?,
) {
    companion object {
        fun of(items: List<Measurement>): BpAverage? {
            if (items.isEmpty()) return null
            val pulses = items.mapNotNull { it.pulse }
            return BpAverage(
                count = items.size,
                avgSys = items.map { it.systolic }.average().roundToInt(),
                avgDia = items.map { it.diastolic }.average().roundToInt(),
                avgPulse = if (pulses.isNotEmpty()) pulses.average().roundToInt() else null,
            )
        }
    }
}

data class ReportStats(
    val count: Int,
    val avgSys: Int,
    val avgDia: Int,
    val minSys: Int,
    val maxSys: Int,
    val minDia: Int,
    val maxDia: Int,
    val avgPulse: Int?,
    val minPulse: Int?,
    val maxPulse: Int?,
    val avgWeight: Float?,
    val morning: BpAverage?,
    val evening: BpAverage?,
    val last7Days: BpAverage?,
    val irregularPulseCount: Int,
    val medicationRecordedCount: Int,
    val medicationTakenCount: Int,
    val categoryCounts: Map<BpCategory, Int>,
) {
    companion object {
        fun compute(
            list: List<Measurement>,
            profile: UserProfile,
            zone: ZoneId = ZoneId.systemDefault(),
            today: LocalDate = LocalDate.now(zone),
            nowMillis: Long = System.currentTimeMillis(),
        ): ReportStats? {
            if (list.isEmpty()) return null
            val pulses = list.mapNotNull { it.pulse }
            val weights = list.mapNotNull { it.weightKg }
            val counts = linkedMapOf<BpCategory, Int>()
            val morningItems = mutableListOf<Measurement>()
            val eveningItems = mutableListOf<Measurement>()
            val cutoff7d = nowMillis - 7 * 86_400_000L
            val last7Items = mutableListOf<Measurement>()
            for (m in list) {
                val cat = BloodPressureClassifier.assess(m.systolic, m.diastolic, profile, today).category
                counts[cat] = (counts[cat] ?: 0) + 1
                val hour = Instant.ofEpochMilli(m.measuredAt).atZone(zone).hour
                if (hour < 12) morningItems += m else eveningItems += m
                if (m.measuredAt >= cutoff7d) last7Items += m
            }
            return ReportStats(
                count = list.size,
                avgSys = list.map { it.systolic }.average().roundToInt(),
                avgDia = list.map { it.diastolic }.average().roundToInt(),
                minSys = list.minOf { it.systolic },
                maxSys = list.maxOf { it.systolic },
                minDia = list.minOf { it.diastolic },
                maxDia = list.maxOf { it.diastolic },
                avgPulse = if (pulses.isNotEmpty()) pulses.average().roundToInt() else null,
                minPulse = pulses.minOrNull(),
                maxPulse = pulses.maxOrNull(),
                avgWeight = if (weights.isNotEmpty()) roundWeightTenths(weights.average().toFloat()) else null,
                morning = BpAverage.of(morningItems),
                evening = BpAverage.of(eveningItems),
                last7Days = BpAverage.of(last7Items),
                irregularPulseCount = list.count { it.irregularPulse },
                medicationRecordedCount = list.count { it.medication != null },
                medicationTakenCount = list.count { it.medicationTaken },
                categoryCounts = counts,
            )
        }
    }
}

/**
 * Erzeugt einen druckfertigen A4-Arztbericht als PDF (Patientendaten, Kennwerte,
 * Verlaufsdiagramm und mehrseitige Messwert-Tabelle) in der aktiven App-Sprache.
 */
object PdfReportExporter {

    private const val PAGE_W = 595 // A4 in PostScript-Punkten (72 dpi)
    private const val PAGE_H = 842
    private const val MARGIN = 40f
    private const val CONTENT_W = PAGE_W - 2 * MARGIN
    private const val FOOTER_Y = PAGE_H - 26f
    private const val MAX_Y = PAGE_H - 48f

    private const val COL_DATE = MARGIN + 4f
    private const val COL_BP = MARGIN + 106f
    private const val COL_PULSE = MARGIN + 168f
    private const val COL_WEIGHT = MARGIN + 220f
    private const val COL_CAT = MARGIN + 278f
    private const val COL_MED = MARGIN + 362f
    private const val TABLE_HEADER_H = 20f

    private val dateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    private val dateTimeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
    private val shortDateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.")

    fun write(
        context: Context,
        measurements: List<Measurement>,
        profile: UserProfile,
        out: OutputStream,
        zone: ZoneId = ZoneId.systemDefault(),
    ) {
        val ctx = AppLocale.wrap(context)
        val locale = AppLocale.activeLocale(ctx)
        val sorted = measurements.sortedBy { it.measuredAt }
        val stats = ReportStats.compute(sorted, profile, zone) ?: return
        val avgAssessment = BloodPressureClassifier.assess(stats.avgSys, stats.avgDia, profile)

        val doc = PdfDocument()
        try {
            val rowH = 18f
            var pageNum = 1
            var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNum).create())
            var canvas = page.canvas
            var y = MARGIN

            y = drawHeader(ctx, canvas, sorted, zone, y)
            y = drawProfileBox(ctx, locale, canvas, profile, y)
            y = drawStatsBox(ctx, locale, canvas, stats, avgAssessment, y)
            y = drawChart(ctx, canvas, sorted, zone, y)

            y += 6f
            val rowsPerFollowPage = ((MAX_Y - (MARGIN + TABLE_HEADER_H)) / rowH).toInt().coerceAtLeast(1)
            val rowsOnFirstPage = if (y + TABLE_HEADER_H + rowH > MAX_Y) 0 else ((MAX_Y - (y + TABLE_HEADER_H)) / rowH).toInt()
            val remainingAfterFirst = (sorted.size - rowsOnFirstPage).coerceAtLeast(0)
            val totalPages = 1 + if (remainingAfterFirst == 0) 0 else (remainingAfterFirst + rowsPerFollowPage - 1) / rowsPerFollowPage

            if (rowsOnFirstPage == 0) {
                drawFooter(ctx, canvas, pageNum, totalPages)
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNum).create())
                canvas = page.canvas
                y = MARGIN
            }
            y = drawTableHeader(ctx, canvas, y)

            val cellPaint = paint(8.5f, color = Color.rgb(30, 30, 30))
            val catPaint = paint(8.5f, bold = true)
            val zebraPaint = Paint().apply { color = Color.rgb(246, 247, 249) }
            val linePaint = Paint().apply {
                color = Color.rgb(225, 228, 232)
                strokeWidth = 0.6f
            }

            sorted.forEachIndexed { idx, m ->
                if (y + rowH > MAX_Y) {
                    drawFooter(ctx, canvas, pageNum, totalPages)
                    doc.finishPage(page)
                    pageNum++
                    page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNum).create())
                    canvas = page.canvas
                    y = MARGIN
                    y = drawTableHeader(ctx, canvas, y)
                }

                if (idx % 2 == 1) {
                    canvas.drawRect(MARGIN, y, MARGIN + CONTENT_W, y + rowH, zebraPaint)
                }

                val baseline = y + 12.5f
                val dt = Instant.ofEpochMilli(m.measuredAt).atZone(zone).format(dateTimeFmt)
                canvas.drawText(dt, COL_DATE, baseline, cellPaint)
                canvas.drawText("${m.systolic}/${m.diastolic}", COL_BP, baseline, cellPaint)
                val pulseStr = m.pulse?.let { "$it" + if (m.irregularPulse) "*" else "" } ?: "–"
                canvas.drawText(pulseStr, COL_PULSE, baseline, cellPaint)
                val weightStr = m.weightKg?.let { String.format(locale, "%.1f kg", it) } ?: "–"
                canvas.drawText(weightStr, COL_WEIGHT, baseline, cellPaint)

                val assessment = BloodPressureClassifier.assess(m.systolic, m.diastolic, profile)
                catPaint.color = assessment.category.colorHex.toInt()
                canvas.drawText(ctx.getString(assessment.category.shortLabelRes), COL_CAT, baseline, catPaint)

                val medPart = when {
                    m.medication != null -> (if (m.medicationTaken) "✓ " else "✗ ") + m.medication
                    m.medicationTaken -> "✓"
                    else -> null
                }
                val notePart = m.note?.trim()?.takeIf { it.isNotEmpty() }
                val medAndNote = listOfNotNull(medPart, notePart).joinToString(" · ").ifEmpty { "–" }
                canvas.drawText(ellipsize(medAndNote, cellPaint, MARGIN + CONTENT_W - COL_MED - 4f), COL_MED, baseline, cellPaint)

                y += rowH
                canvas.drawLine(MARGIN, y, MARGIN + CONTENT_W, y, linePaint)
            }

            drawFooter(ctx, canvas, pageNum, totalPages)
            doc.finishPage(page)
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }

    private fun drawHeader(ctx: Context, canvas: Canvas, sorted: List<Measurement>, zone: ZoneId, startY: Float): Float {
        var y = startY
        val titlePaint = paint(18f, bold = true, color = Color.rgb(20, 30, 48))
        val subPaint = paint(9.5f, color = Color.rgb(90, 98, 110))
        canvas.drawText(ctx.getString(R.string.pdf_title), MARGIN, y + 14f, titlePaint)
        y += 22f

        val from = Instant.ofEpochMilli(sorted.first().measuredAt).atZone(zone).format(dateFmt)
        val to = Instant.ofEpochMilli(sorted.last().measuredAt).atZone(zone).format(dateFmt)
        val created = LocalDateTime.now().format(dateTimeFmt)
        canvas.drawText(
            ctx.getString(R.string.pdf_subtitle, from, to, sorted.size, created),
            MARGIN,
            y + 9f,
            subPaint,
        )
        y += 16f

        val rule = Paint().apply {
            color = Color.rgb(40, 75, 130)
            strokeWidth = 1.5f
        }
        canvas.drawLine(MARGIN, y, MARGIN + CONTENT_W, y, rule)
        return y + 10f
    }

    private fun drawProfileBox(ctx: Context, locale: Locale, canvas: Canvas, profile: UserProfile, startY: Float): Float {
        val age = profile.ageYears()
        val nameStr = profile.name.trim()
        val birthStr = profile.birthDate?.let { d ->
            d.format(dateFmt) + if (age != null) ctx.getString(R.string.pdf_patient_age_suffix, age) else ""
        } ?: "–"
        val genderStr = if (profile.gender == Gender.UNSPECIFIED) "–" else ctx.getString(profile.gender.labelRes)
        val weightStr = profile.weightKg?.let { String.format(locale, "%.1f kg", it) } ?: "–"
        val medStr = profile.medication.trim().ifEmpty { ctx.getString(R.string.pdf_patient_med_none) }
        val targetStr = BloodPressureClassifier.localizedTargetSummary(ctx, profile)

        val boxH = 54f
        drawBox(canvas, startY, boxH)
        val head = paint(9.5f, bold = true, color = Color.rgb(30, 45, 70))
        val body = paint(9f, color = Color.rgb(40, 40, 40))
        val muted = paint(8.2f, color = Color.rgb(85, 92, 102))

        val titleLine = if (nameStr.isNotEmpty()) ctx.getString(R.string.pdf_patient_header_named, nameStr)
        else ctx.getString(R.string.pdf_patient_header)
        canvas.drawText(ellipsize(titleLine, head, CONTENT_W - 20f), MARGIN + 10f, startY + 14f, head)
        canvas.drawText(
            ctx.getString(R.string.pdf_patient_line, birthStr, genderStr, weightStr),
            MARGIN + 10f,
            startY + 28f,
            body,
        )
        canvas.drawText(
            ellipsize(ctx.getString(R.string.pdf_patient_med_line, medStr, targetStr), muted, CONTENT_W - 20f),
            MARGIN + 10f,
            startY + 43f,
            muted,
        )
        return startY + boxH + 10f
    }

    private fun drawStatsBox(
        ctx: Context,
        locale: Locale,
        canvas: Canvas,
        stats: ReportStats,
        avgAssessment: BpAssessment,
        startY: Float,
    ): Float {
        val boxH = 88f
        drawBox(canvas, startY, boxH)
        val head = paint(9.5f, bold = true, color = Color.rgb(30, 45, 70))
        val valPaint = paint(10f, bold = true, color = Color.rgb(25, 25, 25))
        val body = paint(8.8f, color = Color.rgb(45, 45, 45))
        val catPaint = paint(9.5f, bold = true, color = avgAssessment.category.colorHex.toInt())

        canvas.drawText(ctx.getString(R.string.pdf_summary_header), MARGIN + 10f, startY + 14f, head)
        val avgBpText = ctx.getString(R.string.pdf_summary_avg_bp, stats.avgSys, stats.avgDia)
        canvas.drawText(avgBpText, MARGIN + 10f, startY + 29f, valPaint)
        canvas.drawText(
            "(${ctx.getString(avgAssessment.category.labelRes)})",
            MARGIN + 18f + valPaint.measureText(avgBpText),
            startY + 29f,
            catPaint,
        )

        val timeSplit = buildList {
            stats.morning?.let { add(ctx.getString(R.string.pdf_summary_morning, it.avgSys, it.avgDia, it.count)) }
            stats.evening?.let { add(ctx.getString(R.string.pdf_summary_evening, it.avgSys, it.avgDia, it.count)) }
            stats.last7Days?.let { add(ctx.getString(R.string.pdf_summary_7d, it.avgSys, it.avgDia)) }
        }.joinToString("   ·   ")
        canvas.drawText(
            ellipsize(timeSplit.ifEmpty { "–" }, body, CONTENT_W - 20f),
            MARGIN + 10f,
            startY + 44f,
            body,
        )

        val pulsePart = stats.avgPulse?.let {
            ctx.getString(R.string.pdf_summary_pulse, it, stats.minPulse ?: it, stats.maxPulse ?: it)
        } ?: ctx.getString(R.string.pdf_summary_pulse_none)
        val weightPart = stats.avgWeight?.let {
            ctx.getString(R.string.pdf_summary_weight, String.format(locale, "%.1f kg", it))
        } ?: ""
        canvas.drawText(
            ellipsize(
                ctx.getString(R.string.pdf_summary_ranges, stats.minSys, stats.maxSys, stats.minDia, stats.maxDia, pulsePart, weightPart),
                body,
                CONTENT_W - 20f,
            ),
            MARGIN + 10f,
            startY + 59f,
            body,
        )

        val dist = BpCategory.entries.mapNotNull { cat ->
            val n = stats.categoryCounts[cat] ?: 0
            if (n > 0) "${ctx.getString(cat.shortLabelRes)}: $n" else null
        }.joinToString(" · ")
        val extras = buildList {
            if (stats.medicationRecordedCount > 0) {
                add(ctx.getString(R.string.pdf_summary_med_taken, stats.medicationTakenCount, stats.medicationRecordedCount))
            }
            if (stats.irregularPulseCount > 0) {
                add(ctx.getString(R.string.pdf_summary_irregular, stats.irregularPulseCount))
            }
        }.joinToString(" · ")
        val fourthLine = if (extras.isNotEmpty()) "$dist   |   $extras" else dist
        canvas.drawText(ellipsize(fourthLine, body, CONTENT_W - 20f), MARGIN + 10f, startY + 74f, body)

        return startY + boxH + 10f
    }

    private fun drawChart(
        ctx: Context,
        canvas: Canvas,
        items: List<Measurement>,
        zone: ZoneId,
        startY: Float,
    ): Float {
        val boxH = 188f
        drawBox(canvas, startY, boxH)
        val head = paint(9.5f, bold = true, color = Color.rgb(30, 45, 70))
        val legend = paint(8f, color = Color.rgb(60, 60, 60))
        canvas.drawText(ctx.getString(R.string.pdf_chart_header), MARGIN + 10f, startY + 14f, head)

        val sysColor = Color.rgb(211, 47, 47)
        val diaColor = Color.rgb(25, 118, 210)
        val pulseColor = Color.rgb(123, 31, 162)
        drawLegendDot(canvas, MARGIN + CONTENT_W - 190f, startY + 11f, sysColor, ctx.getString(R.string.chart_legend_sys), legend)
        drawLegendDot(canvas, MARGIN + CONTENT_W - 122f, startY + 11f, diaColor, ctx.getString(R.string.chart_legend_dia), legend)
        drawLegendDot(canvas, MARGIN + CONTENT_W - 50f, startY + 11f, pulseColor, ctx.getString(R.string.chart_legend_pulse), legend)

        val left = MARGIN + 36f
        val right = MARGIN + CONTENT_W - 12f
        val top = startY + 26f
        val bottom = startY + boxH - 22f
        val plotW = (right - left).coerceAtLeast(1f)
        val plotH = (bottom - top).coerceAtLeast(1f)

        val allVals = buildList {
            items.forEach { m ->
                add(m.systolic)
                add(m.diastolic)
                m.pulse?.let { add(it) }
            }
            add(80)
            add(140)
        }
        val minV = ((allVals.min() - 10).coerceAtLeast(40) / 10) * 10
        val maxV = (((allVals.max() + 10) + 9) / 10) * 10
        val span = (maxV - minV).coerceAtLeast(20).toFloat()

        fun xFor(idx: Int): Float = if (items.size <= 1) left + plotW / 2f else left + plotW * idx / (items.size - 1f)
        fun yFor(v: Float): Float = top + plotH * (1f - (v - minV) / span)

        val gridPaint = Paint().apply {
            color = Color.rgb(225, 228, 232)
            strokeWidth = 0.7f
        }
        val axisText = paint(7.5f, color = Color.rgb(100, 106, 115))
        for (i in 0..4) {
            val v = minV + (span * i / 4f).roundToInt()
            val y = yFor(v.toFloat())
            canvas.drawLine(left, y, right, y, gridPaint)
            canvas.drawText(v.toString(), MARGIN + 10f, y + 2.5f, axisText)
        }

        val guideGood = Paint().apply {
            color = Color.argb(120, 46, 125, 50)
            strokeWidth = 0.9f
            pathEffect = DashPathEffect(floatArrayOf(5f, 4f), 0f)
        }
        val guideHigh = Paint().apply {
            color = Color.argb(120, 239, 108, 0)
            strokeWidth = 0.9f
            pathEffect = DashPathEffect(floatArrayOf(5f, 4f), 0f)
        }
        if (120 in minV..maxV) canvas.drawLine(left, yFor(120f), right, yFor(120f), guideGood)
        if (140 in minV..maxV) canvas.drawLine(left, yFor(140f), right, yFor(140f), guideHigh)
        if (90 in minV..maxV) canvas.drawLine(left, yFor(90f), right, yFor(90f), guideHigh)

        fun drawLineSeries(values: List<Int?>, col: Int, dashed: Boolean = false) {
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = col
                style = Paint.Style.STROKE
                strokeWidth = if (dashed) 1.3f else 1.8f
                if (dashed) pathEffect = DashPathEffect(floatArrayOf(5f, 4f), 0f)
            }
            val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = col
                style = Paint.Style.FILL
            }
            val path = Path()
            var count = 0
            values.forEachIndexed { idx, v ->
                if (v != null) {
                    val x = xFor(idx)
                    val y = yFor(v.toFloat())
                    if (count == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    count++
                }
            }
            if (count >= 2) canvas.drawPath(path, stroke)
            val radius = if (items.size > 40) 1.8f else 2.6f
            values.forEachIndexed { idx, v ->
                if (v != null) canvas.drawCircle(xFor(idx), yFor(v.toFloat()), radius, dot)
            }
        }

        drawLineSeries(items.map { it.systolic }, sysColor)
        drawLineSeries(items.map { it.diastolic }, diaColor)
        drawLineSeries(items.map { it.pulse }, pulseColor, dashed = true)

        val xIndices = when {
            items.size == 1 -> listOf(0)
            items.size == 2 -> listOf(0, 1)
            else -> listOf(0, items.size / 2, items.lastIndex)
        }.distinct()
        xIndices.forEach { idx ->
            val lbl = Instant.ofEpochMilli(items[idx].measuredAt).atZone(zone).format(shortDateFmt)
            val w = axisText.measureText(lbl)
            val x = (xFor(idx) - w / 2f).coerceIn(left, (right - w).coerceAtLeast(left))
            canvas.drawText(lbl, x, bottom + 13f, axisText)
        }

        return startY + boxH + 10f
    }

    private fun drawTableHeader(ctx: Context, canvas: Canvas, startY: Float): Float {
        val bg = Paint().apply { color = Color.rgb(232, 238, 247) }
        canvas.drawRect(MARGIN, startY, MARGIN + CONTENT_W, startY + TABLE_HEADER_H, bg)
        val p = paint(8.5f, bold = true, color = Color.rgb(30, 45, 70))
        val baseline = startY + 13.5f
        canvas.drawText(ctx.getString(R.string.pdf_col_datetime), COL_DATE, baseline, p)
        canvas.drawText(ctx.getString(R.string.pdf_col_bp), COL_BP, baseline, p)
        canvas.drawText(ctx.getString(R.string.pdf_col_pulse), COL_PULSE, baseline, p)
        canvas.drawText(ctx.getString(R.string.pdf_col_weight), COL_WEIGHT, baseline, p)
        canvas.drawText(ctx.getString(R.string.pdf_col_category), COL_CAT, baseline, p)
        canvas.drawText(ctx.getString(R.string.pdf_col_med_note), COL_MED, baseline, p)
        return startY + TABLE_HEADER_H
    }

    private fun drawFooter(ctx: Context, canvas: Canvas, page: Int, totalPages: Int) {
        val p = paint(7.8f, color = Color.rgb(120, 126, 134))
        canvas.drawText(ctx.getString(R.string.pdf_footer), MARGIN, FOOTER_Y, p)
        val pageLabel = ctx.getString(R.string.pdf_page_number, page, totalPages)
        val w = p.measureText(pageLabel)
        canvas.drawText(pageLabel, MARGIN + CONTENT_W - w, FOOTER_Y, p)
    }

    private fun drawBox(canvas: Canvas, y: Float, height: Float) {
        val rect = RectF(MARGIN, y, MARGIN + CONTENT_W, y + height)
        val fill = Paint().apply {
            color = Color.rgb(250, 251, 253)
            style = Paint.Style.FILL
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(215, 220, 228)
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        canvas.drawRoundRect(rect, 6f, 6f, fill)
        canvas.drawRoundRect(rect, 6f, 6f, stroke)
    }

    private fun drawLegendDot(canvas: Canvas, x: Float, y: Float, color: Int, text: String, textPaint: Paint) {
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        canvas.drawCircle(x, y, 3f, dot)
        canvas.drawText(text, x + 6f, y + 3f, textPaint)
    }

    private fun paint(size: Float, bold: Boolean = false, color: Int = Color.BLACK): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = if (bold) Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            else Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + ellipsis) > maxWidth) {
            end--
        }
        return text.substring(0, end) + ellipsis
    }
}
