package de.bpsync.sync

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
import de.bpsync.MainActivity
import de.bpsync.ble.FoundDevice

/** Benachrichtigungen: Hintergrunddienst, Rückfrage zu neuen Geräten, Ergebnis einer Synchronisation. */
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

    const val ACTION_ADD = "de.bpsync.action.ADD_DEVICE"
    const val ACTION_IGNORE = "de.bpsync.action.IGNORE_DEVICE"
    const val EXTRA_ADDRESS = "address"
    const val EXTRA_NAME = "name"

    private const val ICON = android.R.drawable.stat_sys_data_bluetooth

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CH_SERVICE, "Hintergrunddienst", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Dauerhafte Anzeige, solange BP Sync im Hintergrund auf das Messgerät wartet"
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_NEW_DEVICE, "Neue Geräte", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Rückfrage, ob ein neu gefundenes Blutdruckgerät hinzugefügt werden soll"
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_RESULT, "Messungen", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Ergebnis der automatischen Synchronisation"
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_REMINDER, "Mess-Erinnerungen", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Tägliche Erinnerung an die Blutdruckmessung"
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
        val stop = PendingIntent.getService(
            context,
            1,
            Intent(context, SyncService::class.java).setAction(SyncService.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CH_SERVICE)
            .setSmallIcon(ICON)
            .setContentTitle("BP Sync wartet auf das Blutdruckmessgerät")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp(context))
            .addAction(0, "Beenden", stop)
            .build()
    }

    fun updateService(context: Context, text: String) {
        if (canPost(context)) NotificationManagerCompat.from(context).notify(ID_SERVICE, serviceNotification(context, text))
    }

    // ---------- Neues Gerät: Rückfrage ----------

    /** Zeigt die Rückfrage. Gibt false zurück, wenn Benachrichtigungen nicht erlaubt sind. */
    fun showNewDevice(context: Context, device: FoundDevice): Boolean {
        if (!canPost(context)) return false
        val label = device.name ?: device.address
        val text = "$label als bekanntes Gerät hinzufügen und synchronisieren?"
        val notification = NotificationCompat.Builder(context, CH_NEW_DEVICE)
            .setSmallIcon(ICON)
            .setContentTitle("Neues Blutdruckgerät gefunden")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openApp(context))
            .addAction(0, "Hinzufügen", decision(context, ACTION_ADD, device))
            .addAction(0, "Ignorieren", decision(context, ACTION_IGNORE, device))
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

    // ---------- Ergebnis ----------

    fun showResult(context: Context, text: String) {
        if (!canPost(context)) return
        val notification = NotificationCompat.Builder(context, CH_RESULT)
            .setSmallIcon(ICON)
            .setContentTitle("BP Sync")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .build()
        NotificationManagerCompat.from(context).notify(ID_RESULT, notification)
    }

    // ---------- Mess-Erinnerung ----------

    fun showReminder(context: Context, isMorning: Boolean) {
        if (!canPost(context)) return
        val title = if (isMorning) "Morgen-Messung" else "Abend-Messung"
        val text = "Zeit für deine Blutdruckmessung."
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
