package de.herzchronik.sync

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import de.herzchronik.HerzChronikApp
import de.herzchronik.R
import de.herzchronik.data.AppLocale
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Hintergrunddienst (Vordergrunddienst mit dauerhafter Benachrichtigung): hält die Bluetooth-Suche am
 * Laufen, auch wenn die App geschlossen ist. Sobald ein bekanntes Gerät sendet, verbindet sich die App,
 * holt die Messung ab und synchronisiert sie (siehe [SyncCoordinator]). Unbekannte Blutdruckgeräte lösen
 * nur eine Rückfrage aus.
 */
class SyncService : Service() {

    companion object {
        const val ACTION_STOP = "de.herzchronik.action.STOP_SERVICE"
    }

    private val app get() = application as HerzChronikApp
    private var statusJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            app.serviceEnabled = false
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            val notification = Notifications.serviceNotification(this, app.ble.state.value.status)
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(Notifications.ID_SERVICE, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(Notifications.ID_SERVICE, notification)
            }
        } catch (e: Exception) {
            // z. B. fehlende Bluetooth-Berechtigung oder Start aus dem Hintergrund nicht erlaubt
            app.serviceEnabled = false
            Notifications.showResult(
                this,
                AppLocale.wrap(this).getString(R.string.msg_service_start_failed, e.message.orEmpty()),
            )
            stopSelf()
            return START_NOT_STICKY
        }
        app.serviceRunning = true
        app.reconcileScanning()
        if (statusJob == null) {
            statusJob = app.appScope.launch {
                app.ble.state.map { it.status }.distinctUntilChanged().collect { text ->
                    Notifications.updateService(this@SyncService, text)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        statusJob?.cancel()
        statusJob = null
        app.serviceRunning = false
        app.reconcileScanning()
        super.onDestroy()
    }
}
