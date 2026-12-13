package de.bpsync

import android.app.Application
import androidx.room.Room
import de.bpsync.ble.BpBleManager
import de.bpsync.data.AppDatabase
import de.bpsync.health.HealthConnectSync

class BpApp : Application() {
    val db: AppDatabase by lazy {
        Room.databaseBuilder(this, AppDatabase::class.java, "bpsync.db").build()
    }
    val ble: BpBleManager by lazy { BpBleManager(this) }
    val hc: HealthConnectSync by lazy { HealthConnectSync(this) }
}
