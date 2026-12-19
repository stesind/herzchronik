package de.herzchronik.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthConnectImportMapperTest {

    @Test
    fun mapsBloodPressureWithNearestPulseAndWeightInWindow() {
        val t1 = 1_765_900_000_000L
        val t2 = t1 + 24 * 3_600_000L

        val bps = listOf(
            HcBloodPressurePoint("rec-1", t1, 121.6, 78.2, originPackage = "com.sec.android.app.shealth"),
            HcBloodPressurePoint("rec-2", t2, 134.1, 84.9, originPackage = null),
            HcBloodPressurePoint("bad", t2 + 1000L, 10.0, 5.0), // ungültig -> übersprungen
        )
        val hrs = listOf(
            HcHeartRatePoint(t1 + 90_000L, 64L),     // +1,5 min -> passt zu t1
            HcHeartRatePoint(t2 + 10 * 60_000L, 78L), // +10 min -> außerhalb ±5-Minuten-Fenster
        )
        val weights = listOf(
            HcWeightPoint(t1 - 2 * 3_600_000L, 75.44), // -2 h -> passt zu t1 (75.4 kg)
            HcWeightPoint(t2 - 18 * 3_600_000L, 76.0), // -18 h -> außerhalb ±12-Stunden-Fenster
        )

        val mapped = HealthConnectImportMapper.map(bps, hrs, weights, nowMillis = 999L)
        assertEquals(2, mapped.size)

        val first = mapped[0]
        assertEquals(122, first.systolic)
        assertEquals(78, first.diastolic)
        assertEquals(64, first.pulse)
        assertEquals(75.4f, first.weightKg)
        assertEquals("Samsung Health", first.source)
        assertEquals("hc:rec-1", first.fingerprint)
        assertTrue(first.syncedToHc)

        val second = mapped[1]
        assertEquals(134, second.systolic)
        assertEquals(85, second.diastolic)
        assertNull(second.pulse)
        assertNull(second.weightKg)
        assertEquals("Health Connect", second.source)
        assertEquals("hc:rec-2", second.fingerprint)
    }

    @Test
    fun resolvesOriginLabelsFromSystemOrKnownMap() {
        assertEquals("Samsung Health", HealthConnectOriginLabels.resolve("com.sec.android.app.shealth"))
        assertEquals("Samsung Health Monitor", HealthConnectOriginLabels.resolve("com.samsung.android.shealthmonitor"))
        assertEquals("Health Connect", HealthConnectOriginLabels.resolve(null))
        assertEquals("Health Connect (com.example.bp)", HealthConnectOriginLabels.resolve("com.example.bp"))
        assertEquals(
            "Custom BP App",
            HealthConnectOriginLabels.resolve("com.example.bp") { "Custom BP App" },
        )
    }
}
