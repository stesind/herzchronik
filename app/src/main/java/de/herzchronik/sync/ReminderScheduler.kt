package de.herzchronik.sync

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.time.ZonedDateTime

data class ReminderSettings(
    val morningEnabled: Boolean = false,
    val morningHour: Int = 8,
    val morningMinute: Int = 0,
    val eveningEnabled: Boolean = false,
    val eveningHour: Int = 20,
    val eveningMinute: Int = 0,
)

/** Plant tägliche Morgen- und Abend-Erinnerungen über AlarmManager (ohne Spezialberechtigung). */
object ReminderScheduler {

    const val ACTION_REMINDER = "de.herzchronik.action.MEASUREMENT_REMINDER"
    const val EXTRA_MORNING = "morning"

    private const val REQ_MORNING = 101
    private const val REQ_EVENING = 102

    private const val KEY_MORNING_ON = "reminder_morning_on"
    private const val KEY_MORNING_H = "reminder_morning_h"
    private const val KEY_MORNING_M = "reminder_morning_m"
    private const val KEY_EVENING_ON = "reminder_evening_on"
    private const val KEY_EVENING_H = "reminder_evening_h"
    private const val KEY_EVENING_M = "reminder_evening_m"

    fun load(context: Context): ReminderSettings {
        val prefs = context.getSharedPreferences("herzchronik", Context.MODE_PRIVATE)
        return ReminderSettings(
            morningEnabled = prefs.getBoolean(KEY_MORNING_ON, false),
            morningHour = prefs.getInt(KEY_MORNING_H, 8).coerceIn(0, 23),
            morningMinute = prefs.getInt(KEY_MORNING_M, 0).coerceIn(0, 59),
            eveningEnabled = prefs.getBoolean(KEY_EVENING_ON, false),
            eveningHour = prefs.getInt(KEY_EVENING_H, 20).coerceIn(0, 23),
            eveningMinute = prefs.getInt(KEY_EVENING_M, 0).coerceIn(0, 59),
        )
    }

    fun saveAndSync(context: Context, settings: ReminderSettings) {
        context.getSharedPreferences("herzchronik", Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_MORNING_ON, settings.morningEnabled)
            .putInt(KEY_MORNING_H, settings.morningHour)
            .putInt(KEY_MORNING_M, settings.morningMinute)
            .putBoolean(KEY_EVENING_ON, settings.eveningEnabled)
            .putInt(KEY_EVENING_H, settings.eveningHour)
            .putInt(KEY_EVENING_M, settings.eveningMinute)
            .apply()
        syncAll(context, settings)
    }

    fun syncAll(context: Context, settings: ReminderSettings = load(context)) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val now = ZonedDateTime.now()
        scheduleOne(context, am, REQ_MORNING, true, settings.morningEnabled, settings.morningHour, settings.morningMinute, now)
        scheduleOne(context, am, REQ_EVENING, false, settings.eveningEnabled, settings.eveningHour, settings.eveningMinute, now)
    }

    /** Berechnet den nächsten Auslösezeitpunkt (heute oder morgen, falls Uhrzeit schon vorbei). */
    fun nextTriggerMillis(now: ZonedDateTime, hour: Int, minute: Int): Long {
        var target = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        if (!target.isAfter(now)) target = target.plusDays(1)
        return target.toInstant().toEpochMilli()
    }

    private fun scheduleOne(
        context: Context,
        am: AlarmManager,
        reqCode: Int,
        isMorning: Boolean,
        enabled: Boolean,
        hour: Int,
        minute: Int,
        now: ZonedDateTime,
    ) {
        val pi = PendingIntent.getBroadcast(
            context,
            reqCode,
            Intent(context, ReminderReceiver::class.java)
                .setAction(ACTION_REMINDER)
                .putExtra(EXTRA_MORNING, isMorning),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        am.cancel(pi)
        if (enabled) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextTriggerMillis(now, hour, minute), pi)
        }
    }
}
