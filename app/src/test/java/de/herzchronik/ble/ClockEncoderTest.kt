package de.herzchronik.ble

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class ClockEncoderTest {

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    // Sonntag, 13.12.2026 07:12:30
    private val t = LocalDateTime.of(2026, 12, 13, 7, 12, 30)

    @Test
    fun dateTime_isSevenBytes() {
        // 2026 = 0x07EA -> EA 07
        assertArrayEquals(
            bytes(0xEA, 0x07, 12, 13, 7, 12, 30),
            ClockEncoder.encode(ClockEncoder.KIND_DATE_TIME, t),
        )
    }

    @Test
    fun currentTime_addsWeekdayFractionAndReason() {
        val out = ClockEncoder.encode(ClockEncoder.KIND_CURRENT_TIME, t)
        assertEquals(10, out.size)
        // Sonntag = 7
        assertArrayEquals(bytes(0xEA, 0x07, 12, 13, 7, 12, 30, 7, 0, 1), out)
    }
}
