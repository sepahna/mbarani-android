package com.v2ray.ang.ui.main

import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.handler.Meter
import com.v2ray.ang.handler.PurchaseRow
import java.text.NumberFormat

@Composable
internal fun AccountPage(state: AccountUi, onAction: (MainAction) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    DisposableEffect(context) {
        val window = (context as? android.app.Activity)?.window
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val previous = (window?.attributes?.flags ?: 0) and flag != 0
        window?.addFlags(flag)
        onDispose { if (!previous) window?.clearFlags(flag) }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { onAction(AccountAction.Enroll(it)) }
    }
    val page = state.page
    key(state.generation, page != null) {
        LazyColumn(modifier.imePadding(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("mbarani.ir", style = MaterialTheme.typography.labelLarge)
                        Text(page?.name?.ifBlank { null } ?: stringResource(R.string.bridge_account),
                            style = MaterialTheme.typography.headlineMedium)
                        Text(stringResource(R.string.account_policy), style = MaterialTheme.typography.bodySmall)
                        if (page != null || state.busy) OutlinedButton(onClick = { onAction(AccountAction.Logout) }) {
                            Text(stringResource(R.string.account_exit))
                        }
                    }
                }
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            }
            if (page == null) {
                item { AccountEntry(state, { picker.launch("text/*") }, onAction) }
                return@LazyColumn
            }
            item {
                Text(stringResource(R.string.account_plans), style = MaterialTheme.typography.titleLarge)
                TextButton(enabled = !state.busy, onClick = { onAction(AccountAction.Refresh) }) {
                    Text(stringResource(R.string.site_refresh))
                }
            }
            val subscriptions = page.orders.filter { it.status == "approved" && it.issued }
            if (subscriptions.isEmpty()) item { Text(stringResource(R.string.account_no_plans)) }
            items(subscriptions, key = { "s${it.id}" }) { order ->
                SubscriptionCard(order, state.meters[order.id], state.busy) { onAction(AccountAction.Usage(order.id)) }
            }
            item { Text(stringResource(R.string.account_history), style = MaterialTheme.typography.titleLarge) }
            if (page.orders.isEmpty()) item { Text(stringResource(R.string.account_none)) }
            items(page.orders, key = { "o${it.id}" }) { row ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("#${row.id}  ${row.title}", style = MaterialTheme.typography.titleMedium)
                        Text("${row.date}   ·   ${orderLabel(row.status)}")
                        Text(stringResource(R.string.site_price, NumberFormat.getIntegerInstance().format(row.amount)),
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            item {
                Text(stringResource(R.string.account_tickets), style = MaterialTheme.typography.titleLarge)
                page.preview?.let {
                    Text(stringResource(R.string.account_unread, it.count))
                    if (it.latest.isNotBlank()) Text(it.latest)
                }
                Text(stringResource(R.string.account_tickets_hold))
            }
        }
    }
}

@Composable
private fun AccountEntry(state: AccountUi, choose: () -> Unit, onAction: (MainAction) -> Unit) {
    var register by remember { mutableStateOf(false) }
    var mobile by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(false, true).forEach { mode ->
                FilterChip(register == mode, { register = mode; password = ""; mobile = "" },
                    { Text(stringResource(if (mode) R.string.account_register else R.string.account_login)) },
                    enabled = !state.busy)
            }
        }
        if (register) {
            Text(stringResource(R.string.account_locked))
            listOf(R.string.account_name, R.string.account_mobile, R.string.account_password, R.string.account_repeat).forEach {
                OutlinedTextField("", {}, Modifier.fillMaxWidth(), enabled = false, label = { Text(stringResource(it)) })
            }
            return@Column
        }
        OutlinedButton(onClick = choose, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(if (state.enrolled) R.string.account_ready else R.string.account_permit))
        }
        val allowed = state.enrolled && !state.busy
        OutlinedTextField(mobile, { mobile = it.take(16) }, Modifier.fillMaxWidth(), enabled = allowed,
            label = { Text(stringResource(R.string.account_mobile)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
        OutlinedTextField(password, { if (it.length <= 256) password = it }, Modifier.fillMaxWidth(),
            enabled = allowed, label = { Text(stringResource(R.string.account_password)) }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        Button(onClick = {
            val action = AccountAction.Login(mobile, password.toCharArray())
            password = ""
            mobile = ""
            onAction(action)
        }, enabled = allowed && password.isNotEmpty() && mobile.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.account_login))
        }
    }
}

@Composable
private fun orderLabel(status: String) = when (status) {
    "approved" -> stringResource(R.string.account_approved)
    "pending" -> stringResource(R.string.account_pending)
    "rejected" -> stringResource(R.string.account_rejected)
    else -> status
}

@Composable
private fun SubscriptionCard(order: PurchaseRow, meter: Meter?, busy: Boolean, load: () -> Unit) {
    val format = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(order.title.ifBlank { "#${order.id}" }, style = MaterialTheme.typography.titleMedium)
            Text(when {
                order.disabled || meter?.enabled == false -> stringResource(R.string.account_disabled)
                meter?.enabled == true -> stringResource(R.string.account_enabled)
                else -> order.provision
            })
            if (meter != null) {
                if (!meter.live) Text(stringResource(R.string.account_not_live))
                meter.used?.let { Text(stringResource(R.string.account_used, format.format(it / 1073741824.0))) }
                meter.remaining?.let { Text(stringResource(R.string.account_left, format.format(it / 1073741824.0))) }
                if (meter.expires.isNotBlank()) Text(stringResource(R.string.account_expiry, meter.expires))
            }
            if (!order.disabled) OutlinedButton(onClick = load, enabled = !busy) {
                Text(stringResource(R.string.account_usage))
            }
        }
    }
}
