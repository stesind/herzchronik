package de.herzchronik.sync

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class ReminderSchedulerTest {

    @Test
    fun schedulesTodayWhenTimeIsInFuture() {
        val now = ZonedDateTime.of(2026, 12, 18, 7, 30, 0, 0, ZoneOffset.UTC)
        val expected = ZonedDateTime.of(2026, 12, 18, 8, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
        assertEquals(expected, ReminderScheduler.nextTriggerMillis(now, 8, 0))
    }

    @Test
    fun schedulesTomorrowWhenTimeAlreadyPassed() {
        val now = ZonedDateTime.of(2026, 12, 18, 8, 0, 0, 0, ZoneOffset.UTC)
        val expected = ZonedDateTime.of(2026, 12, 19, 8, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
        assertEquals(expected, ReminderScheduler.nextTriggerMillis(now, 8, 0))
    }
}
