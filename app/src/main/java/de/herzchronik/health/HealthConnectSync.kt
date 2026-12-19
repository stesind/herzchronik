package de.herzchronik.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Pressure
import de.herzchronik.data.Measurement
import de.herzchronik.data.roundWeightTenths
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/** Plattformunabhängige Rohdaten aus Health Connect (leicht in JVM-Unit-Tests prüfbar). */
data class HcBloodPressurePoint(
    val recordId: String,
    val measuredAtMillis: Long,
    val systolicMmHg: Double,
    val diastolicMmHg: Double,
    val originPackage: String? = null,
)

data class HcHeartRatePoint(
    val timeMillis: Long,
    val beatsPerMinute: Long,
)

data class HcWeightPoint(
    val timeMillis: Long,
    val kilograms: Double,
)

/** Löst den Package-Namen einer Health-Connect-Quell-App in einen lesbaren App-Namen auf. */
object HealthConnectOriginLabels {

    private val knownApps = mapOf(
        "com.sec.android.app.shealth" to "Samsung Health",
        "com.samsung.android.shealthmonitor" to "Samsung Health Monitor",
        "com.google.android.apps.fitness" to "Google Fit",
        "com.fitbit.FitbitMobile" to "Fitbit",
        "com.garmin.android.apps.connectmobile" to "Garmin Connect",
        "com.withings.wiscale2" to "Withings",
        "com.omronhealthcare.omronconnect" to "OMRON connect",
        "com.beurer.healthmanagerpro" to "beurer HealthManager Pro",
        "com.beurer.healthmanager" to "beurer HealthManager",
        "com.medisana.vitadockplus" to "VitaDock+",
        "com.qardio.android" to "Qardio",
        "com.ihealthlabs.android.myvitals" to "iHealth MyVitals",
        "com.mi.health" to "Mi Fitness",
        "com.huawei.health" to "Huawei Health",
        "com.polar.polarflow" to "Polar Flow",
        "de.herzchronik" to "HerzChronik",
    )

    fun resolve(
        packageName: String?,
        systemLabelLookup: (String) -> String? = { null },
    ): String {
        val pkg = packageName?.trim()?.takeIf { it.isNotEmpty() } ?: return "Health Connect"
        systemLabelLookup(pkg)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        knownApps[pkg]?.let { return it }
        return "Health Connect ($pkg)"
    }
}

/** Ordnet Health-Connect-Blutdruckwerten zeitnahe Puls- und Gewichtswerte zu. */
object HealthConnectImportMapper {

    private const val PULSE_MATCH_WINDOW_MS = 5 * 60_000L       // ±5 Minuten
    private const val WEIGHT_MATCH_WINDOW_MS = 12 * 3_600_000L  // ±12 Stunden

    fun map(
        bloodPressures: List<HcBloodPressurePoint>,
        heartRates: List<HcHeartRatePoint>,
        weights: List<HcWeightPoint>,
        nowMillis: Long = System.currentTimeMillis(),
        originLabelLookup: (String) -> String? = { null },
    ): List<Measurement> {
        val sortedHr = heartRates.sortedBy { it.timeMillis }
        val sortedWt = weights.sortedBy { it.timeMillis }

        return bloodPressures.mapNotNull { bp ->
            val sys = bp.systolicMmHg.roundToInt()
            val dia = bp.diastolicMmHg.roundToInt()
            if (sys !in 40..300 || dia !in 20..200 || bp.measuredAtMillis <= 0L) {
                return@mapNotNull null
            }
            val pulse = sortedHr
                .minByOrNull { abs(it.timeMillis - bp.measuredAtMillis) }
                ?.takeIf { abs(it.timeMillis - bp.measuredAtMillis) <= PULSE_MATCH_WINDOW_MS }
                ?.beatsPerMinute
                ?.toInt()
                ?.takeIf { it in 20..250 }

            val weightKg = sortedWt
                .minByOrNull { abs(it.timeMillis - bp.measuredAtMillis) }
                ?.takeIf { abs(it.timeMillis - bp.measuredAtMillis) <= WEIGHT_MATCH_WINDOW_MS }
                ?.kilograms
                ?.toFloat()
                ?.takeIf { it in 20f..350f }
                ?.let(::roundWeightTenths)

            val source = HealthConnectOriginLabels.resolve(bp.originPackage, originLabelLookup)

            Measurement(
                systolic = sys,
                diastolic = dia,
                pulse = pulse,
                measuredAt = bp.measuredAtMillis,
                source = source,
                fingerprint = "hc:${bp.recordId}",
                syncedToHc = true,
                updatedAt = nowMillis,
                weightKg = weightKg,
            )
        }.sortedBy { it.measuredAt }
    }
}

