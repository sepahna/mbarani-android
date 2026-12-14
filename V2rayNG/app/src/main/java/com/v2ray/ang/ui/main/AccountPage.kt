package com.v2ray.ang.ui.main

import android.view.WindowManager
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.input.VisualTransformation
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
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) onAction(AccountAction.Restore)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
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
                        Text(page?.mobile ?: stringResource(R.string.a6_policy), style = MaterialTheme.typography.bodySmall)
                        if (page?.role == "admin") Text(stringResource(R.string.a6_admin))
                        if (page != null || state.retry) OutlinedButton(onClick = { onAction(AccountAction.Logout) }) {
                            Text(stringResource(R.string.a6_exit))
                        }
                    }
                }
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.info?.let { Text(stringResource(it),color = MaterialTheme.colorScheme.primary) }
                state.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            }
            if (page == null) {
                if (state.retry) item {
                    Button(onClick = { onAction(AccountAction.Restore) },enabled = !state.busy) { Text(stringResource(R.string.site_refresh)) }
                } else item { AccountEntry(state,onAction) }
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
                if (page.tickets.isEmpty()) Text(stringResource(R.string.a6_empty))
            }
            items(page.tickets,key = { "t${it.id}" }) { ticket ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text(ticket.subject,style=MaterialTheme.typography.titleMedium)
                        Text("#${ticket.id}  ·  ${ticket.status}")
                        TextButton(onClick={ onAction(AccountAction.Messages(ticket.id)) },enabled=!state.busy) {
                            Text(stringResource(R.string.a6_thread))
                        }
                        state.thread?.takeIf { it.first == ticket.id }?.second?.forEach { msg ->
                            HorizontalDivider()
                            Text(stringResource(if (msg.staff) R.string.bridge_support else R.string.a6_you) + "  ·  " + msg.day,
                                style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                            Text(msg.body.ifBlank { stringResource(R.string.a6_attachment) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountEntry(state: AccountUi, onAction: (MainAction) -> Unit) {
    var mode by remember { mutableStateOf("login") }
    var mobile by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    val login = mode == "login"
    val active = !state.busy
    val enabled = login || if (mode=="register") state.features.register else state.features.reset
    val valid = runCatching { com.v2ray.ang.handler.OwnerPermit.normalize(mobile) }.isSuccess
    fun switch(next: String) {
        mode = next
        password = ""
        repeat = ""
        code = ""
        show = false
    }
    fun submit(op: String) {
        onAction(AccountAction.Submit(op,mobile,password.toCharArray(),code,name))
        password = ""
        repeat = ""
        show = false
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(login,{switch("login")},{Text(stringResource(R.string.account_login))},enabled=active)
            FilterChip(mode=="register",{switch("register")},{Text(stringResource(R.string.account_register))},enabled=active)
        }
        if (mode=="reset") Text(stringResource(R.string.a6_reset),style=MaterialTheme.typography.titleLarge)
        if (!enabled) {
            Text(stringResource(R.string.a6_sms_off))
            return@Column
        }
        if (mode=="register") OutlinedTextField(name,{name=it.take(90)},Modifier.fillMaxWidth(),
            label={Text(stringResource(R.string.account_name))},enabled=active,singleLine=true)
        OutlinedTextField(mobile,{mobile=it.take(16)},Modifier.fillMaxWidth(),enabled=active,
            isError=mobile.isNotEmpty() && !valid,label={Text(stringResource(R.string.account_mobile))},
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone),singleLine=true)
        if (!login) {
            OutlinedButton(onClick={submit(if(mode=="register") "register-code" else "forgot")},enabled=active && valid) {
                Text(stringResource(R.string.a6_send))
            }
            OutlinedTextField(code,{code=it.filter(Char::isDigit).take(10)},Modifier.fillMaxWidth(),
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.NumberPassword),singleLine=true,
                enabled=active,label={Text(stringResource(R.string.a6_code))})
        }
        val mask = if (show) VisualTransformation.None else PasswordVisualTransformation()
        OutlinedTextField(password,{if(it.length<=256)password=it},Modifier.fillMaxWidth(),enabled=active,
            label={Text(stringResource(R.string.account_password))},singleLine=true,
            trailingIcon={TextButton(onClick={show=!show}){Text(stringResource(if(show) R.string.a6_hide else R.string.a6_show))}},
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),visualTransformation=mask)
        if (!login) {
            OutlinedTextField(repeat,{repeat=it.take(256)},Modifier.fillMaxWidth(),enabled=active,
                label={Text(stringResource(R.string.account_repeat))},singleLine=true,isError=repeat.isNotEmpty() && repeat!=password,
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),visualTransformation=mask)
            Text(stringResource(R.string.a6_hint),style=MaterialTheme.typography.bodySmall)
        }
        Button(onClick={submit(mode)},enabled=active && valid && password.isNotEmpty() &&
            (login || (code.length>=4 && password==repeat && password.length>=8 && password.toByteArray().size<=72)),
            modifier=Modifier.fillMaxWidth()) {
            Text(stringResource(when(mode) {
                "register" -> R.string.account_register
                "reset" -> R.string.a6_reset
                else -> R.string.account_login
            }))
        }
        if(login) TextButton(onClick={switch("reset")},enabled=active){Text(stringResource(R.string.a6_reset))}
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
