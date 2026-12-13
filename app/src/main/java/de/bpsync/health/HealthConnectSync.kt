package de.bpsync.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Pressure
import de.bpsync.data.Measurement
import java.time.Instant
import java.time.ZoneId

/**
 * Schreibt Messungen in Health Connect.
 *
 * Jede Messung bekommt eine stabile clientRecordId ("bpsync-bp-<id>"). Dadurch wird beim erneuten
 * Schreiben (z. B. nach einer Zeitkorrektur) der vorhandene Eintrag aktualisiert statt dupliziert;
 * als clientRecordVersion dient der Zeitstempel der letzten Änderung.
 */
class HealthConnectSync(private val context: Context) {

    val permissions: Set<String> = setOf(
        HealthPermission.getWritePermission(BloodPressureRecord::class),
        HealthPermission.getWritePermission(HeartRateRecord::class),
    )

    fun sdkStatus(): Int = HealthConnectClient.getSdkStatus(context)

    private val client: HealthConnectClient by lazy { HealthConnectClient.getOrCreate(context) }

    suspend fun hasPermissions(): Boolean =
        client.permissionController.getGrantedPermissions().containsAll(permissions)

    suspend fun write(items: List<Measurement>, deviceName: String?, writePulse: Boolean) {
        if (items.isEmpty()) return
        val device = Device(
            manufacturer = "Medisana",
            model = deviceName ?: "Blutdruckmessgerät",
            type = Device.TYPE_UNKNOWN,
        )
        val records = mutableListOf<androidx.health.connect.client.records.Record>()
        for (m in items) {
            val time = Instant.ofEpochMilli(m.measuredAt)
            val offset = ZoneId.systemDefault().rules.getOffset(time)
            records += BloodPressureRecord(
                time = time,
                zoneOffset = offset,
                systolic = Pressure.millimetersOfMercury(m.systolic.toDouble()),
                diastolic = Pressure.millimetersOfMercury(m.diastolic.toDouble()),
                metadata = Metadata.activelyRecorded(
                    device = device,
                    clientRecordId = bpId(m.id),
                    clientRecordVersion = m.updatedAt,
                ),
            )
            val pulse = m.pulse
            if (writePulse && pulse != null) {
                records += HeartRateRecord(
                    startTime = time,
                    startZoneOffset = offset,
                    endTime = time.plusSeconds(1),
                    endZoneOffset = offset,
                    samples = listOf(HeartRateRecord.Sample(time, pulse.toLong())),
                    metadata = Metadata.activelyRecorded(
                        device = device,
                        clientRecordId = hrId(m.id),
                        clientRecordVersion = m.updatedAt,
                    ),
                )
            }
        }
        client.insertRecords(records)
    }

    suspend fun delete(id: Long) {
        client.deleteRecords(BloodPressureRecord::class, emptyList(), listOf(bpId(id)))
        client.deleteRecords(HeartRateRecord::class, emptyList(), listOf(hrId(id)))
    }

    private fun bpId(id: Long) = "bpsync-bp-$id"
    private fun hrId(id: Long) = "bpsync-hr-$id"
}
