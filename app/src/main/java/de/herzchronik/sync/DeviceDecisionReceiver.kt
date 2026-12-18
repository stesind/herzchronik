package de.herzchronik.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import de.herzchronik.HerzChronikApp

/** Antwort auf die Benachrichtigung "Neues Blutdruckgerät gefunden": Hinzufügen oder Ignorieren. */
class DeviceDecisionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as HerzChronikApp
        val address = intent.getStringExtra(Notifications.EXTRA_ADDRESS) ?: return
        val name = intent.getStringExtra(Notifications.EXTRA_NAME)
        when (intent.action) {
            Notifications.ACTION_ADD -> app.decideNewDevice(address, name, add = true)
            Notifications.ACTION_IGNORE -> app.decideNewDevice(address, name, add = false)
        }
    }
}
