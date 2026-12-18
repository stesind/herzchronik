package de.bpsync.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

val dateTimeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")

fun formatMillis(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(dateTimeFormat)

/**
 * Dialog zum Ändern von Datum und Uhrzeit einer Messung.
 * [offerShiftOthers]: Bei Historien-Importen kann die Differenz auf alle anderen Einträge
 * übertragen werden (typisch, wenn die Uhr des Geräts falsch geht).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateTimeDialog(
    title: String,
    initialMillis: Long,
    offerShiftOthers: Boolean,
    onConfirm: (millis: Long, shiftOthers: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val zone = ZoneId.systemDefault()
    var value by remember {
        mutableStateOf(Instant.ofEpochMilli(initialMillis).atZone(zone).toLocalDateTime())
    }
    var shiftOthers by remember { mutableStateOf(false) }
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(value.format(dateTimeFormat), style = MaterialTheme.typography.headlineSmall)
                Row {
                    OutlinedButton(onClick = { showDate = true }) { Text("Datum ändern") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { showTime = true }) { Text("Uhrzeit ändern") }
                }
                TextButton(onClick = { value = LocalDateTime.now().withNano(0) }) { Text("Auf jetzt setzen") }
                if (offerShiftOthers) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = shiftOthers, onCheckedChange = { shiftOthers = it })
                        Text(
                            "Alle anderen Einträge um dieselbe Differenz verschieben",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(value.atZone(zone).toInstant().toEpochMilli(), shiftOthers)
            }) { Text("Übernehmen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )

    if (showDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = value.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms ->
                        val d = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        value = LocalDateTime.of(d, value.toLocalTime())
                    }
                    showDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showDate = false }) { Text("Abbrechen") } },
        ) { DatePicker(state = state) }
    }

    if (showTime) {
        val state = rememberTimePickerState(
            initialHour = value.hour,
            initialMinute = value.minute,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { showTime = false },
            title = { Text("Uhrzeit") },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = {
                    value = value.withHour(state.hour).withMinute(state.minute)
                    showTime = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showTime = false }) { Text("Abbrechen") } },
        )
    }
}

/** Dialog zum manuellen Eintragen einer Blutdruckmessung (z. B. beim Arzt oder auf Reisen). */
@Composable
fun ManualMeasurementDialog(
    defaultWeightKg: Float?,
    medication: String?,
    onConfirm: (
        systolic: Int,
        diastolic: Int,
        pulse: Int?,
        measuredAt: Long,
        weightKg: Float?,
        medicationTaken: Boolean,
        note: String?,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    var sysText by remember { mutableStateOf("") }
    var diaText by remember { mutableStateOf("") }
    var pulseText by remember { mutableStateOf("") }
    var weightText by remember {
        mutableStateOf(
            defaultWeightKg?.let { String.format(Locale.GERMANY, "%.1f", it) }.orEmpty(),
        )
    }
    var measuredAt by remember { mutableStateOf(System.currentTimeMillis()) }
    var medTaken by remember { mutableStateOf(false) }
    var noteText by remember { mutableStateOf("") }
    var showTimeDialog by remember { mutableStateOf(false) }

    val sys = sysText.toIntOrNull()
    val dia = diaText.toIntOrNull()
    val pulse = pulseText.ifBlank { null }?.toIntOrNull()
    val weight = weightText.replace(',', '.').ifBlank { null }?.toFloatOrNull()
    val valid = sys != null && sys in 40..300 &&
        dia != null && dia in 20..200 &&
        (pulseText.isBlank() || (pulse != null && pulse in 25..250)) &&
        (weightText.isBlank() || (weight != null && weight in 20f..350f))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Messung manuell eintragen") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = sysText,
                        onValueChange = { sysText = it.filter(Char::isDigit).take(3) },
                        label = { Text("Systolisch") },
                        suffix = { Text("mmHg") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = diaText,
                        onValueChange = { diaText = it.filter(Char::isDigit).take(3) },
                        label = { Text("Diastolisch") },
                        suffix = { Text("mmHg") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pulseText,
                        onValueChange = { pulseText = it.filter(Char::isDigit).take(3) },
                        label = { Text("Puls (opt.)") },
                        suffix = { Text("bpm") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = weightText,
                        onValueChange = { weightText = it.filter { c -> c.isDigit() || c == ',' || c == '.' }.take(6) },
                        label = { Text("Gewicht (opt.)") },
                        suffix = { Text("kg") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Zeit: ${formatMillis(measuredAt)}",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { showTimeDialog = true }) { Text("Ändern") }
                }
                if (medication != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { medTaken = !medTaken },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = medTaken, onCheckedChange = { medTaken = it })
                        Column {
                            Text("Medikament eingenommen", style = MaterialTheme.typography.bodyMedium)
                            Text(medication, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Notiz (optional)") },
                    placeholder = { Text("z. B. beim Arzt, nach Sport") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    if (sys != null && dia != null) {
                        onConfirm(sys, dia, pulse, measuredAt, weight, medTaken, noteText.ifBlank { null })
                    }
                },
            ) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )

    if (showTimeDialog) {
        DateTimeDialog(
            title = "Datum & Uhrzeit",
            initialMillis = measuredAt,
            offerShiftOthers = false,
            onConfirm = { ms, _ ->
                measuredAt = ms
                showTimeDialog = false
            },
            onDismiss = { showTimeDialog = false },
        )
    }
}

/** Optionen-Dialog für den PDF-Arztbericht: Zeitraum, Patientenname sowie Speichern oder Teilen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PdfReportDialog(
    initialName: String,
    onSave: (days: Long?, patientName: String) -> Unit,
    onShare: (days: Long?, patientName: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedDays by remember { mutableStateOf<Long?>(null) }
    var name by remember { mutableStateOf(initialName) }
    val options = listOf(30L to "30 Tage", 90L to "90 Tage", null to "Alle")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Arztbericht (PDF)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Zeitraum", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    options.forEach { (days, label) ->
                        FilterChip(
                            selected = selectedDays == days,
                            onClick = { selectedDays = days },
                            label = { Text(label) },
                        )
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name (optional)") },
                    placeholder = { Text("Für die Kopfzeile im Bericht") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onSave(selectedDays, name) }) { Text("Speichern") }
                TextButton(onClick = { onShare(selectedDays, name) }) { Text("Teilen") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}
