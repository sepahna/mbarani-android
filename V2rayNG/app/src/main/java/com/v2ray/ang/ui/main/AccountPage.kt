package com.v2ray.ang.ui.main

import android.view.WindowManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.consumeWindowInsets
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
import com.v2ray.ang.handler.PersonalPage
import com.v2ray.ang.handler.PurchaseRow
import com.v2ray.ang.handler.RenewalRequest
import java.text.NumberFormat

@Composable
internal fun AccountPage(state: AccountUi, onAction: (MainAction) -> Unit, modifier: Modifier, contentPadding: PaddingValues, ordersOnly: Boolean = false) {
    AccountPrivacy(onAction)
    AccountContent(state,onAction,modifier,contentPadding,ordersOnly)
}

@Composable
internal fun AccountPrivacy(onAction: (MainAction) -> Unit) {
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
}
@Composable
private fun AccountContent(state: AccountUi, onAction: (MainAction) -> Unit, modifier: Modifier, contentPadding: PaddingValues, ordersOnly: Boolean) {
    val page = state.page
    key(state.generation, page != null) {
        LazyColumn(modifier.padding(contentPadding).consumeWindowInsets(contentPadding).imePadding(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("mbarani.ir", style = MaterialTheme.typography.labelLarge)
                        Text(page?.name?.ifBlank { null } ?: stringResource(R.string.bridge_account),
                            style = MaterialTheme.typography.headlineMedium)
                        Text(page?.mobile ?: stringResource(R.string.a6_policy), style = MaterialTheme.typography.bodySmall)
                        if (page != null) {
                            Text(stringResource(R.string.a8_summary,
                                page.orders.count { it.issued && !it.disabled && it.status == "approved" },
                                page.orders.count { it.waitingForService },
                                page.tickets.sumOf { it.unread }))
                        }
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
            if (!ordersOnly) {
            if (!ordersOnly && state.features.commerce) item {
                var name by remember(page.name) { mutableStateOf(page.name) }
                OutlinedTextField(name, { name = it.take(80) }, singleLine = true,
                    label = { Text(stringResource(R.string.a8_name)) })
                TextButton(enabled = !state.busy && name.trim().length >= 2 && name.trim() != page.name,
                    onClick = { onAction(AccountAction.Rename(name.trim())) }) {
                    Text(stringResource(R.string.a8_save))
                }
                OutlinedButton(enabled = !state.busy, onClick = { onAction(AccountAction.Wallet) }) {
                    Text(stringResource(R.string.a8_history))
                }
                state.history?.let { history ->
                    Text(stringResource(R.string.a8_balance, NumberFormat.getIntegerInstance().format(history.balance)))
                    if (history.charges.isEmpty()) Text(stringResource(R.string.site_empty))
                    history.charges.forEach { charge ->
                        Text(charge.date + " · " + orderLabel(charge.status) + " · " +
                            stringResource(R.string.site_price, NumberFormat.getIntegerInstance().format(charge.amount)))
                    }
                }
            }
            if (!ordersOnly) page.wallet?.let { balance ->
                item {
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text(stringResource(R.string.site_wallet), style=MaterialTheme.typography.labelLarge)
                            Text(stringResource(R.string.site_price, NumberFormat.getIntegerInstance().format(balance)),
                                style=MaterialTheme.typography.titleLarge,color=MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            if (!ordersOnly) {
                item { AccountEmailCard(page, state, onAction) }
                item { AccountMobileCard(page, state, onAction) }
                item { SupportTickets(state, onAction) {} }
            }
            }
            item {
                Text(stringResource(R.string.account_plans), style = MaterialTheme.typography.titleLarge)
                TextButton(enabled = !state.busy, onClick = { onAction(AccountAction.Refresh) }) {
                    Text(stringResource(R.string.site_refresh))
                }
            }
            val subscriptions = page.orders.filter { it.status == "approved" && it.issued }
            if (subscriptions.isEmpty()) item { Text(stringResource(R.string.account_no_plans)) }
            if (!ordersOnly) items(subscriptions, key = { "s${it.id}" }) { order ->
                var confirm by remember(order.id) { mutableStateOf(false) }
                var renew by remember(order.id) { mutableStateOf(false) }
                var showOrderGuide by remember(order.id) { mutableStateOf(false) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SubscriptionCard(order, state.meters[order.id], state.busy) { onAction(AccountAction.Usage(order.id)) }
                    if (!order.disabled && order.issued) {
                        val delivery = state.deliveryLinks[order.id]
                        OutlinedButton(enabled = !state.busy, onClick = {
                            if (delivery == null) onAction(AccountAction.OrderDelivery(order.id))
                            else onAction(MainAction.CopyText(delivery))
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(if (delivery == null) R.string.a8_get_link else R.string.a8_copy_link))
                        }
                        if (delivery != null) Row(
                            Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(onClick = { onAction(MainAction.ShowQRCodeText(delivery)) },
                                modifier = Modifier.weight(1f), enabled = !state.busy) {
                                Text(stringResource(R.string.a8_qr_link))
                            }
                            OutlinedButton(onClick = { onAction(MainAction.ShareText(delivery)) },
                                modifier = Modifier.weight(1f), enabled = !state.busy) {
                                Text(stringResource(R.string.a8_share_link))
                            }
                        }
                        TextButton(onClick = { showOrderGuide = true }) {
                            Text(stringResource(R.string.a8_order_guide))
                        }
                    }
                    if (state.features.renewal && !order.disabled && order.issued) OutlinedButton(
                        enabled = !state.busy, onClick = { renew = true }, modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.a8_renew)) }
                    if (state.features.commerce && !order.disabled) OutlinedButton(
                        enabled = !state.busy, onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.a8_import, order.id)) }
                }
                if (confirm) AlertDialog(onDismissRequest = { confirm = false },
                    text = { Text(stringResource(R.string.a8_confirm, order.id)) },
                    confirmButton = {
                        Button(onClick = {
                            confirm = false
                            onAction(AccountAction.ImportOrder(order.id))
                        }) { Text(stringResource(android.R.string.ok)) }
                    }, dismissButton = {
                        TextButton(onClick = { confirm = false }) { Text(stringResource(android.R.string.cancel)) }
                    })
                if (renew) RenewalDraft(order.id, state, onAction) { renew = false }
                if (showOrderGuide) AlertDialog(
                    onDismissRequest = { showOrderGuide = false },
                    title = { Text(stringResource(R.string.a8_order_guide_title)) },
                    text = { Text(stringResource(R.string.a8_order_guide_body)) },
                    confirmButton = {
                        TextButton(onClick = { showOrderGuide = false }) {
                            Text(stringResource(android.R.string.ok))
                        }
                    }
                )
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
        }
    }
}

@Composable
private fun RenewalDraft(orderId: Long, state: AccountUi, onAction: (MainAction) -> Unit, close: () -> Unit) {
    var wallet by remember(orderId) { mutableStateOf(false) }
    var note by remember(orderId) { mutableStateOf("") }
    var receipt by remember(orderId) { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { receipt = it }
    AlertDialog(
        onDismissRequest = { if (!state.busy) close() },
        title = { Text(stringResource(R.string.a8_renew)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.a8_renew_preview))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!wallet, { wallet = false }, { Text(stringResource(R.string.a8_card)) }, enabled = !state.busy)
                    FilterChip(wallet, { wallet = true }, { Text(stringResource(R.string.a8_wallet)) }, enabled = !state.busy)
                }
                if (wallet) {
                    Text(stringResource(R.string.a8_wallet))
                } else {
                    OutlinedTextField(note, { note = it.take(128) }, enabled = !state.busy,
                        label = { Text(stringResource(R.string.a8_reference)) })
                    OutlinedButton(onClick = { picker.launch("image/*") }, enabled = !state.busy) {
                        Text(stringResource(R.string.a8_choose))
                    }
                    receipt?.let {
                        AsyncImage(it, stringResource(R.string.a8_choose), Modifier.fillMaxWidth().height(120.dp))
                        TextButton(onClick = { receipt = null }, enabled = !state.busy) {
                            Text(stringResource(R.string.a8_remove))
                        }
                    }
                }
                state.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(enabled = !state.busy && (wallet || note.trim().length >= 4 || receipt != null), onClick = {
                onAction(AccountAction.Renew(orderId, RenewalRequest(
                    java.util.UUID.randomUUID().toString(), wallet, note.trim(), if (wallet) null else receipt)))
                close()
            }) { Text(stringResource(R.string.a8_submit_order)) }
        },
        dismissButton = { TextButton(enabled = !state.busy, onClick = close) {
            Text(stringResource(android.R.string.cancel))
        } },
    )
}

