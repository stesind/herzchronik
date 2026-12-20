package de.herzchronik.sync

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import de.herzchronik.MainActivity
import de.herzchronik.R
import de.herzchronik.ble.FoundDevice
import de.herzchronik.data.AppLocale

/** Benachrichtigungen: Hintergrunddienst, Rückfrage zu neuen Geräten, Ergebnis und Erinnerungen. */
@SuppressLint("MissingPermission")
object Notifications {
    private const val CH_SERVICE = "service"
    private const val CH_NEW_DEVICE = "new_device"
    private const val CH_RESULT = "result"
    private const val CH_REMINDER = "reminder"

    const val ID_SERVICE = 1
    private const val ID_NEW_DEVICE = 2
    private const val ID_RESULT = 3
    private const val ID_REMINDER = 4
    private const val ID_HC_SYNC = 5
    private const val ID_HC_IMPORT = 6
    private const val ID_BACKUP = 7

    const val ACTION_ADD = "de.herzchronik.action.ADD_DEVICE"
    const val ACTION_IGNORE = "de.herzchronik.action.IGNORE_DEVICE"
    const val EXTRA_ADDRESS = "address"
    const val EXTRA_NAME = "name"

    private const val ICON = android.R.drawable.stat_sys_data_bluetooth

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val ctx = AppLocale.wrap(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(
                CH_SERVICE,
                ctx.getString(R.string.notif_ch_service_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = ctx.getString(R.string.notif_ch_service_desc)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CH_NEW_DEVICE,
                ctx.getString(R.string.notif_ch_new_device_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = ctx.getString(R.string.notif_ch_new_device_desc)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CH_RESULT,
                ctx.getString(R.string.notif_ch_result_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = ctx.getString(R.string.notif_ch_result_desc)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CH_REMINDER,
                ctx.getString(R.string.notif_ch_reminder_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = ctx.getString(R.string.notif_ch_reminder_desc)
            },
        )
    }

    fun canPost(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    // ---------- Hintergrunddienst ----------

    fun serviceNotification(context: Context, text: String): Notification {
        val ctx = AppLocale.wrap(context)
        val stop = PendingIntent.getService(
            context,
            1,
            Intent(context, SyncService::class.java).setAction(SyncService.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CH_SERVICE)
            .setSmallIcon(ICON)
            .setContentTitle(ctx.getString(R.string.notif_service_title))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp(context))
            .addAction(0, ctx.getString(R.string.common_stop), stop)
            .build()
    }

    fun updateService(context: Context, text: String) {
        if (canPost(context)) NotificationManagerCompat.from(context).notify(ID_SERVICE, serviceNotification(context, text))
    }

    // ---------- Neues Gerät: Rückfrage ----------

    /** Zeigt die Rückfrage. Gibt false zurück, wenn Benachrichtigungen nicht erlaubt sind. */
    fun showNewDevice(context: Context, device: FoundDevice): Boolean {
        if (!canPost(context)) return false
        val ctx = AppLocale.wrap(context)
        val label = device.name ?: device.address
        val text = ctx.getString(R.string.notif_new_device_text, label)
        val notification = NotificationCompat.Builder(context, CH_NEW_DEVICE)
            .setSmallIcon(ICON)
            .setContentTitle(ctx.getString(R.string.notif_new_device_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openApp(context))
            .addAction(0, ctx.getString(R.string.common_add), decision(context, ACTION_ADD, device))
            .addAction(0, ctx.getString(R.string.common_ignore), decision(context, ACTION_IGNORE, device))
            .build()
        NotificationManagerCompat.from(context).notify(ID_NEW_DEVICE, notification)
        return true
    }

    fun cancelNewDevice(context: Context) {
        NotificationManagerCompat.from(context).cancel(ID_NEW_DEVICE)
    }

    private fun decision(context: Context, action: String, device: FoundDevice): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            (action + device.address).hashCode(),
            Intent(context, DeviceDecisionReceiver::class.java)
                .setAction(action)
                .putExtra(EXTRA_ADDRESS, device.address)
                .putExtra(EXTRA_NAME, device.name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    // ---------- Ergebnisse & Ereignisse ----------

    fun showResult(context: Context, text: String) {
        val ctx = AppLocale.wrap(context)
        postEvent(context, ID_RESULT, ctx.getString(R.string.notif_event_ble_title), text)
    }

    fun showHcSync(context: Context, text: String) {
        val ctx = AppLocale.wrap(context)
        postEvent(context, ID_HC_SYNC, ctx.getString(R.string.notif_event_hc_sync_title), text)
    }

    fun showHcImport(context: Context, text: String) {
        val ctx = AppLocale.wrap(context)
        postEvent(context, ID_HC_IMPORT, ctx.getString(R.string.notif_event_hc_import_title), text)
    }

    fun showBackup(context: Context, text: String) {
        val ctx = AppLocale.wrap(context)
        postEvent(context, ID_BACKUP, ctx.getString(R.string.notif_event_backup_title), text)
    }

    private fun postEvent(context: Context, id: Int, title: String, text: String) {
        if (!canPost(context)) return
        val notification = NotificationCompat.Builder(context, CH_RESULT)
            .setSmallIcon(ICON)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .build()
        NotificationManagerCompat.from(context).notify(id, notification)
    }

    // ---------- Mess-Erinnerung ----------

    fun showReminder(context: Context, isMorning: Boolean) {
        if (!canPost(context)) return
        val ctx = AppLocale.wrap(context)
        val title = ctx.getString(
            if (isMorning) R.string.notif_reminder_morning_title else R.string.notif_reminder_evening_title,
        )
        val text = ctx.getString(R.string.notif_reminder_body)
        val notification = NotificationCompat.Builder(context, CH_REMINDER)
            .setSmallIcon(ICON)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .build()
        NotificationManagerCompat.from(context).notify(ID_REMINDER, notification)
    }
}
