package org.aionlink.open

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

enum class CodeReadiness { IDLE, PREPARING, READY, ANONYMIZED_EXPERIMENT, BLOCKED }
const val ANONYMIZED_EXPERIMENT_DETAIL = "Android mantiene oculta la dirección local. Esta prueba es opcional y su compatibilidad con el AION no está verificada."

/** Visible even when preflight is blocked. Entering a code never means it was transmitted. */
@Composable
fun ConnectionCodeDialog(readiness: CodeReadiness, detail: String, onSubmit: (String, Boolean, Boolean) -> Unit, onClose: () -> Unit) {
    var code by remember { mutableStateOf("") }
    var consent by remember { mutableStateOf(false) }
    var autoAuth by remember { mutableStateOf(false) }
    val experimental = readiness == CodeReadiness.ANONYMIZED_EXPERIMENT
    fun close() { code = ""; consent = false; autoAuth = false; onClose() }
    AlertDialog(onDismissRequest = ::close,
        title = { Text(stringResource(R.string.sonda_connect_to_my_iccoa_receiver)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(detail)
            Text(stringResource(R.string.sonda_use_only_with_your_own_parked_vehicle), style = MaterialTheme.typography.bodySmall)
            if (readiness == CodeReadiness.PREPARING) LinearProgressIndicator()
            if (experimental) {
                Text(stringResource(R.string.sonda_the_car_may_reject_the_anonymized_wi))
                Row {
                    Checkbox(checked = consent, onCheckedChange = { consent = it }, modifier = Modifier.testTag("anonymous-consent"))
                    Text(stringResource(R.string.sonda_allow_this_test_with_my_vehicle))
                }
            }
            Row {
                Checkbox(checked = autoAuth, onCheckedChange = { autoAuth = it }, modifier = Modifier.testTag("auto-auth-consent"))
                Text(stringResource(R.string.sonda_allow_experimental_authentication_automatically_after_wi_fi))
            }
            OutlinedTextField(value = code,
                onValueChange = { code = it.filter { c -> c in '0'..'9' }.take(6) },
                label = { Text(stringResource(R.string.sonda_six_digit_code)) }, singleLine = true,
                modifier = Modifier.testTag("connection-code"),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                visualTransformation = PasswordVisualTransformation())
            Text(stringResource(R.string.sonda_enter_the_code_currently_shown_by_the),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            Text(if (code.isEmpty()) stringResource(R.string.sonda_aionsonda_never_saves_or_exports_the_code)
                else stringResource(R.string.sonda_the_code_is_in_memory_and_has))
            if (readiness == CodeReadiness.BLOCKED) Text(stringResource(R.string.sonda_resolve_the_requirement_above_before_sending_closing))
            Text(stringResource(R.string.sonda_projection_starts_after_the_car_accepts_the))
        } },
        confirmButton = { TextButton(enabled = (readiness == CodeReadiness.READY || experimental && consent) && code.length == 6,
            modifier = Modifier.testTag("submit-code"), onClick = {
                val submitted = code; val optedIn = experimental && consent; val automatic = autoAuth
                code = ""; consent = false; autoAuth = false; onSubmit(submitted, optedIn, automatic)
            }) { Text(if (experimental) stringResource(R.string.sonda_try_experimental_connection) else stringResource(R.string.sonda_send_to_my_receiver)) } },
        dismissButton = { TextButton(onClick = ::close, modifier = Modifier.testTag("close-code")) { Text(stringResource(R.string.sonda_close)) } })
}
