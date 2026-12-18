package de.bpsync.sync

import androidx.health.connect.client.HealthConnectClient
import de.bpsync.BpApp
import de.bpsync.ble.RawMeasurement
import de.bpsync.data.Measurement
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.time.ZoneOffset

sealed interface SyncOutcome {
    data class Synced(val count: Int) : SyncOutcome
    data object NothingToDo : SyncOutcome
    data object NotReady : SyncOutcome
    data class Failed(val message: String) : SyncOutcome
}

fun RawMeasurement.toEntity(measuredAt: Long, source: String) = Measurement(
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
)

/**
 * Verarbeitet empfangene Messwerte unabhängig von der Oberfläche, damit der Hintergrunddienst sie
 * speichern und mit Health Connect synchronisieren kann.
 *
 * - Ist die App offen und im Modus "Historie", übernimmt die Oberfläche den Stapel ([historyHandler]).
 * - Sonst wird die neueste Messung als "aktuelle Messung" gespeichert (Zeitpunkt = jetzt) und synchronisiert.
 *   Ältere Messungen im Gerät werden im Hintergrund NICHT übernommen; dafür gibt es den Modus "Historie".
 */
class SyncCoordinator(private val app: BpApp) {

    private val dao get() = app.db.measurementDao()
    private val prefs = app.getSharedPreferences("bpsync", android.content.Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val buffer = mutableListOf<RawMeasurement>()
    private var flushJob: Job? = null

    /** Die offene Oberfläche kann hier Historien-Stapel übernehmen (true = übernommen). */
    var historyHandler: (suspend (List<RawMeasurement>) -> Boolean)? = null

    /** Ist die Oberfläche gerade sichtbar? Dann kommen Meldungen als Snackbar, sonst als Benachrichtigung. */
    var uiVisible = false

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages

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
        val handled = historyHandler?.invoke(batch) ?: false
        if (!handled) importCurrent(batch)
    }

    private fun report(text: String) {
        _messages.tryEmit(text)
        if (!uiVisible) Notifications.showResult(app, text)
    }

    /** Aktuelle Messung: neuester Eintrag, Zeitpunkt wird automatisch auf "jetzt" gesetzt. */
    private suspend fun importCurrent(batch: List<RawMeasurement>) {
        val latest = batch.filter { it.deviceTime != null }
            .maxByOrNull { it.deviceTime!!.toEpochSecond(ZoneOffset.UTC) }
            ?: batch.last()
        val label = "${latest.systolic}/${latest.diastolic}"
        val id = dao.insert(latest.toEntity(System.currentTimeMillis(), "aktuell"))
        if (id == -1L) {
            report("Diese Messung ($label) wurde bereits importiert.")
            return
        }
        when (val outcome = syncUnsynced()) {
            is SyncOutcome.Synced -> report("Messung $label gespeichert und mit Health Connect synchronisiert.")
            is SyncOutcome.Failed -> report("Messung $label gespeichert. ${outcome.message}")
            else -> report("Messung $label gespeichert. Health Connect ist noch nicht eingerichtet, sie wird später synchronisiert.")
        }
    }

    private suspend fun hcReady(): Boolean =
        app.hc.sdkStatus() == HealthConnectClient.SDK_AVAILABLE &&
            runCatching { app.hc.hasPermissions() }.getOrDefault(false)

    /** Schreibt alle noch nicht synchronisierten Messungen nach Health Connect. */
    suspend fun syncUnsynced(): SyncOutcome = mutex.withLock {
        if (!hcReady()) return@withLock SyncOutcome.NotReady
        val items = dao.getUnsynced()
        if (items.isEmpty()) return@withLock SyncOutcome.NothingToDo
        try {
            app.hc.write(items, app.ble.lastDeviceName, prefs.getBoolean("write_pulse", true))
            dao.markSynced(items.map { it.id })
            SyncOutcome.Synced(items.size)
        } catch (e: Exception) {
            SyncOutcome.Failed("Health-Connect-Fehler: ${e.message}")
        }
    }
}