@Composable
private fun AccountMobileCard(page: PersonalPage, state: AccountUi, onAction: (MainAction) -> Unit) {
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.site_mobile_verification),style=MaterialTheme.typography.titleMedium)
            Text(page.mobile.ifBlank { "—" },style=MaterialTheme.typography.bodyMedium)
            Text(stringResource(if(page.mobileVerified) R.string.site_mobile_verified_status else R.string.site_mobile_unverified_status),
                color=if(page.mobileVerified) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            if(!page.mobileVerified) {
                if(state.features.smsVerification) {
                    OutlinedTextField(password,{password=it.take(256)},Modifier.fillMaxWidth(),enabled=!state.busy,
                        label={Text(stringResource(R.string.account_password))},singleLine=true,
                        visualTransformation=PasswordVisualTransformation(),
                        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password))
                    OutlinedButton(onClick={onAction(AccountAction.MobileCode(password.toCharArray()));password=""},
                        enabled=!state.busy && password.isNotEmpty(),modifier=Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.site_mobile_send_code))
                    }
                    OutlinedTextField(code,{code=it.filter(Char::isDigit).take(6)},Modifier.fillMaxWidth(),enabled=!state.busy,
                        label={Text(stringResource(R.string.a6_code))},singleLine=true,
                        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.NumberPassword))
                    Button(onClick={onAction(AccountAction.MobileVerify(code))},enabled=!state.busy && code.length in 4..6,
                        modifier=Modifier.fillMaxWidth()) { Text(stringResource(R.string.site_mobile_verify)) }
                } else Text(stringResource(R.string.site_mobile_unavailable),style=MaterialTheme.typography.bodySmall)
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
    var lastName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var resetMethod by remember { mutableStateOf("sms") }
    var show by remember { mutableStateOf(false) }
    val login = mode == "login"
    val active = !state.busy
    val enabled = login || if (mode=="register") state.features.register
        else if (resetMethod=="email") state.features.emailReset else state.features.reset
    val valid = runCatching { com.v2ray.ang.handler.OwnerPermit.normalize(mobile) }.isSuccess
    val validEmail = com.v2ray.ang.handler.AccountEmailRules.valid(email)
    fun switch(next: String) {
        mode = next
        password = ""
        repeat = ""
        code = ""
        email = ""
        show = false
    }
    fun submit(op: String) {
        onAction(AccountAction.Submit(op,mobile,password.toCharArray(),code,name,email,lastName))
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
        if (mode=="reset") Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilterChip(resetMethod=="sms",{resetMethod="sms"},{Text(stringResource(R.string.a6_sms_method))},enabled=active)
            FilterChip(resetMethod=="email",{resetMethod="email"},{Text(stringResource(R.string.a61_email_method))},enabled=active)
        }
        if (!enabled) {
            Text(stringResource(if (mode=="reset" && resetMethod=="email") R.string.a61_email_off else R.string.a6_sms_off))
            return@Column
        }
        if (mode=="register") {
            OutlinedTextField(name,{name=it.take(90)},Modifier.fillMaxWidth(),
                label={Text(stringResource(R.string.account_name))},enabled=active,singleLine=true)
            OutlinedTextField(lastName,{lastName=it.take(90)},Modifier.fillMaxWidth(),
                label={Text(stringResource(R.string.site_last_name))},enabled=active,singleLine=true)
            OutlinedTextField(email,{email=it.take(190)},Modifier.fillMaxWidth(),
                isError=email.isNotEmpty() && !validEmail,label={Text(stringResource(R.string.a61_email_optional))},
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Email),enabled=active,singleLine=true)
        }
        OutlinedTextField(mobile,{mobile=it.take(16)},Modifier.fillMaxWidth(),enabled=active,
            isError=mobile.isNotEmpty() && !valid,label={Text(stringResource(R.string.account_mobile))},
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone),singleLine=true)
        if (mode=="reset" && resetMethod=="email") OutlinedTextField(email,{email=it.take(190)},Modifier.fillMaxWidth(),
            enabled=active,isError=email.isNotEmpty() && !validEmail,label={Text(stringResource(R.string.a61_email))},
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Email),singleLine=true)
        if (mode=="reset") {
            OutlinedButton(onClick={
                if (mode=="register") submit("register-code")
                else if (resetMethod=="sms") submit("forgot")
                else onAction(AccountAction.Submit("email-request",mobile,charArrayOf(),"",name,email))
            },enabled=active && valid && (mode!="reset" || resetMethod!="email" || validEmail)) {
                Text(stringResource(if(mode=="reset" && resetMethod=="email") R.string.a61_send_email else R.string.a6_send))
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
            Text(stringResource(if(mode=="register") R.string.site_verification_optional else R.string.a6_hint),
                style=MaterialTheme.typography.bodySmall)
        }
        Button(onClick={
            if(mode=="reset" && resetMethod=="email")
                onAction(AccountAction.Submit("email-reset",mobile,password.toCharArray(),code,name,email))
            else submit(mode)
            password = ""
            repeat = ""
            show = false
        },enabled=active && valid && password.isNotEmpty() &&
            (login || if(mode=="register") password==repeat && password.length>=8 &&
                password.toByteArray().size<=72 && (email.isBlank() || validEmail)
                else if(resetMethod=="email")
                    com.v2ray.ang.handler.AccountEmailRules.resetReady(email,code,password,repeat)
                else code.length>=4 && password==repeat && password.length>=8 && password.toByteArray().size<=72),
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
private fun AccountEmailCard(page: PersonalPage, state: AccountUi, onAction: (MainAction) -> Unit) {
    var email by remember(page.email) { mutableStateOf(page.email) }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    val validEmail = com.v2ray.ang.handler.AccountEmailRules.valid(email)
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.a61_email_profile),style=MaterialTheme.typography.titleMedium)
            Text(stringResource(if(page.emailVerified) R.string.a61_email_verified_status else R.string.a61_email_unverified_status),
                color=if(page.emailVerified) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            OutlinedTextField(email,{email=it.take(190)},Modifier.fillMaxWidth(),enabled=!state.busy,
                label={Text(stringResource(R.string.a61_email))},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Email),
                isError=email.isNotEmpty() && !validEmail,singleLine=true)
            OutlinedTextField(password,{password=it.take(256)},Modifier.fillMaxWidth(),enabled=!state.busy,
                label={Text(stringResource(R.string.account_password))},singleLine=true,
                visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password))
            OutlinedButton(onClick={
                onAction(AccountAction.EmailCode(email,password.toCharArray()))
                password=""
            },enabled=!state.busy && validEmail && password.isNotEmpty(),modifier=Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.a61_send_email))
            }
            OutlinedTextField(code,{code=it.filter(Char::isDigit).take(6)},Modifier.fillMaxWidth(),enabled=!state.busy,
                label={Text(stringResource(R.string.a6_code))},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.NumberPassword),singleLine=true)
            Button(onClick={onAction(AccountAction.EmailVerify(email,code))},enabled=!state.busy && validEmail && code.length==6,
                modifier=Modifier.fillMaxWidth()) { Text(stringResource(R.string.a61_verify_email)) }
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
    val used = meter?.used?.takeIf { it >= 0 }
    val remaining = meter?.remaining?.takeIf { it >= 0 }
    val total = if (used != null && remaining != null && used <= Long.MAX_VALUE - remaining && used + remaining > 0)
        used + remaining else null
    val progress = if (total != null) (used!!.toDouble() / total).toFloat().coerceIn(0f, 1f) else null
    val planBytes = order.volumeGb?.takeIf { it > 0 }?.let { (it * 1073741824.0).toLong() }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(order.title.ifBlank { stringResource(R.string.a8_order_title, order.id) },
                    style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                AssistChip(onClick = {}, label = { Text(when {
                    order.disabled || meter?.enabled == false -> stringResource(R.string.account_disabled)
                    meter?.enabled == true -> stringResource(R.string.account_enabled)
                    order.waitingForService -> stringResource(R.string.account_pending)
                    else -> order.provision
                }) })
            }
            Text(stringResource(R.string.a8_order_meta, order.id,
                stringResource(R.string.site_price, NumberFormat.getIntegerInstance().format(order.amount))),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            order.volumeGb?.let { volume ->
                if (volume > 0) Text(stringResource(R.string.site_gb, format.format(volume)),
                    style = MaterialTheme.typography.labelLarge)
            }
            if (progress != null) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.a8_usage_summary, format.format(used!! / 1073741824.0),
                    format.format(remaining!! / 1073741824.0)), style = MaterialTheme.typography.bodySmall)
            } else if (planBytes != null) {
                Text(stringResource(R.string.a8_plan_quota, format.format(planBytes / 1073741824.0)),
                    style = MaterialTheme.typography.bodySmall)
            }
            Text(when {
                order.disabled || meter?.enabled == false -> stringResource(R.string.account_disabled)
                meter?.enabled == true -> stringResource(R.string.account_enabled)
                order.waitingForService -> stringResource(R.string.account_pending)
                else -> order.provision
            })
            if (meter != null) {
                if (!meter.live) Text(stringResource(R.string.account_not_live))
                used?.let { Text(stringResource(R.string.account_used, format.format(it / 1073741824.0))) }
                remaining?.let { Text(stringResource(R.string.account_left, format.format(it / 1073741824.0))) }
                if (meter.expires.isNotBlank()) Text(stringResource(R.string.account_expiry, meter.expires))
            }
            if (!order.disabled && order.issued) OutlinedButton(onClick = load, enabled = !busy) {
                Text(stringResource(R.string.account_usage))
            }
        }
    }
}
