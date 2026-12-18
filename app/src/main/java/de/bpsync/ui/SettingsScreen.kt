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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.bpsync.ble.BleUiState
import de.bpsync.ble.FoundDevice
import de.bpsync.data.BloodPressureClassifier
import de.bpsync.data.Gender
import de.bpsync.data.UserProfile
import de.bpsync.sync.ReminderSettings
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val birthDateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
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
    var showInfo by remember { mutableStateOf(false) }
    var showBirthDatePicker by remember { mutableStateOf(false) }
    var editingMorningReminder by remember { mutableStateOf<Boolean?>(null) }
    var weightText by remember(userProfile.weightKg) {
        mutableStateOf(
            userProfile.weightKg?.let { w ->
                if (w % 1f == 0f) w.toInt().toString()
                else String.format(Locale.GERMANY, "%.1f", w)
            }.orEmpty(),
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Einstellungen") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Zurück",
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
            // ---------- Persönliche Daten ----------
            item {
                val age = userProfile.ageYears()
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Persönliche Daten", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = userProfile.name,
                            onValueChange = onNameChange,
                            label = { Text("Name (optional, für Arztbericht)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "Geburtsdatum: " + (userProfile.birthDate?.let { d ->
                                val formatted = d.format(birthDateFormat)
                                if (age != null) "$formatted ($age Jahre)" else formatted
                            } ?: "Nicht angegeben"),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            OutlinedButton(onClick = { showBirthDatePicker = true }) {
                                Text(if (userProfile.birthDate == null) "Geburtsdatum wählen" else "Ändern")
                            }
                            if (userProfile.birthDate != null) {
                                TextButton(onClick = { onBirthDateChange(null) }) { Text("Entfernen") }
                            }
                        }

                        Text("Geschlecht", style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Gender.entries.forEach { g ->
                                FilterChip(
                                    selected = userProfile.gender == g,
                                    onClick = { onGenderChange(g) },
                                    label = { Text(g.label) },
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
                            label = { Text("Gewicht") },
                            suffix = { Text("kg") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        OutlinedTextField(
                            value = userProfile.medication,
                            onValueChange = onMedicationChange,
                            label = { Text("Medikation") },
                            placeholder = { Text("z. B. Ramipril 5 mg") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "Die hier hinterlegte Medikation wird automatisch zu jeder neuen Messung gespeichert.",
                            style = MaterialTheme.typography.bodySmall,
                        )

                        Text(
                            BloodPressureClassifier.targetSummary(userProfile),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            "Einordnung nach ESC/ESH-Leitlinie (WHO) mit altersangepasstem Zielbereich – ersetzt keine ärztliche Bewertung.",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }

            // ---------- Bluetooth & Hintergrunddienst ----------
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Bluetooth & Hintergrunddienst", style = MaterialTheme.typography.titleMedium)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(
                                checked = autoEnabled,
                                onCheckedChange = onAutoEnabledChange,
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
                                onCheckedChange = onServiceEnabledChange,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Im Hintergrund auf das Gerät warten (Hintergrunddienst)")
                        }
                        Text(
                            "Auch bei geschlossener App: Sobald ein bekanntes Gerät sendet, speichert die App die " +
                                "aktuelle Messung sofort und synchronisiert sie mit Health Connect. Dafür zeigt Android " +
                                "eine dauerhafte Benachrichtigung. Kommen zusätzlich ältere Offline-Messungen mit, " +
                                "warten diese in der App zur Prüfung und Übernahme.",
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
                                OutlinedButton(onClick = onRequestNotifications) {
                                    Text("Benachrichtigungen erlauben")
                                }
                                TextButton(onClick = onOpenNotificationSettings) {
                                    Text("Systemeinstellungen")
                                }
                            }
                        }
                        if (serviceEnabled) {
                            if (batteryOptimizationIgnored) {
                                Text(
                                    "Akku-Optimierung: Uneingeschränkt ✓",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                Text(
                                    "Akku-Optimierung ist aktiv – manche Geräte (z. B. Samsung) beenden den " +
                                        "Hintergrunddienst sonst im Standby. Für stabilen Dauerbetrieb auf „Uneingeschränkt“ stellen.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                OutlinedButton(onClick = onOpenBatterySettings) {
                                    Text("Akku-Einstellungen öffnen")
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(checked = clockSync, onCheckedChange = onClockSyncChange)
                            Spacer(Modifier.width(8.dp))
                            Text("Uhr des Geräts bei jeder Verbindung auf Handyzeit stellen")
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
                        Text("Bekannte Geräte", style = MaterialTheme.typography.titleMedium)
                        if (known.isEmpty()) {
                            Text("Noch kein bekanntes Gerät.", style = MaterialTheme.typography.bodyMedium)
                        } else {
                            known.forEach { d ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(d.name ?: "Unbekannt", style = MaterialTheme.typography.titleSmall)
                                        Text(d.address, style = MaterialTheme.typography.bodySmall)
                                    }
                                    TextButton(onClick = { onRemoveKnownDevice(d.address) }) { Text("Entfernen") }
                                }
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            OutlinedButton(onClick = onManualScan) { Text("Gerät manuell auswählen") }
                            if (ble.deviceInfo.isNotEmpty()) {
                                TextButton(onClick = { showInfo = !showInfo }) {
                                    Text(if (showInfo) "Geräteinfo verbergen" else "Geräteinfo anzeigen")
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
                        Text("Health Connect", style = MaterialTheme.typography.titleMedium)
                        when (hcState) {
                            HcState.CHECKING -> Text("Prüfe …")
                            HcState.UNAVAILABLE -> Text("Health Connect ist auf diesem Gerät nicht verfügbar.")
                            HcState.UPDATE_REQUIRED -> {
                                Text("Health Connect muss installiert bzw. aktualisiert werden.")
                                Button(onClick = onOpenHcPlayStore) { Text("Im Play Store öffnen") }
                            }
                            HcState.NEEDS_PERMISSION, HcState.READY -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Switch(checked = writeBp, onCheckedChange = onWriteBpChange)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Blutdruck synchronisieren")
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Switch(checked = writePulse, onCheckedChange = onWritePulseChange)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Puls als Herzfrequenz mitschreiben")
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Switch(checked = writeWeight, onCheckedChange = onWriteWeightChange)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Gewicht synchronisieren")
                                }
                                when {
                                    !anyHcEnabled -> Text(
                                        "Synchronisation deaktiviert.",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    hcState == HcState.NEEDS_PERMISSION -> {
                                        Text(
                                            "Für die gewählten Daten fehlen noch Health-Connect-Berechtigungen.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                        Button(onClick = onRequestHcPermissions) { Text("Berechtigungen erteilen") }
                                    }
                                    else -> {
                                        Text(
                                            "Verbunden. Neue Messungen werden automatisch geschrieben.",
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                        OutlinedButton(onClick = onSyncNow) { Text("Jetzt synchronisieren") }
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
                        Text("Mess-Erinnerungen", style = MaterialTheme.typography.titleMedium)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Switch(
                                checked = reminders.morningEnabled,
                                onCheckedChange = { on -> onRemindersChange(reminders.copy(morningEnabled = on)) },
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Morgens", modifier = Modifier.weight(1f))
                            OutlinedButton(onClick = { editingMorningReminder = true }) {
                                Text(String.format(Locale.GERMANY, "%02d:%02d", reminders.morningHour, reminders.morningMinute))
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
                            Text("Abends", modifier = Modifier.weight(1f))
                            OutlinedButton(onClick = { editingMorningReminder = false }) {
                                Text(String.format(Locale.GERMANY, "%02d:%02d", reminders.eveningHour, reminders.eveningMinute))
                            }
                        }
                        if ((reminders.morningEnabled || reminders.eveningEnabled) && !notificationsEnabled) {
                            Text(
                                "Benachrichtigungen sind deaktiviert – Erinnerungen können erst nach Freigabe angezeigt werden.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            OutlinedButton(onClick = onRequestNotifications) {
                                Text("Benachrichtigungen erlauben")
                            }
                        }
                    }
                }
            }

            // ---------- Benachrichtigungen ----------
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Benachrichtigungen", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (notificationsEnabled) "Benachrichtigungen sind aktiviert."
                            else "Benachrichtigungen sind deaktiviert.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        OutlinedButton(onClick = onOpenNotificationSettings) {
                            Text("Android-Benachrichtigungseinstellungen")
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
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showBirthDatePicker = false }) { Text("Abbrechen") } },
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
            title = { Text(if (isMorning) "Morgen-Erinnerung" else "Abend-Erinnerung") },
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
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { editingMorningReminder = null }) { Text("Abbrechen") } },
        )
    }
}
