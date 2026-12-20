package de.herzchronik.ui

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
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.herzchronik.R
import de.herzchronik.data.AppLocale
import de.herzchronik.data.BloodPressureClassifier
import de.herzchronik.data.BpAssessment
import de.herzchronik.data.BpCategory
import de.herzchronik.data.Measurement
import de.herzchronik.sync.Notifications
import de.herzchronik.sync.PendingItem
import de.herzchronik.sync.ReminderSettings
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR
private const val PREF_HIDE_DISCLAIMER = "hide_medical_disclaimer"

private val dayHeaderFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
private val timeOnlyFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

private enum class AppScreen { MAIN, CHART, SETTINGS, README, PRIVACY, IMPRINT, LICENSE }

@Immutable
private sealed interface FeedItem {
    val key: Any
    val contentType: String

    @Immutable
    data class DayHeader(
        val date: LocalDate,
        val isToday: Boolean,
        val isYesterday: Boolean,
        val formattedDate: String,
    ) : FeedItem {
        override val key: String = "day_$date"
        override val contentType: String = "day_header"
    }

    @Immutable
    data class MeasurementRow(
        val id: Long,
        val bpText: String,
        val pulse: Int?,
        val timeAndWeight: String,
        val medicationTaken: Boolean,
        val note: String?,
        val syncedToHc: Boolean,
        val category: BpCategory,
        val accentColor: Color,
    ) : FeedItem {
        override val key: Long = id
        override val contentType: String = "measurement"
    }
}

