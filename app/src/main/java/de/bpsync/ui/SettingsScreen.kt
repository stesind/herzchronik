package de.bpsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.bpsync.R
import de.bpsync.ble.BleUiState
import de.bpsync.ble.FoundDevice
import de.bpsync.data.AppLanguage
import de.bpsync.data.AppLocale
import de.bpsync.data.BloodPressureClassifier
import de.bpsync.data.Gender
import de.bpsync.data.UserProfile
import de.bpsync.sync.ReminderSettings
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val birthDateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    currentLanguage: AppLanguage,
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
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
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
    onRemindersChange: (ReminderSettings) -> Unit,
) {
    val context = LocalContext.current
    val locale = AppLocale.activeLocale(context)
    var showInfo by remember { mutableStateOf(false) }
    var showBirthDatePicker by remember { mutableStateOf(false) }
    var editingMorningReminder by remember { mutableStateOf<Boolean?>(null) }
    var weightText by remember(userProfile.weightKg, locale) {
        mutableStateOf(
            userProfile.weightKg?.let { w ->
                if (w % 1f == 0f) w.toInt().toString()
                else String.format(locale, "%.1f", w)
            }.orEmpty(),
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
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
            // ---------- Sprache / Language ----------
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.settings_language_title), style = MaterialTheme.typography.titleMedium)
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
            }

            // ---------- Persönliche Daten ----------
            item {
                val age = userProfile.ageYears()
                val birthFormatted = userProfile.birthDate?.let { d ->
                    d.format(birthDateFormat) + if (age != null) stringResource(R.string.settings_profile_age_suffix, age) else ""
                } ?: stringResource(R.string.common_not_specified)
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.settings_profile_title), style = MaterialTheme.typography.titleMedium)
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
                        )

                        Text(
                            BloodPressureClassifier.localizedTargetSummary(context, userProfile),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            stringResource(R.string.settings_profile_disclaimer),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }

            // ---------- Bluetooth & Hintergrunddienst ----------
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.settings_ble_title), style = MaterialTheme.typography.titleMedium)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(checked = autoEnabled, onCheckedChange = onAutoEnabledChange)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_ble_auto_scan))
                        }
                        Text(stringResource(R.string.settings_ble_auto_scan_desc), style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(checked = serviceEnabled, onCheckedChange = onServiceEnabledChange)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_ble_service))
                        }
                        Text(stringResource(R.string.settings_ble_service_desc), style = MaterialTheme.typography.bodySmall)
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
                                )
                                OutlinedButton(onClick = onOpenBatterySettings) {
                                    Text(stringResource(R.string.settings_battery_open))
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(checked = clockSync, onCheckedChange = onClockSyncChange)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_ble_clock_sync))
                        }
                        if (ble.clockStatus.isNotEmpty()) {
                            Text(ble.clockStatus, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            // ---------- Bekannte Geräte ----------
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.settings_devices_title), style = MaterialTheme.typography.titleMedium)
                        if (known.isEmpty()) {
                            Text(stringResource(R.string.main_no_known_device), style = MaterialTheme.typography.bodyMedium)
                        } else {
                            known.forEach { d ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            d.name ?: stringResource(R.string.common_unknown),
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                        Text(d.address, style = MaterialTheme.typography.bodySmall)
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
            }

            // ---------- Health Connect ----------
            item {
                val anyHcEnabled = writeBp || writePulse || writeWeight
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.main_hc_title), style = MaterialTheme.typography.titleMedium)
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
                                when {
                                    !anyHcEnabled -> Text(
                                        stringResource(R.string.settings_hc_disabled),
                                        style = MaterialTheme.typography.bodySmall,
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
                                        )
                                        OutlinedButton(onClick = onSyncNow) {
                                            Text(stringResource(R.string.settings_hc_sync_now))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ---------- Mess-Erinnerungen ----------
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.settings_reminders_title), style = MaterialTheme.typography.titleMedium)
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
                            OutlinedButton(onClick = { editingMorningReminder = true }) {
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
                            OutlinedButton(onClick = { editingMorningReminder = false }) {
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
                }
            }

            // ---------- Benachrichtigungen ----------
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.settings_notifications_title), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(
                                if (notificationsEnabled) R.string.settings_notifications_enabled
                                else R.string.settings_notifications_disabled,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        OutlinedButton(onClick = onOpenNotificationSettings) {
                            Text(stringResource(R.string.settings_notifications_open))
                        }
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

    editingMorningReminder?.let { isMorning ->
        val state = rememberTimePickerState(
            initialHour = if (isMorning) reminders.morningHour else reminders.eveningHour,
            initialMinute = if (isMorning) reminders.morningMinute else reminders.eveningMinute,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { editingMorningReminder = null },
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
                    onRemindersChange(updated)
                    editingMorningReminder = null
                }) { Text(stringResource(R.string.common_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { editingMorningReminder = null }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}
