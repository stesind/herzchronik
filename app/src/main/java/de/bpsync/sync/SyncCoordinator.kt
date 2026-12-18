package de.bpsync.sync

import androidx.health.connect.client.HealthConnectClient
import de.bpsync.BpApp
import de.bpsync.ble.RawMeasurement
import de.bpsync.data.Measurement
import de.bpsync.data.roundWeightTenths
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.time.ZoneOffset

sealed interface SyncOutcome {
    data class Synced(val count: Int) : SyncOutcome
    data object NothingToDo : SyncOutcome
    data object Disabled : SyncOutcome
    data object NotReady : SyncOutcome
    data class Failed(val message: String) : SyncOutcome
}

/** Eine ältere Messung vom Gerät, die in der Tabelle geprüft und übernommen werden kann. */
data class PendingItem(
    val key: Long,
    val raw: RawMeasurement,
    val measuredAt: Long,
    val selected: Boolean = true,
    val weightKg: Float? = null,
    val medication: String? = null,
)

fun RawMeasurement.toEntity(
    measuredAt: Long,
    source: String,
    weightKg: Float? = null,
    medication: String? = null,
    medicationTaken: Boolean = false,
) = Measurement(
    systolic = systolic,
    diastolic = diastolic,
    pulse = pulse,
    meanArterial = meanArterial,
    measuredAt = measuredAt,
    deviceTime = deviceTime?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli(),
    source = source,
    userId = userId,
    irregularPulse = irregularPulse,
    bodyMovement = bodyMovement,
    fingerprint = fingerprint(),
    updatedAt = System.currentTimeMillis(),
    weightKg = weightKg?.let(::roundWeightTenths),
    medication = medication?.trim()?.takeIf { it.isNotEmpty() },
    medicationTaken = medicationTaken,
)

/**
 * Verarbeitet empfangene Messwerte unabhängig von der Oberfläche, damit der Hintergrunddienst sie
 * speichern und mit Health Connect synchronisieren kann.
 *
 * - Die neueste (aktuelle) Messung wird immer direkt mit dem aktuellen Zeitstempel gespeichert und
 *   mit Health Connect synchronisiert.
 * - Überträgt das Gerät zusätzlich ältere (bisher ungesendete) Messungen, landen diese automatisch
 *   in [pendingOlder], damit der Nutzer Datum/Uhrzeit in der Tabelle prüfen, anpassen und gezielt
 *   übernehmen kann.
 */
class SyncCoordinator(private val app: BpApp) {

    private val dao get() = app.db.measurementDao()
    private val prefs = app.getSharedPreferences("bpsync", android.content.Context.MODE_PRIVATE)
    private val zone: ZoneId get() = ZoneId.systemDefault()
    private val mutex = Mutex()
    private val buffer = mutableListOf<RawMeasurement>()
    private var flushJob: Job? = null
    private var keyCounter = 0L

    /** Ist die Oberfläche gerade sichtbar? Dann kommen Meldungen als Snackbar, sonst als Benachrichtigung. */
    var uiVisible = false

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages

    private val _pendingOlder = MutableStateFlow<List<PendingItem>>(emptyList())
    val pendingOlder: StateFlow<List<PendingItem>> = _pendingOlder.asStateFlow()

    fun start() {
        app.appScope.launch {
            app.ble.measurements.collect { raw ->
                buffer += raw
                flushJob?.cancel()
                // Das Gerät sendet mehrere Messwerte kurz hintereinander: erst nach einer Pause verarbeiten.
                flushJob = app.appScope.launch {
                    delay(2_500)
                    flush()
                }
            }
        }
    }

    private suspend fun flush() = withContext(NonCancellable) {
        val batch = buffer.toList().also { buffer.clear() }
        if (batch.isEmpty()) return@withContext
        processBatch(batch)
    }

    private fun report(text: String) {
        _messages.tryEmit(text)
        if (!uiVisible) Notifications.showResult(app, text)
    }

    /**
     * Speichert die neueste Messung direkt mit aktuellem Zeitstempel und legt alle übrigen
     * (älteren, noch nicht importierten) Messungen für die Prüfung in [pendingOlder] ab.
     */
    private suspend fun processBatch(batch: List<RawMeasurement>) {
        val latest = batch.filter { it.deviceTime != null }
            .maxByOrNull { it.deviceTime!!.toEpochSecond(ZoneOffset.UTC) }
            ?: batch.last()
        val older = batch.filter { it !== latest }
        val stagedOlder = stageOlder(older, excludeFingerprint = latest.fingerprint())

        val label = "${latest.systolic}/${latest.diastolic}"
        val profile = app.userProfile.profile.value
        val currentWeight = profile.weightKg?.let(::roundWeightTenths)
        val currentMedication = profile.medication.trim().takeIf { it.isNotEmpty() }
        val id = dao.insert(
            latest.toEntity(
                measuredAt = System.currentTimeMillis(),
                source = "aktuell",
                weightKg = currentWeight,
                medication = currentMedication,
                medicationTaken = false,
            ),
        )
        val olderSuffix = if (stagedOlder > 0) {
            " $stagedOlder ältere Messung(en) warten zur Prüfung in der App."
        } else {
            ""
        }

        if (id == -1L) {
            if (stagedOlder > 0) {
                report("$stagedOlder ältere Messung(en) empfangen – Zeiten prüfen und übernehmen.")
            } else {
                report("Diese Messung ($label) wurde bereits importiert.")
            }
            return
        }

        when (val outcome = syncUnsynced()) {
            is SyncOutcome.Synced ->
                report("Messung $label gespeichert und mit Health Connect synchronisiert.$olderSuffix")
            is SyncOutcome.Disabled ->
                report("Messung $label gespeichert.$olderSuffix")
            is SyncOutcome.Failed ->
                report("Messung $label gespeichert. ${outcome.message}$olderSuffix")
            else ->
                report("Messung $label gespeichert. Health Connect ist noch nicht eingerichtet, sie wird später synchronisiert.$olderSuffix")
        }
    }

