package de.herzchronik.data

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * CSV-Export: Trennzeichen Semikolon, UTF-8 mit BOM, damit deutsches Excel/LibreOffice
 * die Datei direkt korrekt öffnet. Sortiert aufsteigend nach Messzeit.
 */
object CsvExporter {
    private const val SEP = ";"
    private const val EOL = "\r\n"

    private val dateFmt = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm:ss")

    val header = listOf(
        "id", "datum", "uhrzeit", "zeitstempel_iso",
        "systolisch_mmHg", "diastolisch_mmHg", "puls_bpm", "mittlerer_druck_mmHg",
        "gewicht_kg", "medikation", "medikament_eingenommen", "notiz",
        "quelle", "geraetezeit", "unregelmaessiger_puls", "health_connect",
    )

    fun toCsv(list: List<Measurement>, zone: ZoneId = ZoneId.systemDefault()): String {
        val sb = StringBuilder("﻿")
        sb.append(header.joinToString(SEP)).append(EOL)
        for (m in list.sortedBy { it.measuredAt }) {
            val zdt = Instant.ofEpochMilli(m.measuredAt).atZone(zone)
            val deviceTime = m.deviceTime?.let {
                LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone).toString()
            }
            val fields = listOf(
                m.id.toString(),
                zdt.format(dateFmt),
                zdt.format(timeFmt),
                zdt.toOffsetDateTime().toString(),
                m.systolic.toString(),
                m.diastolic.toString(),
                m.pulse?.toString().orEmpty(),
                m.meanArterial?.toString().orEmpty(),
                m.weightKg?.let { String.format(Locale.GERMANY, "%.1f", it) }.orEmpty(),
                m.medication.orEmpty(),
                if (m.medication != null) (if (m.medicationTaken) "ja" else "nein") else "",
                m.note.orEmpty(),
                m.source,
                deviceTime.orEmpty(),
                if (m.irregularPulse) "ja" else "nein",
                if (m.syncedToHc) "ja" else "nein",
            )
            sb.append(fields.joinToString(SEP) { escape(it) }).append(EOL)
        }
        return sb.toString()
    }

    private fun escape(s: String): String =
        if (s.any { it == ';' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + s.replace("\"", "\"\"") + "\""
        } else {
            s
        }
}
