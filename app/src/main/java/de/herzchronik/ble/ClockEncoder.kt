package de.herzchronik.ble

import java.time.LocalDateTime

/** Kodiert die Handyzeit für die Bluetooth-Zeit-Eigenschaften (little endian). */
object ClockEncoder {
    /** "Current Time" (0x2A2B): 10 Bytes. */
    const val KIND_CURRENT_TIME = 0

    /** "Date Time" (0x2A08): 7 Bytes. */
    const val KIND_DATE_TIME = 1

    fun encode(kind: Int, t: LocalDateTime): ByteArray {
        val base = byteArrayOf(
            (t.year and 0xFF).toByte(), (t.year shr 8).toByte(),
            t.monthValue.toByte(), t.dayOfMonth.toByte(),
            t.hour.toByte(), t.minute.toByte(), t.second.toByte(),
        )
        // Current Time: + Wochentag (1 = Montag), Bruchteil 1/256 s, Grund 0x01 = "manuelle Zeitänderung"
        return if (kind == KIND_CURRENT_TIME) base + byteArrayOf(t.dayOfWeek.value.toByte(), 0, 1) else base
    }
}
