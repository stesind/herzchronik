package de.herzchronik.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class BpParserTest {

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test
    fun sfloat_basicValues() {
        assertEquals(120.0, BpParser.sfloat(0x0078)!!, 0.0001)
        assertEquals(80.0, BpParser.sfloat(0x0050)!!, 0.0001)
        // Mantisse 1200, Exponent -1 -> 120.0
        assertEquals(120.0, BpParser.sfloat(0xF4B0)!!, 0.0001)
        assertNull(BpParser.sfloat(0x07FF))
    }

    @Test
    fun parse_withTimestampAndPulse() {
        // flags=0x06 (mmHg, Zeitstempel, Puls), 120/80, MAP 93, 2026-12-13 07:12:30, Puls 72
        val data = bytes(
            0x06, 0x78, 0x00, 0x50, 0x00, 0x5D, 0x00,
            0xEA, 0x07, 0x0C, 0x0D, 0x07, 0x0C, 0x1E,
            0x48, 0x00,
        )
        val m = BpParser.parse(data)
        assertNotNull(m)
        assertEquals(120, m!!.systolic)
        assertEquals(80, m.diastolic)
        assertEquals(93, m.meanArterial)
        assertEquals(72, m.pulse)
        assertEquals(LocalDateTime.of(2026, 12, 13, 7, 12, 30), m.deviceTime)
    }

    @Test
    fun parse_withoutTimestamp() {
        val m = BpParser.parse(bytes(0x04, 0x78, 0x00, 0x50, 0x00, 0x5D, 0x00, 0x48, 0x00))
        assertNotNull(m)
        assertNull(m!!.deviceTime)
        assertNull(m.fingerprint())
    }

    @Test
    fun parse_truncatedReturnsNull() {
        assertNull(BpParser.parse(bytes(0x06, 0x78, 0x00)))
    }
}