    private suspend fun stageOlder(older: List<RawMeasurement>, excludeFingerprint: String?): Int {
        if (older.isEmpty()) return 0
        val knownPending = _pendingOlder.value.mapNotNull { it.raw.fingerprint() }.toMutableSet()
        if (excludeFingerprint != null) knownPending += excludeFingerprint
        val fresh = mutableListOf<RawMeasurement>()
        for (raw in older) {
            val fp = raw.fingerprint()
            if (fp == null || (fp !in knownPending && dao.countByFingerprint(fp) == 0)) {
                fresh += raw
                if (fp != null) knownPending += fp
            }
        }
        if (fresh.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val profile = app.userProfile.profile.value
        val currentWeight = profile.weightKg?.let(::roundWeightTenths)
        val currentMedication = profile.medication.trim().takeIf { it.isNotEmpty() }
        val items = fresh.map { raw ->
            PendingItem(
                key = keyCounter++,
                raw = raw,
                measuredAt = raw.deviceTime?.atZone(zone)?.toInstant()?.toEpochMilli() ?: now,
                weightKg = currentWeight,
                medication = currentMedication,
            )
        }
        _pendingOlder.value = (_pendingOlder.value + items).sortedBy { it.measuredAt }
        return items.size
    }

    // ---------- Ältere Messungen (Tabelle) bearbeiten & übernehmen ----------

    fun setPendingTime(key: Long, newMillis: Long, shiftOthers: Boolean) {
        val old = _pendingOlder.value.firstOrNull { it.key == key } ?: return
        val delta = newMillis - old.measuredAt
        _pendingOlder.value = _pendingOlder.value.map {
            when {
                it.key == key -> it.copy(measuredAt = newMillis)
                shiftOthers -> it.copy(measuredAt = it.measuredAt + delta)
                else -> it
            }
        }.sortedBy { it.measuredAt }
    }

    fun shiftAllPending(deltaMillis: Long) {
        _pendingOlder.value = _pendingOlder.value.map { it.copy(measuredAt = it.measuredAt + deltaMillis) }
            .sortedBy { it.measuredAt }
    }

    fun setAllPendingToNow() {
        val now = System.currentTimeMillis()
        _pendingOlder.value = _pendingOlder.value.map { it.copy(measuredAt = now) }
    }

    fun togglePending(key: Long) {
        _pendingOlder.value = _pendingOlder.value.map {
            if (it.key == key) it.copy(selected = !it.selected) else it
        }
    }

    fun toggleAllPending(selected: Boolean) {
        _pendingOlder.value = _pendingOlder.value.map { it.copy(selected = selected) }
    }

    fun discardPending() {
        _pendingOlder.value = emptyList()
    }

    suspend fun commitPending(): String {
        val items = _pendingOlder.value.filter { it.selected }
        if (items.isEmpty()) return "Keine Messung ausgewählt"
        val ids = dao.insertAll(
            items.map {
                it.raw.toEntity(
                    measuredAt = it.measuredAt,
                    source = "historie",
                    weightKg = it.weightKg,
                    medication = it.medication,
                    medicationTaken = false,
                )
            },
        )
        val inserted = ids.count { it != -1L }
        _pendingOlder.value = _pendingOlder.value.filterNot { it.selected }
        return when (val outcome = syncUnsynced()) {
            is SyncOutcome.Synced -> "$inserted Messung(en) übernommen und mit Health Connect synchronisiert"
            is SyncOutcome.Failed -> "$inserted Messung(en) übernommen. ${outcome.message}"
            else -> "$inserted Messung(en) übernommen"
        }
    }

    private suspend fun hcReady(requiredPermissions: Set<String>): Boolean =
        app.hc.sdkStatus() == HealthConnectClient.SDK_AVAILABLE &&
            runCatching { app.hc.hasPermissions(requiredPermissions) }.getOrDefault(false)

    /** Schreibt alle noch nicht synchronisierten Messungen nach Health Connect. */
    suspend fun syncUnsynced(): SyncOutcome = mutex.withLock {
        val writeBp = prefs.getBoolean("write_bp", true)
        val writePulse = prefs.getBoolean("write_pulse", true)
        val writeWeight = prefs.getBoolean("write_weight", false)
        val required = app.hc.permissionsFor(writeBp, writePulse, writeWeight)
        if (required.isEmpty()) return@withLock SyncOutcome.Disabled
        if (!hcReady(required)) return@withLock SyncOutcome.NotReady
        val items = dao.getUnsynced()
        if (items.isEmpty()) return@withLock SyncOutcome.NothingToDo
        try {
            app.hc.write(items, app.ble.lastDeviceName, writeBp, writePulse, writeWeight)
            dao.markSynced(items.map { it.id })
            SyncOutcome.Synced(items.size)
        } catch (e: Exception) {
            SyncOutcome.Failed("Health-Connect-Fehler: ${e.message}")
        }
    }
}
