package de.herzchronik.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Eine Blutdruckmessung in der eigenen Datenbank.
 *
 * [measuredAt] ist der (ggf. vom Nutzer korrigierte) Messzeitpunkt in Epoch-Millisekunden und wird
 * für Health Connect und den CSV-Export verwendet. [deviceTime] ist der Originalzeitstempel des
 * Geräts (falls es einen gesendet hat) und dient nur zur Information.
 *
 * [fingerprint] verhindert Doppelimporte: Das Gerät sendet seine Historie bei jeder Verbindung
 * erneut, gleiche Messwerte mit gleichem Gerätezeitstempel werden nur einmal gespeichert.
 */
@Entity(
    tableName = "measurements",
    indices = [Index(value = ["fingerprint"], unique = true)],
)
data class Measurement(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val systolic: Int,
    val diastolic: Int,
    val pulse: Int? = null,
    val meanArterial: Int? = null,
    val measuredAt: Long,
    val deviceTime: Long? = null,
    val source: String,
    val userId: Int? = null,
    val irregularPulse: Boolean = false,
    val bodyMovement: Boolean = false,
    val fingerprint: String? = null,
    val syncedToHc: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
    val weightKg: Float? = null,
    val medication: String? = null,
    val medicationTaken: Boolean = false,
    val note: String? = null,
)