/**
 * Schreibt und liest Messungen in bzw. aus Health Connect (einzeln konfigurierbar für Blutdruck,
 * Puls und Gewicht).
 *
 * Jede Messung bekommt stabile clientRecordIds ("herzchronik-bp-<id>", "herzchronik-hr-<id>", "herzchronik-wt-<id>").
 * Dadurch wird beim erneuten Schreiben (z. B. nach einer Zeit- oder Gewichtskorrektur) der vorhandene
 * Eintrag aktualisiert statt dupliziert; als clientRecordVersion dient der Zeitstempel der letzten Änderung.
 */
class HealthConnectSync(private val context: Context) {

    private val bpPermission = HealthPermission.getWritePermission(BloodPressureRecord::class)
    private val hrPermission = HealthPermission.getWritePermission(HeartRateRecord::class)
    private val wtPermission = HealthPermission.getWritePermission(WeightRecord::class)

    private val readBpPermission = HealthPermission.getReadPermission(BloodPressureRecord::class)
    private val readHrPermission = HealthPermission.getReadPermission(HeartRateRecord::class)
    private val readWtPermission = HealthPermission.getReadPermission(WeightRecord::class)

    fun permissionsFor(writeBp: Boolean, writePulse: Boolean, writeWeight: Boolean): Set<String> = buildSet {
        if (writeBp) add(bpPermission)
        if (writePulse) add(hrPermission)
        if (writeWeight) add(wtPermission)
    }

    /** Lese-Berechtigungen für den Import aus Health Connect (inkl. Historie, sofern vom Gerät unterstützt). */
    fun readPermissions(): Set<String> = buildSet {
        add(readBpPermission)
        add(readHrPermission)
        add(readWtPermission)
        val historyAvailable = runCatching {
            client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY) ==
                HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        }.getOrDefault(false)
        if (historyAvailable) {
            add(HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY)
        }
    }

    suspend fun hasReadBloodPressurePermission(): Boolean =
        runCatching { readBpPermission in client.permissionController.getGrantedPermissions() }.getOrDefault(false)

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

    /** Liest alle verfügbaren Blutdruckmessungen (inkl. zeitnaher Puls- & Gewichtswerte) aus Health Connect. */
    suspend fun readMeasurements(): List<Measurement> {
        val granted = client.permissionController.getGrantedPermissions()
        if (readBpPermission !in granted) {
            throw SecurityException("Missing Health Connect read permission for blood pressure")
        }
        val range = TimeRangeFilter.between(Instant.EPOCH, Instant.now().plusSeconds(60))

        val bpPoints = mutableListOf<HcBloodPressurePoint>()
        var bpToken: String? = null
        do {
            val resp = client.readRecords(
                ReadRecordsRequest(
                    recordType = BloodPressureRecord::class,
                    timeRangeFilter = range,
                    pageToken = bpToken,
                ),
            )
            for (rec in resp.records) {
                bpPoints += HcBloodPressurePoint(
                    recordId = rec.metadata.id,
                    measuredAtMillis = rec.time.toEpochMilli(),
                    systolicMmHg = rec.systolic.inMillimetersOfMercury,
                    diastolicMmHg = rec.diastolic.inMillimetersOfMercury,
                    originPackage = rec.metadata.dataOrigin.packageName,
                )
            }
            bpToken = resp.pageToken
        } while (bpToken != null)

        if (bpPoints.isEmpty()) return emptyList()

        val hrPoints = mutableListOf<HcHeartRatePoint>()
        if (readHrPermission in granted) {
            runCatching {
                var hrToken: String? = null
                do {
                    val resp = client.readRecords(
                        ReadRecordsRequest(
                            recordType = HeartRateRecord::class,
                            timeRangeFilter = range,
                            pageToken = hrToken,
                        ),
                    )
                    for (rec in resp.records) {
                        for (sample in rec.samples) {
                            hrPoints += HcHeartRatePoint(
                                timeMillis = sample.time.toEpochMilli(),
                                beatsPerMinute = sample.beatsPerMinute,
                            )
                        }
                    }
                    hrToken = resp.pageToken
                } while (hrToken != null)
            }
        }

        val wtPoints = mutableListOf<HcWeightPoint>()
        if (readWtPermission in granted) {
            runCatching {
                var wtToken: String? = null
                do {
                    val resp = client.readRecords(
                        ReadRecordsRequest(
                            recordType = WeightRecord::class,
                            timeRangeFilter = range,
                            pageToken = wtToken,
                        ),
                    )
                    for (rec in resp.records) {
                        wtPoints += HcWeightPoint(
                            timeMillis = rec.time.toEpochMilli(),
                            kilograms = rec.weight.inKilograms,
                        )
                    }
                    wtToken = resp.pageToken
                } while (wtToken != null)
            }
        }

        return HealthConnectImportMapper.map(
            bloodPressures = bpPoints,
            heartRates = hrPoints,
            weights = wtPoints,
            originLabelLookup = ::resolveAppLabel,
        )
    }

    private fun resolveAppLabel(packageName: String): String? = runCatching {
        val pm = context.packageManager
        val info = pm.getApplicationInfo(packageName, 0)
        pm.getApplicationLabel(info).toString().takeIf { it.isNotBlank() && it != packageName }
    }.getOrNull()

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