private val blePermissions: Array<String> =
    if (Build.VERSION.SDK_INT >= 31) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MainScreen(
    vm: MainViewModel,
    openSettingsNonce: Int = 0,
    openPrivacyNonce: Int = 0,
) {
    val context = LocalContext.current
    val locale = AppLocale.activeLocale(context)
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
    val themeMode by vm.themeMode.collectAsStateWithLifecycle()
    val autoEnabled by vm.autoEnabled.collectAsStateWithLifecycle()
    val clockSync by vm.clockSync.collectAsStateWithLifecycle()
    val userProfile by vm.userProfile.collectAsStateWithLifecycle()
    val autoBackup by vm.autoBackupState.collectAsStateWithLifecycle()
    var currentLanguage by remember { mutableStateOf(AppLocale.current(context)) }
    var showMenu by remember { mutableStateOf(false) }
    var screen by remember { mutableStateOf(AppScreen.MAIN) }
    LaunchedEffect(openSettingsNonce) {
        if (openSettingsNonce > 0) screen = AppScreen.SETTINGS
    }
    LaunchedEffect(openPrivacyNonce) {
        if (openPrivacyNonce > 0) screen = AppScreen.PRIVACY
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
    var showRemindersDialog by remember { mutableStateOf(false) }
    var showBackupExportDialog by remember { mutableStateOf(false) }
    var pendingBackupPassword by remember { mutableStateOf<String?>(null) }
    var pendingBackupRestore by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var showDisclaimer by rememberSaveable {
        mutableStateOf(
            !context.getSharedPreferences("herzchronik", Context.MODE_PRIVATE)
                .getBoolean(PREF_HIDE_DISCLAIMER, false),
        )
    }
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
        else vm.showMessage(context.getString(R.string.msg_ble_permission_denied))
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
            else vm.showMessage(context.getString(R.string.msg_notif_permission_denied))
        } else {
            vm.showMessage(context.getString(R.string.msg_notif_permission_denied))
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

    LifecycleResumeEffect(Unit) {
        notificationsEnabled = Notifications.canPost(context)
        batteryOptimizationIgnored = isBatteryOptimizationIgnored(context)
        currentLanguage = AppLocale.current(context)
        withBle { vm.onForeground() }
        onPauseOrDispose { vm.onBackground() }
    }

    val hcLauncher = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract(),
    ) { vm.onHcPermissionResult() }

    val hcImportLauncher = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract(),
    ) { vm.onHcImportPermissionResult() }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri -> uri?.let { vm.exportCsv(it) } }

    val backupExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val pw = pendingBackupPassword
        pendingBackupPassword = null
        uri?.let { vm.exportBackup(it, pw) }
    }

    val backupRestoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri?.let {
            vm.inspectBackupFile(it) { content, isEncrypted ->
                pendingBackupRestore = content to isEncrypted
            }
        }
    }

    val autoBackupFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri -> uri?.let { vm.setAutoBackupFolder(it) } }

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

    fun updateRemindersWithPermission(updated: ReminderSettings) {
        val enabling = (updated.morningEnabled && !reminders.morningEnabled) ||
            (updated.eveningEnabled && !reminders.eveningEnabled)
        if (enabling) withNotifications { vm.updateReminders(updated) }
        else vm.updateReminders(updated)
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
        AppScreen.README -> {
            DocViewerScreen(
                docType = DocType.README,
                onBack = { screen = AppScreen.MAIN },
            )
        }
        AppScreen.PRIVACY -> {
            DocViewerScreen(
                docType = DocType.PRIVACY,
                onBack = { screen = AppScreen.MAIN },
            )
        }
        AppScreen.IMPRINT -> {
            DocViewerScreen(
                docType = DocType.IMPRINT,
                onBack = { screen = AppScreen.MAIN },
            )
        }
        AppScreen.LICENSE -> {
            DocViewerScreen(
                docType = DocType.LICENSE,
                onBack = { screen = AppScreen.MAIN },
            )
        }
        AppScreen.SETTINGS -> {
            SettingsScreen(
                currentLanguage = currentLanguage,
                themeMode = themeMode,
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
                autoBackup = autoBackup,
                snackbar = snackbar,
                onBack = { screen = AppScreen.MAIN },
                onLanguageChange = { lang ->
                    currentLanguage = lang
                    vm.onLanguageChanged(lang, context.findActivity())
                },
                onThemeModeChange = { vm.setThemeMode(it) },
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
                onImportFromHc = {
                    vm.importFromHealthConnect { perms -> hcImportLauncher.launch(perms) }
                },
                onRemindersChange = ::updateRemindersWithPermission,
                onExportBackup = { showBackupExportDialog = true },
                onRestoreBackup = {
                    backupRestoreLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
                onChooseAutoBackupFolder = { autoBackupFolderLauncher.launch(null) },
                onAutoBackupEnabledChange = { vm.setAutoBackupEnabled(it) },
                onClearAutoBackupFolder = { vm.clearAutoBackupFolder() },
                onAutoBackupPasswordChange = { vm.setAutoBackupPassword(it) },
                onRunAutoBackupNow = { vm.runAutoBackupNow() },
            )
        }
        AppScreen.MAIN -> {
            val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val feedItems = remember(measurements, userProfile, locale, today) {
                val yesterday = today.minusDays(1)
                val result = ArrayList<FeedItem>(measurements.size + 16)
                var currentDate: LocalDate? = null
                for (m in measurements) {
                    val zdt = Instant.ofEpochMilli(m.measuredAt).atZone(zone)
                    val date = zdt.toLocalDate()
                    if (date != currentDate) {
                        currentDate = date
                        result += FeedItem.DayHeader(
                            date = date,
                            isToday = date == today,
                            isYesterday = date == yesterday,
                            formattedDate = date.format(dayHeaderFmt),
                        )
                    }
                    val category = BloodPressureClassifier.assess(m.systolic, m.diastolic, userProfile).category
                    val timeStr = zdt.format(timeOnlyFmt)
                    val timeAndWeight = m.weightKg?.let { "$timeStr · ${formatWeight(it, locale)}" } ?: timeStr
                    result += FeedItem.MeasurementRow(
                        id = m.id,
                        bpText = "${m.systolic}/${m.diastolic}",
                        pulse = m.pulse,
                        timeAndWeight = timeAndWeight,
                        medicationTaken = m.medicationTaken,
                        note = m.note,
                        syncedToHc = m.syncedToHc,
                        category = category,
                        accentColor = Color(category.colorHex),
                    )
                }
                result
            }
            val cardColors = LocalHerzChronikCardColors.current
            val listCardBorder = remember(cardColors.listCardBorder) {
                cardColors.listCardBorder?.let { BorderStroke(1.dp, it) }
            }
            val onSelectMeasurement: (Long) -> Unit = remember { { id -> editMeasurementId = id } }
            val hasActiveReminder = reminders.morningEnabled || reminders.eveningEnabled

            Scaffold(
                modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                stringResource(R.string.app_name),
                                fontWeight = FontWeight.SemiBold,
                            )
                        },
                        scrollBehavior = scrollBehavior,
                        actions = {
                            IconButton(onClick = { showRemindersDialog = true }) {
                                Box {
                                    Icon(
                                        imageVector = Icons.Default.Notifications,
                                        contentDescription = stringResource(R.string.settings_reminders_title),
                                        tint = if (hasActiveReminder) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                    if (hasActiveReminder) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary),
                                        )
                                    }
                                }
                            }
                            IconButton(onClick = { screen = AppScreen.CHART }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_chart),
                                    contentDescription = stringResource(R.string.menu_chart),
                                )
                            }
                            Box {
                                IconButton(onClick = { showMenu = true }) {
                                    Icon(
                                        imageVector = Icons.Default.Menu,
                                        contentDescription = stringResource(R.string.common_menu),
                                    )
                                }
                                DropdownMenu(
                                    expanded = showMenu,
                                    onDismissRequest = { showMenu = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.menu_settings)) },
                                        onClick = {
                                            showMenu = false
                                            screen = AppScreen.SETTINGS
                                        },
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.menu_pdf_report)) },
                                        onClick = {
                                            showMenu = false
                                            if (measurements.isEmpty()) {
                                                vm.showMessage(context.getString(R.string.msg_pdf_no_data))
                                            } else {
                                                showPdfDialog = true
                                            }
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.menu_backup_export)) },
                                        onClick = {
                                            showMenu = false
                                            showBackupExportDialog = true
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.menu_backup_restore)) },
                                        onClick = {
                                            showMenu = false
                                            backupRestoreLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.menu_csv_export)) },
                                        onClick = {
                                            showMenu = false
                                            exportLauncher.launch("blutdruck_${LocalDate.now()}.csv")
                                        },
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.menu_readme)) },
                                        onClick = {
                                            showMenu = false
                                            screen = AppScreen.README
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.menu_privacy)) },
                                        onClick = {
                                            showMenu = false
                                            screen = AppScreen.PRIVACY
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.menu_imprint)) },
                                        onClick = {
                                            showMenu = false
                                            screen = AppScreen.IMPRINT
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.menu_license)) },
                                        onClick = {
                                            showMenu = false
                                            screen = AppScreen.LICENSE
                                        },
                                    )
                                }
                            }
                        },
                    )
                },
                snackbarHost = { SnackbarHost(snackbar) },
                floatingActionButton = {
                    FloatingActionButton(
                        onClick = { showManualDialog = true },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = stringResource(R.string.main_fab_add_manual),
                        )
                    }
                },
            ) { padding ->
                val listState = rememberLazyListState()
                val hasHero = measurements.isNotEmpty()
                var hadHero by remember { mutableStateOf(hasHero) }
                LaunchedEffect(hasHero) {
                    if (hasHero && !hadHero) {
                        listState.scrollToItem(0)
                    }
                    hadHero = hasHero
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .consumeWindowInsets(padding),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = padding.calculateTopPadding() + 8.dp,
                        bottom = padding.calculateBottomPadding() + 88.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // ---------- Hero-Karte: Neueste Messung ----------
                    measurements.firstOrNull()?.let { latest ->
                        val assessment = BloodPressureClassifier.assess(
                            latest.systolic,
                            latest.diastolic,
                            userProfile,
                        )
                        item(key = "hero_latest", contentType = "hero_latest") {
                            val cardColors = LocalHerzChronikCardColors.current
                            val heroBg = cardColors.heroContainer
                            val heroBorder = cardColors.heroBorder
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                color = heroBg,
                                border = heroBorder?.let { BorderStroke(1.dp, it) },
                            ) {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                stringResource(R.string.main_current_assessment),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                letterSpacing = 0.2.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Text(
                                                formatMillis(latest.measuredAt),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        BpIndicatorPill(assessment, fullLabel = true)
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.Bottom,
                                    ) {
                                        Text(
                                            "${latest.systolic}",
                                            style = MaterialTheme.typography.displayMedium.copy(
                                                fontFeatureSettings = "tnum",
                                            ),
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            " / ",
                                            style = MaterialTheme.typography.headlineMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(bottom = 4.dp),
                                        )
                                        Text(
                                            "${latest.diastolic}",
                                            style = MaterialTheme.typography.displayMedium.copy(
                                                fontFeatureSettings = "tnum",
                                            ),
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            "mmHg",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(bottom = 8.dp),
                                        )
                                        Spacer(Modifier.weight(1f))
                                        latest.pulse?.let { p ->
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                                                border = heroBorder?.let { BorderStroke(1.dp, it.copy(alpha = 0.8f)) },
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Favorite,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.secondary,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                    Spacer(Modifier.width(4.dp))
                                                    Text(
                                                        "$p bpm",
                                                        style = MaterialTheme.typography.labelLarge,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    BpScaleBar(assessment.category)

                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            BloodPressureClassifier.localizedDetail(context, assessment, userProfile),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            BloodPressureClassifier.localizedTargetSummary(context, userProfile),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }

                                    HorizontalDivider(
                                        color = (heroBorder ?: MaterialTheme.colorScheme.outlineVariant).copy(alpha = 0.45f),
                                    )
                                    WeightStepperRow(
                                        weightKg = latest.weightKg ?: userProfile.weightKg,
                                        locale = locale,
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

                    // ---------- Kompakte Status-Karte (Gerät + Health Connect) ----------
                    item(key = "status_strip", contentType = "status_strip") {
                        val syncedTypes = buildList {
                            if (writeBp) add(stringResource(R.string.main_hc_type_bp))
                            if (writePulse) add(stringResource(R.string.main_hc_type_pulse))
                            if (writeWeight) add(stringResource(R.string.main_hc_type_weight))
                        }
                        val hcSummary = when {
                            hcState == HcState.CHECKING -> stringResource(R.string.common_checking)
                            hcState == HcState.UNAVAILABLE -> stringResource(R.string.main_hc_unavailable)
                            hcState == HcState.UPDATE_REQUIRED -> stringResource(R.string.main_hc_update_required)
                            syncedTypes.isEmpty() -> stringResource(R.string.main_hc_disabled)
                            hcState == HcState.NEEDS_PERMISSION ->
                                stringResource(R.string.main_hc_needs_permission, syncedTypes.joinToString(", "))
                            else -> stringResource(R.string.main_hc_active, syncedTypes.joinToString(", "))
                        }
                        val hcDotColor = when {
                            hcState == HcState.READY && syncedTypes.isNotEmpty() -> Color(0xFF2E7D32)
                            hcState == HcState.NEEDS_PERMISSION && syncedTypes.isNotEmpty() -> Color(0xFFF9A825)
                            else -> MaterialTheme.colorScheme.outline
                        }

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (ble.connected) Color(0xFF2E7D32)
                                                else if (ble.scanning) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.outline,
                                            ),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        if (known.isEmpty()) stringResource(R.string.main_device_title)
                                        else known.joinToString(", ") { it.name ?: it.address },
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    ble.batteryPercent?.let { pct ->
                                        val low = pct < 20
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = if (low) MaterialTheme.colorScheme.errorContainer
                                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        ) {
                                            Text(
                                                "$pct %",
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (low) MaterialTheme.colorScheme.onErrorContainer
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                Text(
                                    ble.status,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (known.isEmpty()) {
                                    OutlinedButton(onClick = { withBle { vm.startScan(); showScan = true } }) {
                                        Text(stringResource(R.string.main_select_device_manual))
                                    }
                                }
                                ble.batteryPercent?.takeIf { it < 20 }?.let { pct ->
                                    Text(
                                        stringResource(R.string.main_battery_level, pct) +
                                            stringResource(R.string.main_battery_low_suffix),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                                if (ble.clockStatus.isNotEmpty()) {
                                    Text(
                                        ble.clockStatus,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (serviceEnabled && !notificationsEnabled) {
                                    Text(
                                        stringResource(R.string.main_notif_disabled_short),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                    OutlinedButton(onClick = { requestNotificationsFromButton() }) {
                                        Text(stringResource(R.string.main_allow_notifications))
                                    }
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(hcDotColor),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "${stringResource(R.string.main_hc_title)} · $hcSummary",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    // ---------- Ältere Messungen (Tabelle zum Prüfen & Übernehmen) ----------
                    if (pending.isNotEmpty()) {
                        val selectedCount = pending.count { it.selected }
                        val allSelected = selectedCount == pending.size
                        item(key = "pending_table", contentType = "pending_table") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                            ) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        stringResource(R.string.main_older_title, pending.size),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        stringResource(R.string.main_older_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                                            stringResource(R.string.main_older_col_value),
                                            modifier = Modifier.weight(1f),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            stringResource(R.string.main_older_col_datetime),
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
                                                    Text(
                                                        stringResource(R.string.main_older_pulse_sub, it),
                                                        style = MaterialTheme.typography.bodySmall,
                                                    )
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
                                                        stringResource(R.string.main_older_device_time, it.format(dateTimeFormat)),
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
                                        OutlinedButton(onClick = { vm.shiftAllPending(-DAY) }) {
                                            Text(stringResource(R.string.main_shift_minus_day))
                                        }
                                        OutlinedButton(onClick = { vm.shiftAllPending(-HOUR) }) {
                                            Text(stringResource(R.string.main_shift_minus_hour))
                                        }
                                        OutlinedButton(onClick = { vm.shiftAllPending(HOUR) }) {
                                            Text(stringResource(R.string.main_shift_plus_hour))
                                        }
                                        OutlinedButton(onClick = { vm.shiftAllPending(DAY) }) {
                                            Text(stringResource(R.string.main_shift_plus_day))
                                        }
                                        TextButton(onClick = { vm.setAllPendingToNow() }) {
                                            Text(stringResource(R.string.main_shift_all_now))
                                        }
                                    }
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Button(
                                            onClick = { vm.commitPending() },
                                            enabled = selectedCount > 0,
                                        ) { Text(stringResource(R.string.main_import_selected, selectedCount)) }
                                        OutlinedButton(onClick = { vm.discardPending() }) {
                                            Text(stringResource(R.string.common_discard))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // ---------- Gespeicherte Messungen (gruppiert nach Tagen) ----------
                    item(key = "saved_header", contentType = "saved_header") {
                        Text(
                            stringResource(R.string.main_saved_measurements, measurements.size),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }

                    if (feedItems.isEmpty()) {
                        item(key = "empty_measurements", contentType = "empty") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                            ) {
                                Text(
                                    stringResource(R.string.main_no_measurements_yet),
                                    modifier = Modifier.padding(16.dp),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        items(
                            items = feedItems,
                            key = { it.key },
                            contentType = { it.contentType },
                        ) { entry ->
                            when (entry) {
                                is FeedItem.DayHeader -> {
                                    val dayLabel = when {
                                        entry.isToday -> stringResource(R.string.main_day_today)
                                        entry.isYesterday -> stringResource(R.string.main_day_yesterday)
                                        else -> entry.formattedDate
                                    }
                                    Text(
                                        dayLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 4.dp, start = 2.dp),
                                    )
                                }
                                is FeedItem.MeasurementRow -> {
                                    MeasurementRowCard(
                                        item = entry,
                                        containerColor = cardColors.listCardContainer,
                                        border = listCardBorder,
                                        onSelect = onSelectMeasurement,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ---------- Dialoge ----------
    if (showBackupExportDialog) {
        BackupExportDialog(
            onConfirm = { password ->
                showBackupExportDialog = false
                pendingBackupPassword = password
                val suffix = if (password.isNullOrEmpty()) "json" else "enc.json"
                backupExportLauncher.launch("herzchronik-backup-${LocalDate.now()}.$suffix")
            },
            onDismiss = { showBackupExportDialog = false },
        )
    }

    pendingBackupRestore?.let { (content, isEncrypted) ->
        BackupRestoreDialog(
            isEncrypted = isEncrypted,
            onConfirm = { password, restoreSettings ->
                vm.restoreBackupContent(content, password, restoreSettings) { success ->
                    if (success) pendingBackupRestore = null
                }
            },
            onDismiss = { pendingBackupRestore = null },
        )
    }

    if (showDisclaimer && screen != AppScreen.PRIVACY) {
        var dontShowAgain by rememberSaveable { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { },
            icon = {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            title = { Text(stringResource(R.string.dialog_disclaimer_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.dialog_disclaimer_body),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { dontShowAgain = !dontShowAgain },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = dontShowAgain,
                            onCheckedChange = { dontShowAgain = it },
                        )
                        Text(
                            text = stringResource(R.string.dialog_disclaimer_dont_show),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (dontShowAgain) {
                            context.getSharedPreferences("herzchronik", Context.MODE_PRIVATE)
                                .edit()
                                .putBoolean(PREF_HIDE_DISCLAIMER, true)
                                .apply()
                        }
                        showDisclaimer = false
                    },
                ) {
                    Text(stringResource(R.string.dialog_disclaimer_confirm))
                }
            },
        )
    }

    pendingNew?.let { d ->
        AlertDialog(
            onDismissRequest = { },
            title = { Text(stringResource(R.string.dialog_new_device_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.dialog_new_device_body,
                        d.name ?: stringResource(R.string.common_unknown),
                        d.address,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.answerNewDevice(true) }) { Text(stringResource(R.string.common_add)) }
            },
            dismissButton = {
                TextButton(onClick = { vm.answerNewDevice(false) }) { Text(stringResource(R.string.common_ignore)) }
            },
        )
    }

    if (showRemindersDialog) {
        RemindersDialog(
            reminders = reminders,
            notificationsEnabled = notificationsEnabled,
            onRemindersChange = ::updateRemindersWithPermission,
            onRequestNotifications = { requestNotificationsFromButton() },
            onDismiss = { showRemindersDialog = false },
        )
    }

    if (showScan) {
        AlertDialog(
            onDismissRequest = { vm.stopScan(); showScan = false },
            title = {
                Text(stringResource(if (ble.scanning) R.string.dialog_scan_running else R.string.dialog_scan_select))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (ble.found.isEmpty()) {
                        Text(stringResource(R.string.dialog_scan_empty), style = MaterialTheme.typography.bodySmall)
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
                            Text(
                                d.name ?: stringResource(R.string.common_unknown),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                d.address + if (d.bonded) stringResource(R.string.dialog_scan_bonded_suffix) else "",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        HorizontalDivider()
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { withBle { vm.startScan() } }) { Text(stringResource(R.string.dialog_scan_retry)) }
            },
            dismissButton = {
                TextButton(onClick = { vm.stopScan(); showScan = false }) { Text(stringResource(R.string.common_close)) }
            },
        )
    }

    editPending?.let { item ->
        DateTimeDialog(
            title = stringResource(R.string.dialog_datetime_title),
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
                        putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.dialog_pdf_share_subject))
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(
                        Intent.createChooser(share, context.getString(R.string.dialog_pdf_share_chooser)),
                    )
                }
            },
            onDismiss = { showPdfDialog = false },
        )
    }

    if (showManualDialog) {
        ManualMeasurementDialog(
            defaultWeightKg = userProfile.weightKg,
            medication = userProfile.medication.trim().takeIf { it.isNotEmpty() },
            defaultMedicationTaken = userProfile.medicationTakenDefault,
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
        val pulseVal = m.pulse?.let { stringResource(R.string.dialog_detail_pulse_bpm, it) } ?: "–"
        AlertDialog(
            onDismissRequest = {
                if (noteInput != m.note.orEmpty()) vm.updateNote(m, noteInput)
                editMeasurementId = null
            },
            title = { Text("${m.systolic}/${m.diastolic} mmHg") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(R.string.dialog_detail_pulse, pulseVal) +
                            if (m.irregularPulse) stringResource(R.string.dialog_detail_irregular_suffix) else "",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    BpIndicatorPill(assessment, fullLabel = true)
                    BpScaleBar(assessment.category)
                    Text(
                        BloodPressureClassifier.localizedDetail(context, assessment, userProfile),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        BloodPressureClassifier.localizedTargetSummary(context, userProfile),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    HorizontalDivider()
                    WeightStepperRow(
                        weightKg = m.weightKg ?: userProfile.weightKg,
                        locale = locale,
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
                        label = { Text(stringResource(R.string.dialog_detail_note_label)) },
                        placeholder = { Text(stringResource(R.string.dialog_detail_note_placeholder)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    HorizontalDivider()
                    Text(formatMillis(m.measuredAt))
                    Text(stringResource(R.string.dialog_detail_source, m.source), style = MaterialTheme.typography.bodySmall)
                    m.deviceTime?.let {
                        Text(
                            stringResource(R.string.dialog_detail_device_time, formatMillis(it)),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { deleteMeasurement = m; editMeasurementId = null }) {
                    Text(stringResource(R.string.common_delete))
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        if (noteInput != m.note.orEmpty()) vm.updateNote(m, noteInput)
                        editMeasurementId = null
                    }) { Text(stringResource(R.string.common_close)) }
                    TextButton(onClick = {
                        if (noteInput != m.note.orEmpty()) vm.updateNote(m, noteInput)
                        val target = m
                        editMeasurementId = null
                        timeEditTarget = target
                    }) { Text(stringResource(R.string.dialog_detail_edit_time)) }
                }
            },
        )
    }

    timeEditTarget?.let { m ->
        DateTimeDialog(
            title = stringResource(R.string.dialog_datetime_edit_title),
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
            title = { Text(stringResource(R.string.dialog_delete_title)) },
            text = {
                Text(stringResource(R.string.dialog_delete_body, m.systolic, m.diastolic, formatMillis(m.measuredAt)))
            },
            confirmButton = {
                TextButton(onClick = { vm.delete(m); deleteMeasurement = null }) {
                    Text(stringResource(R.string.common_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteMeasurement = null }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}

@Composable
private fun MeasurementRowCard(
    item: FeedItem.MeasurementRow,
    containerColor: Color,
    border: BorderStroke?,
    onSelect: (Long) -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelect(item.id) },
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = border,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRect(
                        color = item.accentColor,
                        size = Size(5.dp.toPx(), size.height),
                    )
                }
                .padding(start = 17.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        item.bpText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "mmHg",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    item.pulse?.let { p ->
                        Text(
                            stringResource(R.string.main_pulse_inline, p),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    if (item.medicationTaken) {
                        item.timeAndWeight + stringResource(R.string.main_med_taken_short)
                    } else {
                        item.timeAndWeight
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                item.note?.let { n ->
                    Text(
                        n,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BpCategoryPill(item.category, fullLabel = false)
                Text(
                    stringResource(if (item.syncedToHc) R.string.main_synced_hc else R.string.main_pending_hc),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun BpIndicatorPill(assessment: BpAssessment, fullLabel: Boolean = true) {
    BpCategoryPill(assessment.category, fullLabel)
}

@Composable
private fun BpCategoryPill(category: BpCategory, fullLabel: Boolean) {
    val color = Color(category.colorHex)
    Surface(
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.30f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(
                    if (fullLabel) category.labelRes else category.shortLabelRes,
                ),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = color,
            )
        }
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
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color(cat.colorHex).copy(alpha = if (isSelected) 1f else 0.22f)),
            )
        }
    }
}

private fun formatWeight(weightKg: Float, locale: Locale): String =
    String.format(locale, "%.1f kg", weightKg)

@Composable
private fun WeightStepperRow(
    weightKg: Float?,
    locale: Locale,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.main_weight_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                weightKg?.let { formatWeight(it, locale) } ?: stringResource(R.string.common_not_set),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        OutlinedButton(
            onClick = onDecrease,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        ) { Text(stringResource(R.string.main_weight_minus)) }
        OutlinedButton(
            onClick = onIncrease,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        ) { Text(stringResource(R.string.main_weight_plus)) }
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
            Text(stringResource(R.string.main_med_taken_checkbox), style = MaterialTheme.typography.bodyMedium)
            Text(
                medication,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
