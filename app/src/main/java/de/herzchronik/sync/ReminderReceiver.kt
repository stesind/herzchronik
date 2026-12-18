package de.herzchronik.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Zeigt die tägliche Mess-Erinnerung an und plant sie nach dem Auslösen bzw. Neustart neu. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ReminderScheduler.ACTION_REMINDER -> {
                Notifications.ensureChannels(context)
                val isMorning = intent.getBooleanExtra(ReminderScheduler.EXTRA_MORNING, true)
                Notifications.showReminder(context, isMorning)
                ReminderScheduler.syncAll(context)
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                ReminderScheduler.syncAll(context)
            }
        }
    }
}
