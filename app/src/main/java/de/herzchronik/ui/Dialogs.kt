package de.herzchronik.ui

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.herzchronik.R
import de.herzchronik.data.AppLocale
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

val dateTimeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")

fun formatMillis(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(dateTimeFormat)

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
                    OutlinedButton(onClick = { showDate = true }) { Text(stringResource(R.string.dialog_change_date)) }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { showTime = true }) { Text(stringResource(R.string.dialog_change_time)) }
                }
                TextButton(onClick = { value = LocalDateTime.now().withNano(0) }) {
                    Text(stringResource(R.string.dialog_set_now))
                }
                if (offerShiftOthers) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = shiftOthers, onCheckedChange = { shiftOthers = it })
                        Text(
                            stringResource(R.string.dialog_shift_others),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(value.atZone(zone).toInstant().toEpochMilli(), shiftOthers)
            }) { Text(stringResource(R.string.common_apply)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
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
                }) { Text(stringResource(R.string.common_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showDate = false }) { Text(stringResource(R.string.common_cancel)) }
            },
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
            title = { Text(stringResource(R.string.dialog_time_title)) },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = {
                    value = value.withHour(state.hour).withMinute(state.minute)
                    showTime = false
                }) { Text(stringResource(R.string.common_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showTime = false }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}

@Composable
fun ManualMeasurementDialog(
    defaultWeightKg: Float?,
    medication: String?,
    defaultMedicationTaken: Boolean = false,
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
    val locale = AppLocale.activeLocale(LocalContext.current)
    var sysText by remember { mutableStateOf("") }
    var diaText by remember { mutableStateOf("") }
    var pulseText by remember { mutableStateOf("") }
    var weightText by remember {
        mutableStateOf(
            defaultWeightKg?.let { String.format(locale, "%.1f", it) }.orEmpty(),
        )
    }
    var measuredAt by remember { mutableStateOf(System.currentTimeMillis()) }
    var medTaken by remember { mutableStateOf(medication != null && defaultMedicationTaken) }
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
        title = { Text(stringResource(R.string.dialog_manual_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = sysText,
                        onValueChange = { sysText = it.filter(Char::isDigit).take(3) },
                        label = { Text(stringResource(R.string.dialog_manual_sys)) },
                        suffix = { Text("mmHg") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = diaText,
                        onValueChange = { diaText = it.filter(Char::isDigit).take(3) },
                        label = { Text(stringResource(R.string.dialog_manual_dia)) },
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
                        label = { Text(stringResource(R.string.dialog_manual_pulse)) },
                        suffix = { Text("bpm") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = weightText,
                        onValueChange = { weightText = it.filter { c -> c.isDigit() || c == ',' || c == '.' }.take(6) },
                        label = { Text(stringResource(R.string.dialog_manual_weight)) },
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
                        stringResource(R.string.dialog_manual_time_prefix, formatMillis(measuredAt)),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { showTimeDialog = true }) { Text(stringResource(R.string.common_change)) }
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
                            Text(stringResource(R.string.main_med_taken_checkbox), style = MaterialTheme.typography.bodyMedium)
                            Text(medication, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text(stringResource(R.string.dialog_manual_note_label)) },
                    placeholder = { Text(stringResource(R.string.dialog_manual_note_placeholder)) },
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
            ) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )

    if (showTimeDialog) {
        DateTimeDialog(
            title = stringResource(R.string.dialog_datetime_title),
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
    val options = listOf(
        30L to R.string.chart_range_30d,
        90L to R.string.chart_range_90d,
        null to R.string.chart_range_all,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_pdf_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.dialog_pdf_range), style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    options.forEach { (days, labelRes) ->
                        FilterChip(
                            selected = selectedDays == days,
                            onClick = { selectedDays = days },
                            label = { Text(stringResource(labelRes)) },
                        )
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.dialog_pdf_name_label)) },
                    placeholder = { Text(stringResource(R.string.dialog_pdf_name_placeholder)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onSave(selectedDays, name) }) { Text(stringResource(R.string.common_save)) }
                TextButton(onClick = { onShare(selectedDays, name) }) { Text(stringResource(R.string.common_share)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
