package de.herzchronik

import android.app.Application
import android.content.Context
import androidx.room.Room
import de.herzchronik.ble.BpBleManager
import de.herzchronik.ble.FoundDevice
import de.herzchronik.data.AppDatabase
import de.herzchronik.data.AutoBackupManager
import de.herzchronik.data.KnownDevices
import de.herzchronik.data.UserProfileStore
import de.herzchronik.health.HealthConnectSync
import de.herzchronik.sync.Notifications
import de.herzchronik.sync.ReminderScheduler
import de.herzchronik.sync.SyncCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class HerzChronikApp : Application() {

    /** Läuft auf dem Hauptthread und so lange wie der Prozess; unabhängig von der Oberfläche. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val db: AppDatabase by lazy {
        Room.databaseBuilder(this, AppDatabase::class.java, "herzchronik.db")
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4)
            .build()
    }
    val ble: BpBleManager by lazy { BpBleManager(this) }
    val hc: HealthConnectSync by lazy { HealthConnectSync(this) }
    val knownDevices: KnownDevices by lazy { KnownDevices(this) }
    val userProfile: UserProfileStore by lazy { UserProfileStore(this) }
    val autoBackup: AutoBackupManager by lazy { AutoBackupManager(this) }
    val coordinator: SyncCoordinator by lazy { SyncCoordinator(this) }

    private val prefs by lazy { getSharedPreferences("herzchronik", Context.MODE_PRIVATE) }

    /** Läuft der Hintergrunddienst gerade? */
    var serviceRunning = false

    /** Hintergrunddienst ist vom Nutzer eingeschaltet (bleibt über App-Neustarts gespeichert). */
    var serviceEnabled: Boolean
        get() = prefs.getBoolean("service_enabled", false)
        set(value) {
            prefs.edit().putBoolean("service_enabled", value).apply()
        }

    private val _pendingNewDevice = MutableStateFlow<FoundDevice?>(null)

    /** Neu gefundenes Blutdruckgerät, über das der Nutzer noch entscheiden muss. */
    val pendingNewDevice: StateFlow<FoundDevice?> = _pendingNewDevice.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        Notifications.ensureChannels(this)
        ReminderScheduler.syncAll(this)
        ble.setClockSync(prefs.getBoolean("clock_sync", false))
        // Bekannte Geräte immer an den BLE-Client weiterreichen (er verbindet sich nur mit diesen).
        appScope.launch { knownDevices.known.collect { ble.setKnown(it) } }
        // Neu gefundene Blutdruckgeräte: erst fragen, dann verbinden.
        appScope.launch { ble.newDevices.collect { onNewDevice(it) } }
        coordinator.start()
    }

    private fun onNewDevice(device: FoundDevice) {
        if (knownDevices.isKnown(device.address) || knownDevices.isIgnored(device.address)) return
        _pendingNewDevice.value = device
        // Fehlt die Berechtigung für Benachrichtigungen, erscheint die Rückfrage als Dialog in der App.
        Notifications.showNewDevice(this, device)
    }

    /** Antwort auf die Rückfrage (Benachrichtigung oder Dialog). */
    fun decideNewDevice(address: String, name: String?, add: Boolean) {
        if (add) knownDevices.add(address, name) else knownDevices.ignore(address)
        if (_pendingNewDevice.value?.address == address) _pendingNewDevice.value = null
        Notifications.cancelNewDevice(this)
        // Nach "Hinzufügen" verbindet sich der BLE-Client beim nächsten Signal des Geräts und synchronisiert.
        ble.setKnown(knownDevices.known.value)
    }

    /**
     * Legt fest, ob die Bluetooth-Suche läuft: im Hintergrunddienst immer, sonst nur bei sichtbarer
     * App und eingeschaltetem Schalter "Dauernd nach dem Gerät suchen".
     */
    fun reconcileScanning() {
        val wanted = serviceRunning || (coordinator.uiVisible && prefs.getBoolean("auto_scan", true))
        if (wanted) ble.startAuto() else ble.stopAuto()
    }
}
