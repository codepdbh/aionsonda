package org.aionlink.open

import androidx.compose.ui.res.stringResource
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/** The system owns the actual capture choice and asks for consent every session. */
@Composable
fun CaptureAppGuide(onContinue: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sonda_share_one_app)) },
        text = { Text(stringResource(R.string.sonda_in_android_s_picker_select_the_app)) },
        confirmButton = { TextButton(onClick = onContinue, modifier = Modifier.testTag("capture-app-continue")) { Text(stringResource(R.string.sonda_choose_in_android)) } },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.testTag("capture-app-cancel")) { Text(stringResource(R.string.sonda_cancel)) } }
    )
}
