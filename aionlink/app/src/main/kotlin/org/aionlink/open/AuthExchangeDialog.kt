package org.aionlink.open

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation

@Composable
fun AuthExchangeDialog(onSubmit: (String) -> Unit, onDismiss: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    fun cancel() { pin = ""; onDismiss() }
    AlertDialog(
        onDismissRequest = ::cancel,
        title = { Text(stringResource(R.string.sonda_experimental_authentication_request)) },
        text = { Column {
            Text(stringResource(R.string.sonda_with_your_vehicle_parked_enter_the_current))
            OutlinedTextField(value = pin, onValueChange = { pin = it.filter { c -> c in '0'..'9' }.take(6) },
                label = { Text(stringResource(R.string.sonda_vehicle_code)) }, singleLine = true, modifier = Modifier.testTag("auth-exchange-pin"),
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
        } },
        confirmButton = { TextButton(enabled = pin.length == 6, modifier = Modifier.testTag("auth-exchange-send"), onClick = {
            val submitted = pin; pin = ""; onSubmit(submitted)
        }) { Text(stringResource(R.string.sonda_send_experimental_request)) } },
        dismissButton = { TextButton(onClick = ::cancel) { Text(stringResource(R.string.sonda_authexchangedialog_cancel)) } }
    )
}
