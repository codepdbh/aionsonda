package org.aionlink.open

import androidx.compose.ui.res.stringResource
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

@Composable
fun AuthProbeDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sonda_check_the_vehicle_channel)) },
        text = { Text(stringResource(R.string.sonda_with_your_vehicle_parked_open_a_brief)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.sonda_check_my_vehicle)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.sonda_authprobedialog_cancel)) } }
    )
}
