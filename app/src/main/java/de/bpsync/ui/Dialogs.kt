package de.bpsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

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
