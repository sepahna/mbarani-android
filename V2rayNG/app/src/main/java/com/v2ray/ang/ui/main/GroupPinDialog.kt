package com.v2ray.ang.ui.main

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.v2ray.ang.R
import com.v2ray.ang.handler.PinOperation

@Composable
internal fun GroupPinDialog(id: String, operation: PinOperation, busy: Boolean,
                            close: () -> Unit, submit: (MainAction) -> Unit) {
    // Never put PINs in saved state, including on rotation.
    var old by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var repeatPin by remember { mutableStateOf("") }
    val title = when (operation) {
        PinOperation.LOCK -> R.string.pin_lock
        PinOperation.CHANGE -> R.string.pin_change
        PinOperation.UNLOCK -> R.string.pin_unlock
    }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = { if (!busy) close() },
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (operation != PinOperation.LOCK) PinField(old, R.string.pin_current, !busy) { old = it }
                if (operation != PinOperation.UNLOCK) {
                    PinField(pin, R.string.pin_new, !busy) { pin = it }
                    PinField(repeatPin, R.string.pin_confirm, !busy) { repeatPin = it }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                submit(MainAction.SetPin(id, operation, old, pin, repeatPin))
                old = ""
            }) { Text(stringResource(title)) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = close) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun PinField(value: String, label: Int, enabled: Boolean, change: (String) -> Unit) {
    OutlinedTextField(value, onValueChange = { input ->
        if (input.length <= 16 && input.all { it.isDigit() })
            change(input.map { it.digitToInt().digitToChar() }.joinToString(""))
    }, singleLine = true, enabled = enabled, label = { Text(stringResource(label)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        visualTransformation = PasswordVisualTransformation())
}
