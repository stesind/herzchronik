package de.bpsync.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.bpsync.data.BloodPressureClassifier
import de.bpsync.data.BpAssessment
import de.bpsync.data.BpCategory
import de.bpsync.data.Measurement
import de.bpsync.sync.Notifications
import de.bpsync.sync.PendingItem
import java.time.LocalDate
import java.util.Locale

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

private enum class AppScreen { MAIN, CHART, SETTINGS }

private val blePermissions: Array<String> =
    if (Build.VERSION.SDK_INT >= 31) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MainScreen(vm: MainViewModel, openSettingsNonce: Int = 0) {
    val context = LocalContext.current
    val measurements by vm.measurements.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val ble by vm.bleState.collectAsStateWithLifecycle()
    val hcState by vm.hcState.collectAsStateWithLifecycle()
    val known by vm.knownDevices.collectAsStateWithLifecycle()
    val pendingNew by vm.pendingNewDevice.collectAsStateWithLifecycle()
    val serviceEnabled by vm.serviceEnabled.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val writeBp by vm.writeBp.collectAsStateWithLifecycle()
    val writePulse by vm.writePulse.collectAsStateWithLifecycle()
    val writeWeight by vm.writeWeight.collectAsStateWithLifecycle()
    val reminders by vm.reminders.collectAsStateWithLifecycle()
    val autoEnabled by vm.autoEnabled.collectAsStateWithLifecycle()
    val clockSync by vm.clockSync.collectAsStateWithLifecycle()
    val userProfile by vm.userProfile.collectAsStateWithLifecycle()
    var showMenu by remember { mutableStateOf(false) }
    var screen by remember { mutableStateOf(AppScreen.MAIN) }
    LaunchedEffect(openSettingsNonce) {
        if (openSettingsNonce > 0) screen = AppScreen.SETTINGS
    }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            vm.consumeMessage()
            snackbar.showSnackbar(it)
        }
    }

    var showScan by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }
    var showPdfDialog by remember { mutableStateOf(false) }
    var pendingPdfDays by remember { mutableStateOf<Long?>(null) }
    var editPending by remember { mutableStateOf<PendingItem?>(null) }
    var editMeasurementId by remember { mutableStateOf<Long?>(null) }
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

    // Benachrichtigungen (Android 13+) und Akku-Optimierung.
    var notificationsEnabled by remember { mutableStateOf(Notifications.canPost(context)) }
    var batteryOptimizationIgnored by remember { mutableStateOf(isBatteryOptimizationIgnored(context)) }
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
        batteryOptimizationIgnored = isBatteryOptimizationIgnored(context)
        withBle { vm.onForeground() }
        onPauseOrDispose { vm.onBackground() }
    }

    val hcLauncher = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract(),
    ) { vm.onHcPermissionResult() }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri -> uri?.let { vm.exportCsv(it) } }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { vm.importCsv(it) } }

    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri -> uri?.let { vm.exportPdfReport(it, pendingPdfDays) } }

    fun requestNotificationsFromButton() {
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
    }

    fun openHcPlayStore() {
        context.startActivity(
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse("market://details?id=com.google.android.apps.healthdata"),
            ),
        )
    }

    BackHandler(enabled = screen != AppScreen.MAIN) {
        screen = AppScreen.MAIN
    }

    when (screen) {
        AppScreen.CHART -> {
            ChartScreen(
                measurements = measurements,
                userProfile = userProfile,
                onBack = { screen = AppScreen.MAIN },
            )
        }
        AppScreen.SETTINGS -> {
            SettingsScreen(
                userProfile = userProfile,
                known = known,
                ble = ble,
                autoEnabled = autoEnabled,
                serviceEnabled = serviceEnabled,
                notificationsEnabled = notificationsEnabled,
                batteryOptimizationIgnored = batteryOptimizationIgnored,
                clockSync = clockSync,
                hcState = hcState,
                writeBp = writeBp,
                writePulse = writePulse,
                writeWeight = writeWeight,
                reminders = reminders,
                snackbar = snackbar,
                onBack = { screen = AppScreen.MAIN },
                onNameChange = { vm.setName(it) },
                onBirthDateChange = { vm.setBirthDate(it) },
                onGenderChange = { vm.setGender(it) },
                onWeightChange = { vm.setWeightKg(it) },
                onMedicationChange = { vm.setMedication(it) },
                onAutoEnabledChange = { vm.setAutoEnabled(it) },
                onServiceEnabledChange = { on ->
                    if (on) withNotifications { withBle { vm.setServiceEnabled(true) } }
                    else vm.setServiceEnabled(false)
                },
                onRequestNotifications = { requestNotificationsFromButton() },
                onOpenNotificationSettings = { openNotificationSettings(context) },
                onOpenBatterySettings = { openBatterySettings(context) },
                onClockSyncChange = { vm.setClockSync(it) },
                onRemoveKnownDevice = { vm.removeKnownDevice(it) },
                onManualScan = { withBle { vm.startScan(); showScan = true } },
                onOpenHcPlayStore = { openHcPlayStore() },
                onRequestHcPermissions = { hcLauncher.launch(vm.hcPermissions) },
                onWriteBpChange = { vm.setWriteBp(it) },
                onWritePulseChange = { vm.setWritePulse(it) },
                onWriteWeightChange = { vm.setWriteWeight(it) },
                onSyncNow = { vm.syncNow() },
                onRemindersChange = { updated ->
                    val enabling = (updated.morningEnabled && !reminders.morningEnabled) ||
                        (updated.eveningEnabled && !reminders.eveningEnabled)
                    if (enabling) withNotifications { vm.updateReminders(updated) }
                    else vm.updateReminders(updated)
                },
            )
        }
        AppScreen.MAIN -> {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text("BP Sync") },
                        actions = {
                            Box {
                                IconButton(onClick = { showMenu = true }) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "Menü",
                                    )
                                }
                                DropdownMenu(
                                    expanded = showMenu,
                                    onDismissRequest = { showMenu = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Diagramm") },
                                        onClick = {
                                            showMenu = false
                                            screen = AppScreen.CHART
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Arztbericht (PDF)") },
                                        onClick = {
                                            showMenu = false
                                            if (measurements.isEmpty()) {
                                                vm.showMessage("Keine Messungen für den Arztbericht vorhanden")
                                            } else {
                                                showPdfDialog = true
                                            }
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Einstellungen") },
                                        onClick = {
                                            showMenu = false
                                            screen = AppScreen.SETTINGS
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("CSV-Export") },
                                        onClick = {
                                            showMenu = false
                                            exportLauncher.launch("blutdruck_${LocalDate.now()}.csv")
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("CSV-Import") },
                                        onClick = {
                                            showMenu = false
                                            importLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*"))
                                        },
                                    )
                                }
                            }
                        },
                    )
                },
            snackbarHost = { SnackbarHost(snackbar) },
            floatingActionButton = {
                FloatingActionButton(onClick = { showManualDialog = true }) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Messung manuell hinzufügen",
                    )
                }
            },
        ) { padding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .consumeWindowInsets(padding),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 88.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // ---------- Status & Modus ----------
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Blutdruckmessgerät", style = MaterialTheme.typography.titleMedium)
                            if (known.isEmpty()) {
                                Text("Noch kein bekanntes Gerät.")
                                OutlinedButton(onClick = {
                                    withBle { vm.startScan(); showScan = true }
                                }) { Text("Gerät manuell auswählen") }
                            } else {
                                Text(
                                    known.joinToString(", ") { it.name ?: it.address },
                                    style = MaterialTheme.typography.titleSmall,
                                )
                            }
                            Text(ble.status, style = MaterialTheme.typography.bodySmall)
                            ble.batteryPercent?.let { pct ->
                                val low = pct < 20
                                Text(
                                    "Akku Messgerät: $pct %" + if (low) " – Batterie bald wechseln" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (ble.clockStatus.isNotEmpty()) {
                                Text(ble.clockStatus, style = MaterialTheme.typography.bodySmall)
                            }
                            if (serviceEnabled && !notificationsEnabled) {
                                Text(
                                    "Benachrichtigungen sind deaktiviert – Hintergrunddienst-Meldungen werden ausgeblendet.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                OutlinedButton(onClick = { requestNotificationsFromButton() }) {
                                    Text("Benachrichtigungen erlauben")
                                }
                            }
                        }
                    }
                }

                // ---------- Health Connect (nur Statusanzeige) ----------
                item {
                    val syncedTypes = buildList {
                        if (writeBp) add("Blutdruck")
                        if (writePulse) add("Puls")
                        if (writeWeight) add("Gewicht")
                    }
                    val hcSummary = when {
                        hcState == HcState.CHECKING -> "Prüfe …"
                        hcState == HcState.UNAVAILABLE -> "Nicht verfügbar"
                        hcState == HcState.UPDATE_REQUIRED -> "Nicht aktiv (Update in den Einstellungen erforderlich)"
                        syncedTypes.isEmpty() -> "Synchronisation deaktiviert"
                        hcState == HcState.NEEDS_PERMISSION ->
                            "Nicht aktiv – Berechtigungen in den Einstellungen erteilen (${syncedTypes.joinToString(", ")})"
                        else -> "Aktiv: ${syncedTypes.joinToString(", ")}"
                    }
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Health Connect", style = MaterialTheme.typography.titleMedium)
                            Text(hcSummary, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                // ---------- Aktuelle Einordnung (letzte Messung) ----------
                measurements.firstOrNull()?.let { latest ->
                    val assessment = BloodPressureClassifier.assess(
                        latest.systolic,
                        latest.diastolic,
                        userProfile,
                    )
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "Aktuelle Einordnung",
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    BpIndicatorBadge(assessment, fullLabel = true)
                                }
                                Text(
                                    "${latest.systolic}/${latest.diastolic} mmHg" +
                                        (latest.pulse?.let { " · Puls $it" } ?: "") +
                                        " (${formatMillis(latest.measuredAt)})",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                BpScaleBar(assessment.category)
                                Text(assessment.detail, style = MaterialTheme.typography.bodySmall)
                                Text(assessment.targetSummary, style = MaterialTheme.typography.labelSmall)
                                HorizontalDivider()
                                WeightStepperRow(
                                    weightKg = latest.weightKg ?: userProfile.weightKg,
                                    onDecrease = { vm.stepMeasurementWeight(latest, -1) },
                                    onIncrease = { vm.stepMeasurementWeight(latest, +1) },
                                )
                                val latestMed = latest.medication
                                    ?: userProfile.medication.trim().takeIf { it.isNotEmpty() }
                                if (latestMed != null) {
                                    MedicationTakenRow(
                                        medication = latestMed,
                                        taken = latest.medicationTaken,
                                        onTakenChange = { vm.setMeasurementMedicationTaken(latest, it) },
                                    )
                                }
                            }
                        }
                    }
                }

                // ---------- Ältere Messungen (Tabelle zum Prüfen & Übernehmen) ----------
                if (pending.isNotEmpty()) {
                    val selectedCount = pending.count { it.selected }
                    val allSelected = selectedCount == pending.size
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "Ältere Messungen übernehmen (${pending.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    "Tippe auf Datum/Uhrzeit einer Zeile zum Ändern und wähle aus, welche Messungen übernommen werden sollen.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = allSelected,
                                        onCheckedChange = { vm.toggleAllPending(it) },
                                    )
                                    Text(
                                        "Messwert",
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        "Datum & Uhrzeit",
                                        modifier = Modifier.weight(1.3f),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                HorizontalDivider()
                                pending.forEach { item ->
                                    val itemAssessment = BloodPressureClassifier.assess(
                                        item.raw.systolic,
                                        item.raw.diastolic,
                                        userProfile,
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Checkbox(
                                            checked = item.selected,
                                            onCheckedChange = { vm.togglePending(item.key) },
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Box(
                                                    Modifier
                                                        .size(8.dp)
                                                        .clip(CircleShape)
                                                        .background(Color(itemAssessment.category.colorHex)),
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    "${item.raw.systolic}/${item.raw.diastolic}",
                                                    style = MaterialTheme.typography.titleSmall,
                                                )
                                            }
                                            item.raw.pulse?.let {
                                                Text("Puls $it", style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                        Column(
                                            modifier = Modifier
                                                .weight(1.3f)
                                                .clickable { editPending = item }
                                                .padding(vertical = 4.dp),
                                        ) {
                                            Text(
                                                formatMillis(item.measuredAt),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            item.raw.deviceTime?.let {
                                                Text(
                                                    "Gerät: ${it.format(dateTimeFormat)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                )
                                            }
                                        }
                                    }
                                    HorizontalDivider()
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    OutlinedButton(onClick = { vm.shiftAllPending(-DAY) }) { Text("−1 Tag") }
                                    OutlinedButton(onClick = { vm.shiftAllPending(-HOUR) }) { Text("−1 Std") }
                                    OutlinedButton(onClick = { vm.shiftAllPending(HOUR) }) { Text("+1 Std") }
                                    OutlinedButton(onClick = { vm.shiftAllPending(DAY) }) { Text("+1 Tag") }
                                    TextButton(onClick = { vm.setAllPendingToNow() }) { Text("Alle auf jetzt") }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Button(
                                        onClick = { vm.commitPending() },
                                        enabled = selectedCount > 0,
                                    ) { Text("Übernehmen ($selectedCount)") }
                                    OutlinedButton(onClick = { vm.discardPending() }) { Text("Verwerfen") }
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
                val assessment = BloodPressureClassifier.assess(m.systolic, m.diastolic, userProfile)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { editMeasurementId = m.id }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${m.systolic}/${m.diastolic} mmHg" + (m.pulse?.let { " · Puls $it" } ?: ""),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            formatMillis(m.measuredAt) +
                                (m.weightKg?.let { " · ${formatWeight(it)}" } ?: "") +
                                if (m.medicationTaken) " · Med. ✓" else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        m.note?.let { n ->
                            Text(n, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        BpIndicatorBadge(assessment, fullLabel = false)
                        Text(
                            if (m.syncedToHc) "✓ HC" else "· offen",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
                HorizontalDivider()
            }
        }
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

    if (showPdfDialog) {
        PdfReportDialog(
            initialName = userProfile.name,
            onSave = { days, name ->
                if (name != userProfile.name) vm.setName(name)
                pendingPdfDays = days
                showPdfDialog = false
                pdfLauncher.launch("blutdruck_arztbericht_${LocalDate.now()}.pdf")
            },
            onShare = { days, name ->
                if (name != userProfile.name) vm.setName(name)
                showPdfDialog = false
                vm.sharePdfReport(days) { uri ->
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "application/pdf"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, "Blutdruck-Arztbericht")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(share, "Arztbericht teilen"))
                }
            },
            onDismiss = { showPdfDialog = false },
        )
    }

    if (showManualDialog) {
        ManualMeasurementDialog(
            defaultWeightKg = userProfile.weightKg,
            medication = userProfile.medication.trim().takeIf { it.isNotEmpty() },
            onConfirm = { sys, dia, pulse, at, weight, medTaken, note ->
                vm.addManualMeasurement(sys, dia, pulse, at, weight, medTaken, note)
                showManualDialog = false
            },
            onDismiss = { showManualDialog = false },
        )
    }

    editMeasurementId?.let { id -> measurements.firstOrNull { it.id == id } }?.let { m ->
        val assessment = BloodPressureClassifier.assess(m.systolic, m.diastolic, userProfile)
        var noteInput by remember(m.id) { mutableStateOf(m.note.orEmpty()) }
        AlertDialog(
            onDismissRequest = {
                if (noteInput != m.note.orEmpty()) vm.updateNote(m, noteInput)
                editMeasurementId = null
            },
            title = { Text("${m.systolic}/${m.diastolic} mmHg") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        "Puls: " + (m.pulse?.let { "$it bpm" } ?: "–") +
                            if (m.irregularPulse) " (unregelmäßig)" else "",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    BpIndicatorBadge(assessment, fullLabel = true)
                    BpScaleBar(assessment.category)
                    Text(assessment.detail, style = MaterialTheme.typography.bodySmall)
                    Text(assessment.targetSummary, style = MaterialTheme.typography.labelSmall)
                    HorizontalDivider()
                    WeightStepperRow(
                        weightKg = m.weightKg ?: userProfile.weightKg,
                        onDecrease = { vm.stepMeasurementWeight(m, -1) },
                        onIncrease = { vm.stepMeasurementWeight(m, +1) },
                    )
                    val detailMed = m.medication ?: userProfile.medication.trim().takeIf { it.isNotEmpty() }
                    if (detailMed != null) {
                        MedicationTakenRow(
                            medication = detailMed,
                            taken = m.medicationTaken,
                            onTakenChange = { vm.setMeasurementMedicationTaken(m, it) },
                        )
                    }
                    OutlinedTextField(
                        value = noteInput,
                        onValueChange = { noteInput = it },
                        label = { Text("Notiz") },
                        placeholder = { Text("z. B. nach Sport, linker Arm") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    HorizontalDivider()
                    Text(formatMillis(m.measuredAt))
                    Text("Quelle: ${m.source}", style = MaterialTheme.typography.bodySmall)
                    m.deviceTime?.let {
                        Text("Gerätezeit: ${formatMillis(it)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { deleteMeasurement = m; editMeasurementId = null }) { Text("Löschen") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        if (noteInput != m.note.orEmpty()) vm.updateNote(m, noteInput)
                        editMeasurementId = null
                    }) { Text("Schließen") }
                    TextButton(onClick = {
                        if (noteInput != m.note.orEmpty()) vm.updateNote(m, noteInput)
                        val target = m
                        editMeasurementId = null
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

@Composable
private fun BpIndicatorBadge(assessment: BpAssessment, fullLabel: Boolean) {
    val color = Color(assessment.category.colorHex)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = if (fullLabel) assessment.category.label else assessment.category.shortLabel,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = color,
        )
    }
}

@Composable
private fun BpScaleBar(active: BpCategory) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BpCategory.entries.forEach { cat ->
            val isSelected = cat == active
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(if (isSelected) 10.dp else 5.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(cat.colorHex).copy(alpha = if (isSelected) 1f else 0.25f)),
            )
        }
    }
}

private fun formatWeight(weightKg: Float): String =
    String.format(Locale.GERMANY, "%.1f kg", weightKg)

@Composable
private fun WeightStepperRow(
    weightKg: Float?,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text("Gewicht", style = MaterialTheme.typography.labelMedium)
            Text(
                weightKg?.let(::formatWeight) ?: "Nicht gesetzt",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        OutlinedButton(
            onClick = onDecrease,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        ) { Text("−0,1") }
        OutlinedButton(
            onClick = onIncrease,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        ) { Text("+0,1") }
    }
}

@Composable
private fun MedicationTakenRow(
    medication: String,
    taken: Boolean,
    onTakenChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onTakenChange(!taken) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = taken,
            onCheckedChange = onTakenChange,
        )
        Column(Modifier.weight(1f)) {
            Text("Medikament eingenommen", style = MaterialTheme.typography.bodyMedium)
            Text(medication, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }.onFailure {
        openAppDetailsSettings(context)
    }
}

private fun isBatteryOptimizationIgnored(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java)
        ?.isIgnoringBatteryOptimizations(context.packageName) == true

private fun openBatterySettings(context: Context) {
    val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }.onFailure {
        openAppDetailsSettings(context)
    }
}

private fun openAppDetailsSettings(context: Context) {
    val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        .setData(Uri.fromParts("package", context.packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(fallback)
}
