package de.herzchronik.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Pressure
import de.herzchronik.data.Measurement
import java.time.Instant
import java.time.ZoneId

/**
 * Schreibt Messungen in Health Connect (einzeln konfigurierbar für Blutdruck, Puls und Gewicht).
 *
 * Jede Messung bekommt stabile clientRecordIds ("herzchronik-bp-<id>", "herzchronik-hr-<id>", "herzchronik-wt-<id>").
 * Dadurch wird beim erneuten Schreiben (z. B. nach einer Zeit- oder Gewichtskorrektur) der vorhandene
 * Eintrag aktualisiert statt dupliziert; als clientRecordVersion dient der Zeitstempel der letzten Änderung.
 */
class HealthConnectSync(private val context: Context) {

    private val bpPermission = HealthPermission.getWritePermission(BloodPressureRecord::class)
    private val hrPermission = HealthPermission.getWritePermission(HeartRateRecord::class)
    private val wtPermission = HealthPermission.getWritePermission(WeightRecord::class)

    fun permissionsFor(writeBp: Boolean, writePulse: Boolean, writeWeight: Boolean): Set<String> = buildSet {
        if (writeBp) add(bpPermission)
        if (writePulse) add(hrPermission)
        if (writeWeight) add(wtPermission)
    }

    fun sdkStatus(): Int = HealthConnectClient.getSdkStatus(context)

    private val client: HealthConnectClient by lazy { HealthConnectClient.getOrCreate(context) }

    suspend fun hasPermissions(required: Set<String>): Boolean {
        if (required.isEmpty()) return true
        return client.permissionController.getGrantedPermissions().containsAll(required)
    }

    suspend fun write(
        items: List<Measurement>,
        deviceName: String?,
        writeBp: Boolean,
        writePulse: Boolean,
        writeWeight: Boolean,
    ) {
        if (items.isEmpty()) return
        val device = Device(
            manufacturer = "Medisana",
            model = deviceName ?: "Blutdruckmessgerät",
            type = Device.TYPE_UNKNOWN,
        )
        val records = mutableListOf<Record>()
        for (m in items) {
            val time = Instant.ofEpochMilli(m.measuredAt)
            val offset = ZoneId.systemDefault().rules.getOffset(time)
            if (writeBp) {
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
            }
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
            val weight = m.weightKg
            if (writeWeight && weight != null) {
                records += WeightRecord(
                    time = time,
                    zoneOffset = offset,
                    weight = Mass.kilograms(weight.toDouble()),
                    metadata = Metadata.manualEntry(
                        clientRecordId = wtId(m.id),
                        clientRecordVersion = m.updatedAt,
                    ),
                )
            }
        }
        if (records.isNotEmpty()) client.insertRecords(records)
    }

    suspend fun delete(id: Long) {
        val granted = runCatching { client.permissionController.getGrantedPermissions() }.getOrDefault(emptySet())
        if (bpPermission in granted) {
            runCatching { client.deleteRecords(BloodPressureRecord::class, emptyList(), listOf(bpId(id))) }
        }
        if (hrPermission in granted) {
            runCatching { client.deleteRecords(HeartRateRecord::class, emptyList(), listOf(hrId(id))) }
        }
        if (wtPermission in granted) {
            runCatching { client.deleteRecords(WeightRecord::class, emptyList(), listOf(wtId(id))) }
        }
    }

    private fun bpId(id: Long) = "herzchronik-bp-$id"
    private fun hrId(id: Long) = "herzchronik-hr-$id"
    private fun wtId(id: Long) = "herzchronik-wt-$id"
}
