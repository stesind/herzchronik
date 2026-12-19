package de.herzchronik.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import de.herzchronik.R

@Composable
internal fun BackupExportDialog(
    onConfirm: (password: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var showError by remember { mutableStateOf(false) }

    val mismatch = password.isNotEmpty() && password != confirm

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_backup_export_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(R.string.dialog_backup_export_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        showError = false
                    },
                    label = { Text(stringResource(R.string.dialog_backup_password_label)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (password.isNotEmpty()) {
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = {
                            confirm = it
                            showError = false
                        },
                        label = { Text(stringResource(R.string.dialog_backup_password_confirm_label)) },
                        singleLine = true,
                        isError = showError && mismatch,
                        supportingText = if (showError && mismatch) {
                            { Text(stringResource(R.string.dialog_backup_password_mismatch)) }
                        } else {
                            null
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (mismatch) {
                        showError = true
                    } else {
                        onConfirm(password.takeIf { it.isNotEmpty() })
                    }
                },
            ) {
                Text(stringResource(R.string.dialog_backup_export_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}

@Composable
internal fun BackupRestoreDialog(
    isEncrypted: Boolean,
    onConfirm: (password: String?, restoreSettings: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var restoreSettings by remember { mutableStateOf(true) }
    var showEmptyError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_backup_restore_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(
                        if (isEncrypted) R.string.dialog_backup_restore_encrypted_hint
                        else R.string.dialog_backup_restore_plain_hint,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (isEncrypted) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            showEmptyError = false
                        },
                        label = { Text(stringResource(R.string.dialog_backup_restore_password_label)) },
                        singleLine = true,
                        isError = showEmptyError,
                        supportingText = if (showEmptyError) {
                            { Text(stringResource(R.string.dialog_backup_password_required)) }
                        } else {
                            null
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { restoreSettings = !restoreSettings },
                ) {
                    Checkbox(
                        checked = restoreSettings,
                        onCheckedChange = { restoreSettings = it },
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        stringResource(R.string.dialog_backup_restore_settings_check),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (isEncrypted && password.isEmpty()) {
                        showEmptyError = true
                    } else {
                        onConfirm(password.takeIf { it.isNotEmpty() }, restoreSettings)
                    }
                },
            ) {
                Text(stringResource(R.string.dialog_backup_restore_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}

@Composable
internal fun AutoBackupPasswordDialog(
    hasExistingPassword: Boolean,
    onSave: (password: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var showError by remember { mutableStateOf(false) }

    val mismatch = password != confirm

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_auto_backup_pw_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(R.string.dialog_auto_backup_pw_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        showError = false
                    },
                    label = { Text(stringResource(R.string.dialog_backup_restore_password_label)) },
                    singleLine = true,
                    isError = showError && password.isEmpty(),
                    supportingText = if (showError && password.isEmpty()) {
                        { Text(stringResource(R.string.dialog_backup_password_required)) }
                    } else {
                        null
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = confirm,
                    onValueChange = {
                        confirm = it
                        showError = false
                    },
                    label = { Text(stringResource(R.string.dialog_backup_password_confirm_label)) },
                    singleLine = true,
                    isError = showError && password.isNotEmpty() && mismatch,
                    supportingText = if (showError && password.isNotEmpty() && mismatch) {
                        { Text(stringResource(R.string.dialog_backup_password_mismatch)) }
                    } else {
                        null
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (hasExistingPassword) {
                    TextButton(
                        onClick = { onSave(null) },
                    ) {
                        Text(
                            stringResource(R.string.dialog_auto_backup_pw_remove),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (password.isEmpty() || mismatch) {
                        showError = true
                    } else {
                        onSave(password)
                    }
                },
            ) {
                Text(stringResource(R.string.common_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}
