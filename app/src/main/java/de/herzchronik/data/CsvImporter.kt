package de.herzchronik.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Importiert CSV-Dateien im Format von [CsvExporter] (Semikolon- oder Komma-getrennt,
 * UTF-8 mit oder ohne BOM). Verhindert Duplikate über stabile Fingerprints.
 */
object CsvImporter {

    private val dateFmt = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    private val timeFmtSec = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val timeFmtMin = DateTimeFormatter.ofPattern("HH:mm")

    data class ParseResult(
        val measurements: List<Measurement>,
        val skippedRows: Int,
    )

    fun parse(csv: String, zone: ZoneId = ZoneId.systemDefault()): ParseResult {
        val cleaned = csv.removePrefix("\uFEFF")
        val lines = cleaned.lineSequence().map { it.trimEnd('\r') }.filter { it.isNotBlank() }.toList()
        if (lines.size < 2) return ParseResult(emptyList(), 0)

        val headerLine = lines.first()
        val sep = if (headerLine.count { it == ';' } >= headerLine.count { it == ',' }) ';' else ','
        val headers = splitCsvLine(headerLine, sep).map { it.trim().lowercase() }
        val index = headers.withIndex().associate { (i, name) -> name to i }

        val items = mutableListOf<Measurement>()
        var skipped = 0

        for (line in lines.drop(1)) {
            val cols = splitCsvLine(line, sep)
            fun col(vararg names: String): String? {
                for (n in names) {
                    val i = index[n] ?: continue
                    val v = cols.getOrNull(i)?.trim()
                    if (!v.isNullOrEmpty()) return v
                }
                return null
            }

            val sys = col("systolisch_mmhg", "systolisch", "sys")?.toIntOrNull()
            val dia = col("diastolisch_mmhg", "diastolisch", "dia")?.toIntOrNull()
            val measuredAt = parseTimestamp(
                iso = col("zeitstempel_iso"),
                dateStr = col("datum"),
                timeStr = col("uhrzeit"),
                zone = zone,
            )
            if (sys == null || dia == null || sys <= 0 || dia <= 0 || measuredAt == null) {
                skipped++
                continue
            }

            val pulse = col("puls_bpm", "puls")?.toIntOrNull()?.takeIf { it > 0 }
            val map = col("mittlerer_druck_mmhg", "map")?.toIntOrNull()?.takeIf { it > 0 }
            val weight = col("gewicht_kg", "gewicht")?.replace(',', '.')?.toFloatOrNull()?.takeIf { it in 20f..350f }
                ?.let(::roundWeightTenths)
            val medication = col("medikation")
            val medTaken = parseBool(col("medikament_eingenommen"))
            val note = col("notiz")
            val source = col("quelle") ?: "csv"
            val deviceLdt = col("geraetezeit")?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
            val deviceTime = deviceLdt?.atZone(zone)?.toInstant()?.toEpochMilli()
            val irregular = parseBool(col("unregelmaessiger_puls"))
            val syncedHc = parseBool(col("health_connect"))

            val fingerprint = if (deviceLdt != null) {
                "${deviceLdt.toEpochSecond(ZoneOffset.UTC)}|$sys|$dia|${pulse ?: ""}|"
            } else {
                "csv|${measuredAt / 1000L}|$sys|$dia|${pulse ?: ""}"
            }

            items += Measurement(
                systolic = sys,
                diastolic = dia,
                pulse = pulse,
                meanArterial = map,
                measuredAt = measuredAt,
                deviceTime = deviceTime,
                source = source,
                irregularPulse = irregular,
                fingerprint = fingerprint,
                syncedToHc = syncedHc,
                updatedAt = System.currentTimeMillis(),
                weightKg = weight,
                medication = medication,
                medicationTaken = medTaken,
                note = note,
            )
        }
        return ParseResult(items, skipped)
    }

    private fun parseTimestamp(iso: String?, dateStr: String?, timeStr: String?, zone: ZoneId): Long? {
        if (iso != null) {
            runCatching { OffsetDateTime.parse(iso).toInstant().toEpochMilli() }.getOrNull()?.let { return it }
            runCatching { LocalDateTime.parse(iso).atZone(zone).toInstant().toEpochMilli() }.getOrNull()?.let { return it }
        }
        if (dateStr != null) {
            val d = runCatching { LocalDate.parse(dateStr, dateFmt) }.getOrNull()
                ?: runCatching { LocalDate.parse(dateStr) }.getOrNull()
                ?: return null
            val t = if (timeStr != null) {
                runCatching { LocalTime.parse(timeStr, timeFmtSec) }.getOrNull()
                    ?: runCatching { LocalTime.parse(timeStr, timeFmtMin) }.getOrNull()
                    ?: LocalTime.MIDNIGHT
            } else {
                LocalTime.MIDNIGHT
            }
            return LocalDateTime.of(d, t).atZone(zone).toInstant().toEpochMilli()
        }
        return null
    }

    private fun parseBool(v: String?): Boolean = when (v?.lowercase()) {
        "ja", "true", "1", "yes" -> true
        else -> false
    }

    internal fun splitCsvLine(line: String, sep: Char): List<String> {
        val result = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                inQuotes && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> {
                    cur.append('"')
                    i++
                }
                c == '"' -> inQuotes = !inQuotes
                c == sep && !inQuotes -> {
                    result += cur.toString()
                    cur.clear()
                }
                else -> cur.append(c)
            }
            i++
        }
        result += cur.toString()
        return result
    }
}
