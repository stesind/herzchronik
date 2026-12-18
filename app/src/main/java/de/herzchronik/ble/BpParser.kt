package de.herzchronik.ble

import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.pow
import kotlin.math.roundToInt

/** Ein vom Gerät übertragener Messwert (Bluetooth SIG "Blood Pressure Measurement", 0x2A35). */
data class RawMeasurement(
    val systolic: Int,
    val diastolic: Int,
    val meanArterial: Int?,
    val pulse: Int?,
    /** Zeitstempel laut Gerätekalender (lokale Zeit, ohne Zeitzone) – kann falsch/ungestellt sein. */
    val deviceTime: LocalDateTime?,
    val userId: Int?,
    val irregularPulse: Boolean,
    val bodyMovement: Boolean,
) {
    /** Eindeutiger Schlüssel gegen Doppelimporte; null, wenn das Gerät keinen Zeitstempel sendet. */
    fun fingerprint(): String? = deviceTime?.let {
        "${it.toEpochSecond(ZoneOffset.UTC)}|$systolic|$diastolic|${pulse ?: ""}|${userId ?: ""}"
    }
}

object BpParser {
    private const val KPA_TO_MMHG = 7.50062

    /** IEEE-11073 16-bit SFLOAT. Gibt null für NaN/NRes/±Unendlich zurück. */
    fun sfloat(raw: Int): Double? {
        val r = raw and 0xFFFF
        if (r == 0x07FF || r == 0x0800 || r == 0x0801 || r == 0x07FE || r == 0x0802) return null
        var mantissa = r and 0x0FFF
        if (mantissa >= 0x0800) mantissa -= 0x1000
        var exponent = r shr 12
        if (exponent >= 0x08) exponent -= 0x10
        return mantissa * 10.0.pow(exponent)
    }

    /** Parst die Characteristic 0x2A35. Gibt null zurück, wenn die Daten ungültig sind. */
    fun parse(data: ByteArray): RawMeasurement? {
        return try {
            var pos = 0
            fun u8(): Int = data[pos++].toInt() and 0xFF
            fun u16(): Int {
                val lo = u8()
                val hi = u8()
                return lo or (hi shl 8)
            }

            val flags = u8()
            val kpa = (flags and 0x01) != 0
            val hasTime = (flags and 0x02) != 0
            val hasPulse = (flags and 0x04) != 0
            val hasUser = (flags and 0x08) != 0
            val hasStatus = (flags and 0x10) != 0

            val factor = if (kpa) KPA_TO_MMHG else 1.0
            val sys = sfloat(u16())?.times(factor)?.roundToInt()
            val dia = sfloat(u16())?.times(factor)?.roundToInt()
            val map = sfloat(u16())?.times(factor)?.roundToInt()
            if (sys == null || dia == null || sys <= 0 || dia <= 0) return null

            var time: LocalDateTime? = null
            if (hasTime) {
                val year = u16()
                val month = u8()
                val day = u8()
                val hour = u8()
                val minute = u8()
                val second = u8()
                time = runCatching { LocalDateTime.of(year, month, day, hour, minute, second) }.getOrNull()
            }
            val pulse = if (hasPulse) sfloat(u16())?.roundToInt()?.takeIf { it > 0 } else null
            val user = if (hasUser) u8().takeIf { it != 0xFF } else null
            val status = if (hasStatus) u16() else 0

            RawMeasurement(
                systolic = sys,
                diastolic = dia,
                meanArterial = map?.takeIf { it > 0 },
                pulse = pulse,
                deviceTime = time,
                userId = user,
                irregularPulse = (status and 0x04) != 0,
                bodyMovement = (status and 0x01) != 0,
            )
        } catch (e: IndexOutOfBoundsException) {
            null
        }
    }
}
