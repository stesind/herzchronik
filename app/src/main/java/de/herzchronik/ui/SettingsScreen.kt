package de.herzchronik.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.herzchronik.R
import de.herzchronik.ble.BleUiState
import de.herzchronik.ble.FoundDevice
import de.herzchronik.data.AppLanguage
import de.herzchronik.data.AppLocale
import de.herzchronik.data.AutoBackupState
import de.herzchronik.data.BloodPressureClassifier
import de.herzchronik.data.Gender
import de.herzchronik.data.UserProfile
import de.herzchronik.sync.ReminderSettings
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val birthDateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
private val backupTimeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    currentLanguage: AppLanguage,
    themeMode: AppThemeMode,
    userProfile: UserProfile,
    known: List<FoundDevice>,
    ble: BleUiState,
    autoEnabled: Boolean,
    serviceEnabled: Boolean,
    notificationsEnabled: Boolean,
    batteryOptimizationIgnored: Boolean,
    clockSync: Boolean,
    hcState: HcState,
    writeBp: Boolean,
    writePulse: Boolean,
    writeWeight: Boolean,
    reminders: ReminderSettings,
    autoBackup: AutoBackupState,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onNameChange: (String) -> Unit,
    onBirthDateChange: (LocalDate?) -> Unit,
    onGenderChange: (Gender) -> Unit,
    onWeightChange: (Float?) -> Unit,
    onMedicationChange: (String) -> Unit,
    onAutoEnabledChange: (Boolean) -> Unit,
    onServiceEnabledChange: (Boolean) -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onClockSyncChange: (Boolean) -> Unit,
    onRemoveKnownDevice: (String) -> Unit,
    onManualScan: () -> Unit,
    onOpenHcPlayStore: () -> Unit,
    onRequestHcPermissions: () -> Unit,
    onWriteBpChange: (Boolean) -> Unit,
    onWritePulseChange: (Boolean) -> Unit,
    onWriteWeightChange: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onImportFromHc: () -> Unit,
    onRemindersChange: (ReminderSettings) -> Unit,
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onChooseAutoBackupFolder: () -> Unit,
    onAutoBackupEnabledChange: (Boolean) -> Unit,
    onClearAutoBackupFolder: () -> Unit,
    onAutoBackupPasswordChange: (String?) -> Unit,
    onRunAutoBackupNow: () -> Unit,
) {
    val context = LocalContext.current
    val locale = AppLocale.activeLocale(context)
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var showInfo by remember { mutableStateOf(false) }
    var showBirthDatePicker by remember { mutableStateOf(false) }
    var editingMorningReminder by remember { mutableStateOf<Boolean?>(null) }
    var showAutoBackupPwDialog by remember { mutableStateOf(false) }
    var weightText by remember(userProfile.weightKg, locale) {
        mutableStateOf(
            userProfile.weightKg?.let { w ->
                if (w % 1f == 0f) w.toInt().toString()
                else String.format(locale, "%.1f", w)
            }.orEmpty(),
        )
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title), fontWeight = FontWeight.SemiBold) },
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back),
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(padding),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ---------- Darstellung (Theme + Sprache) ----------
            item {
                SettingsSectionCard(
                    title = stringResource(R.string.settings_appearance_title),
                    icon = Icons.Default.Settings,
                ) {
                    Text(stringResource(R.string.settings_theme_title), style = MaterialTheme.typography.labelLarge)
                    val supportsDynamic = AppThemeMode.supportsDynamicColor()
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AppThemeMode.entries.forEach { mode ->
                            val enabled = mode != AppThemeMode.DYNAMIC || supportsDynamic
                            FilterChip(
                                selected = themeMode == mode,
                                enabled = enabled,
                                onClick = { onThemeModeChange(mode) },
                                label = { Text(stringResource(mode.labelRes)) },
                            )
                        }
                    }
                    if (!supportsDynamic) {
                        Text(
                            stringResource(R.string.settings_theme_dynamic_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    Text(stringResource(R.string.settings_language_title), style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val langOptions = listOf(
                            AppLanguage.SYSTEM to R.string.settings_language_system,
                            AppLanguage.GERMAN to R.string.settings_language_de,
                            AppLanguage.ENGLISH to R.string.settings_language_en,
                        )
                        langOptions.forEach { (lang, labelRes) ->
                            FilterChip(
                                selected = currentLanguage == lang,
                                onClick = { onLanguageChange(lang) },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }
                }
            }

            // ---------- Persönliche Daten ----------
            item {
                val age = userProfile.ageYears()
                val birthFormatted = userProfile.birthDate?.let { d ->
                    d.format(birthDateFormat) + if (age != null) stringResource(R.string.settings_profile_age_suffix, age) else ""
                } ?: stringResource(R.string.common_not_specified)
                SettingsSectionCard(
                    title = stringResource(R.string.settings_profile_title),
                    icon = Icons.Default.Person,
                ) {
                    OutlinedTextField(
                        value = userProfile.name,
                        onValueChange = onNameChange,
                        label = { Text(stringResource(R.string.settings_profile_name_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        stringResource(R.string.settings_profile_birthdate, birthFormatted),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        OutlinedButton(onClick = { showBirthDatePicker = true }) {
                            Text(
                                stringResource(
                                    if (userProfile.birthDate == null) R.string.settings_profile_pick_birthdate
                                    else R.string.common_change,
                                ),
                            )
                        }
                        if (userProfile.birthDate != null) {
                            TextButton(onClick = { onBirthDateChange(null) }) {
                                Text(stringResource(R.string.common_remove))
                            }
                        }
                    }

                    Text(stringResource(R.string.settings_profile_gender), style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Gender.entries.forEach { g ->
                            FilterChip(
                                selected = userProfile.gender == g,
                                onClick = { onGenderChange(g) },
                                label = { Text(stringResource(g.labelRes)) },
                            )
                        }
                    }

                    OutlinedTextField(
                        value = weightText,
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() || it == ',' || it == '.' }
                            weightText = filtered
                            val parsed = filtered.replace(',', '.').toFloatOrNull()
                            when {
                                filtered.isBlank() -> onWeightChange(null)
                                parsed != null && parsed in 20f..350f -> onWeightChange(parsed)
                            }
                        },
                        label = { Text(stringResource(R.string.settings_profile_weight)) },
                        suffix = { Text("kg") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = userProfile.medication,
                        onValueChange = onMedicationChange,
                        label = { Text(stringResource(R.string.settings_profile_medication)) },
                        placeholder = { Text(stringResource(R.string.settings_profile_medication_placeholder)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        stringResource(R.string.settings_profile_medication_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Text(
                        BloodPressureClassifier.localizedTargetSummary(context, userProfile),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        stringResource(R.string.settings_profile_disclaimer),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // ---------- Bluetooth & Hintergrunddienst ----------
            item {
                SettingsSectionCard(
                    title = stringResource(R.string.settings_ble_title),
                    icon = Icons.Default.Refresh,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = autoEnabled, onCheckedChange = onAutoEnabledChange)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.settings_ble_auto_scan))
                    }
                    Text(
                        stringResource(R.string.settings_ble_auto_scan_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = serviceEnabled, onCheckedChange = onServiceEnabledChange)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.settings_ble_service))
                    }
                    Text(
                        stringResource(R.string.settings_ble_service_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (serviceEnabled && !notificationsEnabled) {
                        Text(
                            stringResource(R.string.settings_ble_notif_disabled),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            OutlinedButton(onClick = onRequestNotifications) {
                                Text(stringResource(R.string.main_allow_notifications))
                            }
                            TextButton(onClick = onOpenNotificationSettings) {
                                Text(stringResource(R.string.settings_system_settings))
                            }
                        }
                    }
                    if (serviceEnabled) {
                        if (batteryOptimizationIgnored) {
                            Text(
                                stringResource(R.string.settings_battery_unrestricted),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            Text(
                                stringResource(R.string.settings_battery_restricted),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(onClick = onOpenBatterySettings) {
                                Text(stringResource(R.string.settings_battery_open))
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = clockSync, onCheckedChange = onClockSyncChange)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.settings_ble_clock_sync))
                    }
                    if (ble.clockStatus.isNotEmpty()) {
                        Text(
                            ble.clockStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // ---------- Bekannte Geräte ----------
            item {
                SettingsSectionCard(
                    title = stringResource(R.string.settings_devices_title),
                    icon = Icons.Default.Phone,
                ) {
                    if (known.isEmpty()) {
                        Text(
                            stringResource(R.string.main_no_known_device),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        known.forEach { d ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        d.name ?: stringResource(R.string.common_unknown),
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        d.address,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(onClick = { onRemoveKnownDevice(d.address) }) {
                                    Text(stringResource(R.string.common_remove))
                                }
                            }
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        OutlinedButton(onClick = onManualScan) {
                            Text(stringResource(R.string.main_select_device_manual))
                        }
                        if (ble.deviceInfo.isNotEmpty()) {
                            TextButton(onClick = { showInfo = !showInfo }) {
                                Text(
                                    stringResource(
                                        if (showInfo) R.string.settings_devices_hide_info
                                        else R.string.settings_devices_show_info,
                                    ),
                                )
                            }
                        }
                    }
                    if (showInfo && ble.deviceInfo.isNotEmpty()) {
                        SelectionContainer {
                            Text(
                                ble.deviceInfo,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                }
            }

            // ---------- Health Connect ----------
            item {
                val anyHcEnabled = writeBp || writePulse || writeWeight
                SettingsSectionCard(
                    title = stringResource(R.string.main_hc_title),
                    icon = Icons.Default.Favorite,
                ) {
                    when (hcState) {
                        HcState.CHECKING -> Text(stringResource(R.string.common_checking))
                        HcState.UNAVAILABLE -> Text(stringResource(R.string.settings_hc_unavailable))
                        HcState.UPDATE_REQUIRED -> {
                            Text(stringResource(R.string.settings_hc_update_required))
                            Button(onClick = onOpenHcPlayStore) {
                                Text(stringResource(R.string.settings_hc_open_play_store))
                            }
                        }
                        HcState.NEEDS_PERMISSION, HcState.READY -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(checked = writeBp, onCheckedChange = onWriteBpChange)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.settings_hc_write_bp))
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(checked = writePulse, onCheckedChange = onWritePulseChange)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.settings_hc_write_pulse))
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(checked = writeWeight, onCheckedChange = onWriteWeightChange)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.settings_hc_write_weight))
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            when {
                                !anyHcEnabled -> Text(
                                    stringResource(R.string.settings_hc_disabled),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                hcState == HcState.NEEDS_PERMISSION -> {
                                    Text(
                                        stringResource(R.string.settings_hc_missing_perms),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                    Button(onClick = onRequestHcPermissions) {
                                        Text(stringResource(R.string.settings_hc_grant_perms))
                                    }
                                }
                                else -> {
                                    Text(
                                        stringResource(R.string.settings_hc_ready),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    OutlinedButton(onClick = onSyncNow) {
                                        Text(stringResource(R.string.settings_hc_sync_now))
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Text(
                                stringResource(R.string.settings_hc_import_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(onClick = onImportFromHc) {
                                Text(stringResource(R.string.settings_hc_import_btn))
                            }
                        }
                    }
                }
            }

            // ---------- Backup & Wiederherstellung ----------
            item {
                SettingsSectionCard(
                    title = stringResource(R.string.settings_backup_title),
                    icon = Icons.Default.Lock,
                ) {
                    Text(
                        stringResource(R.string.settings_backup_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Button(onClick = onExportBackup) {
                            Text(stringResource(R.string.settings_backup_export_btn))
                        }
                        OutlinedButton(onClick = onRestoreBackup) {
                            Text(stringResource(R.string.settings_backup_restore_btn))
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    Text(
                        stringResource(R.string.settings_auto_backup_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        stringResource(R.string.settings_auto_backup_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (autoBackup.folderUri == null) {
                        Text(
                            stringResource(R.string.settings_auto_backup_no_folder),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(onClick = onChooseAutoBackupFolder) {
                            Text(stringResource(R.string.settings_auto_backup_choose_folder))
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(
                                checked = autoBackup.enabled,
                                onCheckedChange = onAutoBackupEnabledChange,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_auto_backup_enable))
                        }
                        Text(
                            stringResource(
                                R.string.settings_auto_backup_folder,
                                autoBackup.folderLabel ?: autoBackup.folderUri,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                        autoBackup.lastBackupAt?.let { ts ->
                            val formatted = Instant.ofEpochMilli(ts)
                                .atZone(ZoneId.systemDefault())
                                .format(backupTimeFormat)
                            Text(
                                stringResource(R.string.settings_auto_backup_last, formatted),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        autoBackup.lastError?.let { err ->
                            Text(
                                stringResource(R.string.settings_auto_backup_error, err),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Text(
                            stringResource(
                                if (autoBackup.hasPassword) R.string.settings_auto_backup_pw_set
                                else R.string.settings_auto_backup_pw_none,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            OutlinedButton(onClick = onRunAutoBackupNow) {
                                Text(stringResource(R.string.settings_auto_backup_now))
                            }
                            OutlinedButton(onClick = { showAutoBackupPwDialog = true }) {
                                Text(
                                    stringResource(
                                        if (autoBackup.hasPassword) R.string.settings_auto_backup_pw_btn_change
                                        else R.string.settings_auto_backup_pw_btn_set,
                                    ),
                                )
                            }
                            OutlinedButton(onClick = onChooseAutoBackupFolder) {
                                Text(stringResource(R.string.settings_auto_backup_change_folder))
                            }
                            TextButton(onClick = onClearAutoBackupFolder) {
                                Text(
                                    stringResource(R.string.settings_auto_backup_remove_folder),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }

            // ---------- Mess-Erinnerungen ----------
            item {
                SettingsSectionCard(
                    title = stringResource(R.string.settings_reminders_title),
                    icon = Icons.Default.DateRange,
                ) {
                    ReminderControls(
                        reminders = reminders,
                        notificationsEnabled = notificationsEnabled,
                        onRemindersChange = onRemindersChange,
                        onEditTime = { isMorning -> editingMorningReminder = isMorning },
                        onRequestNotifications = onRequestNotifications,
                    )
                }
            }

            // ---------- Benachrichtigungen ----------
            item {
                SettingsSectionCard(
                    title = stringResource(R.string.settings_notifications_title),
                    icon = Icons.Default.Notifications,
                ) {
                    Text(
                        stringResource(
                            if (notificationsEnabled) R.string.settings_notifications_enabled
                            else R.string.settings_notifications_disabled,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = onOpenNotificationSettings) {
                        Text(stringResource(R.string.settings_notifications_open))
                    }
                }
            }
        }
    }

    if (showBirthDatePicker) {
        val defaultDate = userProfile.birthDate ?: LocalDate.of(1980, 1, 1)
        val state = rememberDatePickerState(
            initialSelectedDateMillis = defaultDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            yearRange = 1900..LocalDate.now().year,
        )
        DatePickerDialog(
            onDismissRequest = { showBirthDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms ->
                        val picked = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        if (!picked.isAfter(LocalDate.now())) onBirthDateChange(picked)
                    }
                    showBirthDatePicker = false
                }) { Text(stringResource(R.string.common_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showBirthDatePicker = false }) { Text(stringResource(R.string.common_cancel)) }
            },
        ) { DatePicker(state = state) }
    }

    if (showAutoBackupPwDialog) {
        AutoBackupPasswordDialog(
            hasExistingPassword = autoBackup.hasPassword,
            onSave = { pw ->
                onAutoBackupPasswordChange(pw)
                showAutoBackupPwDialog = false
            },
            onDismiss = { showAutoBackupPwDialog = false },
        )
    }

    editingMorningReminder?.let { isMorning ->
        ReminderTimePickerDialog(
            isMorning = isMorning,
            reminders = reminders,
            onConfirm = { updated ->
                onRemindersChange(updated)
                editingMorningReminder = null
            },
            onDismiss = { editingMorningReminder = null },
        )
    }
}

@Composable
internal fun ReminderControls(
    reminders: ReminderSettings,
    notificationsEnabled: Boolean,
    onRemindersChange: (ReminderSettings) -> Unit,
    onEditTime: (isMorning: Boolean) -> Unit,
    onRequestNotifications: () -> Unit,
) {
    val locale = AppLocale.activeLocale(LocalContext.current)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Switch(
            checked = reminders.morningEnabled,
            onCheckedChange = { on -> onRemindersChange(reminders.copy(morningEnabled = on)) },
        )
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.settings_reminders_morning), modifier = Modifier.weight(1f))
        OutlinedButton(onClick = { onEditTime(true) }) {
            Text(String.format(locale, "%02d:%02d", reminders.morningHour, reminders.morningMinute))
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Switch(
            checked = reminders.eveningEnabled,
            onCheckedChange = { on -> onRemindersChange(reminders.copy(eveningEnabled = on)) },
        )
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.settings_reminders_evening), modifier = Modifier.weight(1f))
        OutlinedButton(onClick = { onEditTime(false) }) {
            Text(String.format(locale, "%02d:%02d", reminders.eveningHour, reminders.eveningMinute))
        }
    }
    if ((reminders.morningEnabled || reminders.eveningEnabled) && !notificationsEnabled) {
        Text(
            stringResource(R.string.settings_reminders_notif_disabled),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        OutlinedButton(onClick = onRequestNotifications) {
            Text(stringResource(R.string.main_allow_notifications))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReminderTimePickerDialog(
    isMorning: Boolean,
    reminders: ReminderSettings,
    onConfirm: (ReminderSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val state = rememberTimePickerState(
        initialHour = if (isMorning) reminders.morningHour else reminders.eveningHour,
        initialMinute = if (isMorning) reminders.morningMinute else reminders.eveningMinute,
        is24Hour = true,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (isMorning) R.string.settings_reminders_morning_dialog
                    else R.string.settings_reminders_evening_dialog,
                ),
            )
        },
        text = { TimePicker(state = state) },
        confirmButton = {
            TextButton(onClick = {
                val updated = if (isMorning) {
                    reminders.copy(morningHour = state.hour, morningMinute = state.minute)
                } else {
                    reminders.copy(eveningHour = state.hour, eveningMinute = state.minute)
                }
                onConfirm(updated)
            }) { Text(stringResource(R.string.common_ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}

@Composable
internal fun RemindersDialog(
    reminders: ReminderSettings,
    notificationsEnabled: Boolean,
    onRemindersChange: (ReminderSettings) -> Unit,
    onRequestNotifications: () -> Unit,
    onDismiss: () -> Unit,
) {
    var editingMorningReminder by remember { mutableStateOf<Boolean?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Notifications,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text(stringResource(R.string.settings_reminders_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ReminderControls(
                    reminders = reminders,
                    notificationsEnabled = notificationsEnabled,
                    onRemindersChange = onRemindersChange,
                    onEditTime = { isMorning -> editingMorningReminder = isMorning },
                    onRequestNotifications = onRequestNotifications,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        },
    )

    editingMorningReminder?.let { isMorning ->
        ReminderTimePickerDialog(
            isMorning = isMorning,
            reminders = reminders,
            onConfirm = { updated ->
                onRemindersChange(updated)
                editingMorningReminder = null
            },
            onDismiss = { editingMorningReminder = null },
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cardColors = LocalHerzChronikCardColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = cardColors.settingsCardContainer,
        border = cardColors.settingsCardBorder?.let { BorderStroke(1.dp, it) },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(32.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            content()
        }
    }
}
