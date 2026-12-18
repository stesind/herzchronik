package de.bpsync.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.bpsync.data.Measurement
import de.bpsync.sync.Notifications
import java.time.LocalDate

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

private val blePermissions: Array<String> =
    if (Build.VERSION.SDK_INT >= 31) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val measurements by vm.measurements.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val mode by vm.mode.collectAsStateWithLifecycle()
    val ble by vm.bleState.collectAsStateWithLifecycle()
    val hcState by vm.hcState.collectAsStateWithLifecycle()
    val known by vm.knownDevices.collectAsStateWithLifecycle()
    val pendingNew by vm.pendingNewDevice.collectAsStateWithLifecycle()
    val serviceEnabled by vm.serviceEnabled.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val writePulse by vm.writePulse.collectAsStateWithLifecycle()
    val autoEnabled by vm.autoEnabled.collectAsStateWithLifecycle()
    val clockSync by vm.clockSync.collectAsStateWithLifecycle()
    var showInfo by remember { mutableStateOf(false) }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            vm.consumeMessage()
            snackbar.showSnackbar(it)
        }
    }

    var showScan by remember { mutableStateOf(false) }
    var editPending by remember { mutableStateOf<PendingItem?>(null) }
    var editMeasurement by remember { mutableStateOf<Measurement?>(null) }
    var deleteMeasurement by remember { mutableStateOf<Measurement?>(null) }
    var timeEditTarget by remember { mutableStateOf<Measurement?>(null) }

    // --- Berechtigungen / Launcher ---
    var afterBlePermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    val blePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        if (result.values.all { it }) afterBlePermission?.invoke()
        else vm.showMessage("Bluetooth-Berechtigung wurde nicht erteilt")
        afterBlePermission = null
    }

    fun withBle(action: () -> Unit) {
        val missing = blePermissions.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) action()
        else {
            afterBlePermission = action
            blePermissionLauncher.launch(missing.toTypedArray())
        }
    }

    // Benachrichtigungen (Android 13+): für Dienst-, Rückfrage- und Ergebnis-Benachrichtigungen.
    var notificationsEnabled by remember { mutableStateOf(Notifications.canPost(context)) }
    var openSettingsIfDenied by remember { mutableStateOf(false) }
    var afterNotifPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationsEnabled = Notifications.canPost(context)
        if (granted || notificationsEnabled) {
            vm.refreshServiceNotification()
        } else if (openSettingsIfDenied) {
            val activity = context.findActivity()
            val canAskAgain = Build.VERSION.SDK_INT >= 33 && activity != null &&
                ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
            if (!canAskAgain) openNotificationSettings(context)
            else vm.showMessage("Ohne Benachrichtigungen werden Dienst- und Messmeldungen nicht angezeigt.")
        } else {
            vm.showMessage("Ohne Benachrichtigungen werden Dienst- und Messmeldungen nicht angezeigt.")
        }
        openSettingsIfDenied = false
        afterNotifPermission?.invoke()
        afterNotifPermission = null
    }

    fun withNotifications(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            afterNotifPermission = action
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            action()
        }
    }

    // Beim Fortsetzen: Suche starten (bei sichtbarer App, wenn der Schalter an ist) und den
    // Hintergrunddienst bei Bedarf starten. Beim Pausieren läuft nur noch der Dienst weiter.
    LifecycleResumeEffect(Unit) {
        notificationsEnabled = Notifications.canPost(context)
        withBle { vm.onForeground() }
        onPauseOrDispose { vm.onBackground() }
    }

    val hcLauncher = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract(),
    ) { vm.onHcPermissionResult() }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri -> uri?.let { vm.exportCsv(it) } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("BP Sync") },
                actions = {
                    TextButton(onClick = { exportLauncher.launch("blutdruck_${LocalDate.now()}.csv") }) {
                        Text("CSV-Export")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ---------- Gerät ----------
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Blutdruckmessgerät", style = MaterialTheme.typography.titleMedium)
                        if (known.isEmpty()) {
                            Text("Noch kein bekanntes Gerät.")
                        } else {
                            known.forEach { d ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(d.name ?: "Unbekannt", style = MaterialTheme.typography.titleSmall)
                                        Text(d.address, style = MaterialTheme.typography.bodySmall)
                                    }
                                    TextButton(onClick = { vm.removeKnownDevice(d.address) }) { Text("Entfernen") }
                                }
                            }
                        }
                        Text(ble.status, style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = mode == ImportMode.CURRENT,
                                onClick = { vm.setMode(ImportMode.CURRENT) },
                                label = { Text("Aktuelle Messung") },
                            )
                            FilterChip(
                                selected = mode == ImportMode.HISTORY,
                                onClick = { vm.setMode(ImportMode.HISTORY) },
                                label = { Text("Historie") },
                            )
                        }
                        Text(
                            if (mode == ImportMode.CURRENT)
                                "Datum und Uhrzeit werden automatisch auf den Zeitpunkt des Empfangs gesetzt."
                            else
                                "Alle Messungen im Gerät werden eingelesen; Datum/Uhrzeit kannst du vor dem Import anpassen.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(
                                checked = autoEnabled,
                                onCheckedChange = { vm.setAutoEnabled(it) },
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Dauernd nach dem Gerät suchen (solange die App offen ist)")
                        }
                        Text(
                            "Das Gerät muss nicht gekoppelt werden. Sobald eine Messung beendet ist, verbindet sich " +
                                "die App mit einem bekannten Gerät und holt die Daten ab. Ein neues Blutdruckgerät " +
                                "wird nie automatisch verbunden: Die App fragt zuerst, ob sie es hinzufügen soll, " +
                                "und synchronisiert erst danach.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(
                                checked = serviceEnabled,
                                onCheckedChange = { on ->
                                    if (on) withNotifications { withBle { vm.setServiceEnabled(true) } }
                                    else vm.setServiceEnabled(false)
                                },
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Im Hintergrund auf das Gerät warten (Hintergrunddienst)")
                        }
                        Text(
                            "Auch bei geschlossener App: Sobald ein bekanntes Gerät sendet, speichert die App die " +
                                "neueste Messung und synchronisiert sie mit Health Connect. Dafür zeigt Android eine " +
                                "dauerhafte Benachrichtigung. Ältere Messungen im Gerät liest der Modus „Historie“ in " +
                                "der offenen App ein.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (serviceEnabled && !notificationsEnabled) {
                            Text(
                                "Benachrichtigungen sind deaktiviert – Android blendet die Hintergrunddienst- und " +
                                    "Ergebnis-Benachrichtigungen daher aus.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    val needsRuntimeGrant = Build.VERSION.SDK_INT >= 33 &&
                                        ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.POST_NOTIFICATIONS,
                                        ) != PackageManager.PERMISSION_GRANTED
                                    if (needsRuntimeGrant) {
                                        openSettingsIfDenied = true
                                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        openNotificationSettings(context)
                                    }
                                }) { Text("Benachrichtigungen erlauben") }
                                TextButton(onClick = { openNotificationSettings(context) }) {
                                    Text("Einstellungen")
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(checked = clockSync, onCheckedChange = { vm.setClockSync(it) })
                            Spacer(Modifier.width(8.dp))
                            Text("Uhr des Geräts bei jeder Verbindung auf Handyzeit stellen")
                        }
                        if (ble.clockStatus.isNotEmpty()) {
                            Text(ble.clockStatus, style = MaterialTheme.typography.bodySmall)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                withBle { vm.startScan(); showScan = true }
                            }) { Text("Gerät manuell auswählen") }
                            if (ble.deviceInfo.isNotEmpty()) {
                                TextButton(onClick = { showInfo = !showInfo }) {
                                    Text(if (showInfo) "Geräteinfo verbergen" else "Geräteinfo anzeigen")
                                }
                            }
                        }
                        if (showInfo && ble.deviceInfo.isNotEmpty()) {
                            Text(
                                ble.deviceInfo,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            )
                        }
                    }
                }
            }

            // ---------- Health Connect ----------
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Health Connect", style = MaterialTheme.typography.titleMedium)
                        when (hcState) {
                            HcState.CHECKING -> Text("Prüfe …")
                            HcState.UNAVAILABLE -> Text("Health Connect ist auf diesem Gerät nicht verfügbar.")
                            HcState.UPDATE_REQUIRED -> {
                                Text("Health Connect muss installiert bzw. aktualisiert werden.")
                                Button(onClick = {
                                    context.startActivity(
                                        Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse("market://details?id=com.google.android.apps.healthdata"),
                                        ),
                                    )
                                }) { Text("Im Play Store öffnen") }
                            }
                            HcState.NEEDS_PERMISSION -> {
                                Text("Zugriff auf Blutdruck und Herzfrequenz ist noch nicht erteilt.")
                                Button(onClick = { hcLauncher.launch(vm.hcPermissions) }) {
                                    Text("Berechtigungen erteilen")
                                }
                            }
                            HcState.READY -> {
                                Text("Verbunden. Neue Messungen werden automatisch geschrieben.")
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Switch(checked = writePulse, onCheckedChange = { vm.setWritePulse(it) })
                                    Spacer(Modifier.width(8.dp))
                                    Text("Puls als Herzfrequenz mitschreiben")
                                }
                                OutlinedButton(onClick = { vm.syncNow() }) { Text("Jetzt synchronisieren") }
                            }
                        }
                    }
                }
            }

            // ---------- Import-Vorschau (Historie) ----------
            if (pending.isNotEmpty()) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Import prüfen (${pending.size})",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                "Tippe auf eine Zeit, um Datum/Uhrzeit zu ändern. Mit den Knöpfen kannst du alle Zeiten auf einmal verschieben.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                OutlinedButton(onClick = { vm.shiftAllPending(-DAY) }) { Text("−1 Tag") }
                                OutlinedButton(onClick = { vm.shiftAllPending(-HOUR) }) { Text("−1 Std") }
                                OutlinedButton(onClick = { vm.shiftAllPending(HOUR) }) { Text("+1 Std") }
                                OutlinedButton(onClick = { vm.shiftAllPending(DAY) }) { Text("+1 Tag") }
                            }
                            TextButton(onClick = { vm.setAllPendingToNow() }) { Text("Alle auf jetzt setzen") }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { vm.commitPending() }) { Text("Importieren") }
                                OutlinedButton(onClick = { vm.discardPending() }) { Text("Verwerfen") }
                            }
                        }
                    }
                }
                items(pending, key = { "p${it.key}" }) { item ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = item.selected, onCheckedChange = { vm.togglePending(item.key) })
                        Column(
                            Modifier
                                .weight(1f)
                                .clickable { editPending = item },
                        ) {
                            Text(
                                "${item.raw.systolic}/${item.raw.diastolic} mmHg" +
                                    (item.raw.pulse?.let { " · Puls $it" } ?: ""),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(formatMillis(item.measuredAt), style = MaterialTheme.typography.bodyMedium)
                            item.raw.deviceTime?.let {
                                Text(
                                    "Gerätezeit: ${it.format(dateTimeFormat)}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }

            // ---------- Gespeicherte Messungen ----------
            item {
                Text(
                    "Gespeicherte Messungen (${measurements.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            items(measurements, key = { it.id }) { m ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { editMeasurement = m }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${m.systolic}/${m.diastolic} mmHg" + (m.pulse?.let { " · Puls $it" } ?: ""),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(formatMillis(m.measuredAt), style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        if (m.syncedToHc) "✓ HC" else "· offen",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                HorizontalDivider()
            }
        }
    }

    // ---------- Dialoge ----------
    pendingNew?.let { d ->
        AlertDialog(
            onDismissRequest = { },
            title = { Text("Neues Blutdruckgerät gefunden") },
            text = {
                Text(
                    "${d.name ?: "Unbekannt"} (${d.address})\n\nAls bekanntes Gerät hinzufügen? " +
                        "Erst danach wird synchronisiert.",
                )
            },
            confirmButton = { TextButton(onClick = { vm.answerNewDevice(true) }) { Text("Hinzufügen") } },
            dismissButton = { TextButton(onClick = { vm.answerNewDevice(false) }) { Text("Ignorieren") } },
        )
    }

    if (showScan) {
        AlertDialog(
            onDismissRequest = { vm.stopScan(); showScan = false },
            title = { Text(if (ble.scanning) "Suche läuft …" else "Gerät auswählen") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (ble.found.isEmpty()) {
                        Text(
                            "Noch nichts gefunden. Das Gerät sendet erst nach einer abgeschlossenen Messung: " +
                                "lass dieses Fenster offen und führe eine Messung durch.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    ble.found.forEach { d ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    vm.selectDevice(d.address, d.name)
                                    showScan = false
                                }
                                .padding(vertical = 8.dp),
                        ) {
                            Text(d.name ?: "Unbekannt", style = MaterialTheme.typography.titleSmall)
                            Text(
                                d.address + if (d.bonded) " · gekoppelt" else "",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        HorizontalDivider()
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { withBle { vm.startScan() } }) { Text("Neu suchen") }
            },
            dismissButton = {
                TextButton(onClick = { vm.stopScan(); showScan = false }) { Text("Schließen") }
            },
        )
    }

    editPending?.let { item ->
        DateTimeDialog(
            title = "Datum & Uhrzeit",
            initialMillis = item.measuredAt,
            offerShiftOthers = pending.size > 1,
            onConfirm = { millis, shift ->
                vm.setPendingTime(item.key, millis, shift)
                editPending = null
            },
            onDismiss = { editPending = null },
        )
    }

    editMeasurement?.let { m ->
        AlertDialog(
            onDismissRequest = { editMeasurement = null },
            title = { Text("${m.systolic}/${m.diastolic} mmHg") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(formatMillis(m.measuredAt))
                    Text("Quelle: ${m.source}", style = MaterialTheme.typography.bodySmall)
                    m.deviceTime?.let {
                        Text("Gerätezeit: ${formatMillis(it)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { deleteMeasurement = m; editMeasurement = null }) { Text("Löschen") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { editMeasurement = null }) { Text("Schließen") }
                    TextButton(onClick = {
                        val target = m
                        editMeasurement = null
                        timeEditTarget = target
                    }) { Text("Zeit ändern") }
                }
            },
        )
    }

    timeEditTarget?.let { m ->
        DateTimeDialog(
            title = "Datum & Uhrzeit ändern",
            initialMillis = m.measuredAt,
            offerShiftOthers = false,
            onConfirm = { millis, _ ->
                vm.updateTime(m, millis)
                timeEditTarget = null
            },
            onDismiss = { timeEditTarget = null },
        )
    }

    deleteMeasurement?.let { m ->
        AlertDialog(
            onDismissRequest = { deleteMeasurement = null },
            title = { Text("Messung löschen?") },
            text = { Text("${m.systolic}/${m.diastolic} mmHg vom ${formatMillis(m.measuredAt)} wird auch aus Health Connect entfernt.") },
            confirmButton = {
                TextButton(onClick = { vm.delete(m); deleteMeasurement = null }) { Text("Löschen") }
            },
            dismissButton = { TextButton(onClick = { deleteMeasurement = null }) { Text("Abbrechen") } },
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }.onFailure {
        val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(fallback)
    }
}
