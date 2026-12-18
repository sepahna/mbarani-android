package com.v2ray.ang.ui.main

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.v2ray.ang.R
import com.v2ray.ang.handler.SiteCatalog
import com.v2ray.ang.handler.SiteText
import java.text.NumberFormat

internal data class CatalogState(val data: SiteCatalog? = null, val loading: Boolean = false, val failed: Boolean = false)
internal data class ReadCatalog(val force: Boolean) : MainAction

@Composable
private fun SiteCopy(item: SiteText) {
    if (item.title.isNotBlank()) Text(item.title, style = MaterialTheme.typography.titleMedium)
    if (item.body.isNotBlank()) Text(item.body, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun SitePage(
    tab: Int,
    state: CatalogState,
    onAction: (MainAction) -> Unit,
    modifier: Modifier,
    account: AccountUi = AccountUi(),
    onAccountAction: (MainAction) -> Unit = {},
    onOpenAccount: () -> Unit = {},
) {
    val data = state.data
    var channelOpen by remember { mutableStateOf(false) }
    if (channelOpen) ChannelDialog { channelOpen = false }
    val browser = androidx.compose.ui.platform.LocalUriHandler.current
    var linkError by remember { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    val category = selected?.takeIf { data?.categories?.containsKey(it) == true }
    LaunchedEffect(tab) { if (tab != 2) onAction(ReadCatalog(false)) }
    key(tab) {
        LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(stringResource(when (tab) {
                    1 -> R.string.bridge_services
                    2 -> R.string.bridge_account
                    else -> R.string.bridge_support
                }), style = MaterialTheme.typography.headlineSmall)
                if (tab == 2) {
                    Text(stringResource(R.string.site_account_pending))
                } else {
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton(onClick = {
                            channelOpen = true
                        }) { Text(stringResource(R.string.a7_channel)) }
                        if (tab == 3) TextButton(onClick = {
                            linkError = runCatching { browser.openUri("https://mbarani.ir/tickets") }.isFailure
                        }) { Text(stringResource(R.string.a7_web_ticket)) }
                    }
                    if (linkError) Text(stringResource(R.string.a7_browser_error))
                    if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (state.failed || data?.incomplete == true) {
                        Text(stringResource(if (state.failed) R.string.site_failed else R.string.site_partial),
                            color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { onAction(ReadCatalog(true)) }, enabled = !state.loading) {
                        Text(stringResource(R.string.site_refresh))
                    }
                }
            }
            if (tab == 2) return@LazyColumn
            if (tab == 3) {
                item { SupportTickets(account, onAccountAction, onOpenAccount) }
                item { Text(stringResource(R.string.site_help_title), style = MaterialTheme.typography.titleLarge) }
                if (data == null) {
                    item { Text(stringResource(if (state.failed) R.string.site_failed else R.string.site_loading_help)) }
                } else {
                    items(data.help) { text ->
                        OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) { SiteCopy(text) } }
                    }
                }
                return@LazyColumn
            }
            if (data == null) return@LazyColumn
            if (data.banners.isNotEmpty()) item {
                val pager = rememberPagerState { data.banners.size }
                Card(Modifier.fillMaxWidth()) {
                    HorizontalPager(state = pager, key = { data.banners[it].path }) { index ->
                        val banner = data.banners[index]
                        Column(Modifier.fillMaxWidth()) {
                            banner.bytes?.let {
                                AsyncImage(it, banner.caption.title.ifBlank { "mbarani.ir" },
                                    Modifier.fillMaxWidth().height(160.dp))
                            }
                            Column(Modifier.padding(12.dp)) {
                                SiteCopy(banner.caption)
                                Text("${index + 1} / ${data.banners.size}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            items(data.notices) { notice ->
                ElevatedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) { SiteCopy(notice) } }
            }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(category == null, { selected = null }, { Text(stringResource(R.string.site_all)) })
                    data.categories.forEach { (id, name) ->
                        key(id) { FilterChip(category == id, { selected = id }, { Text(name) }) }
                    }
                }
                Text(stringResource(R.string.site_read_only), style = MaterialTheme.typography.bodySmall)
            }
            val visible = data.plans.filter { category == null || category == it.category }
            if (visible.isEmpty()) item { Text(stringResource(R.string.site_empty)) }
            items(visible, key = { it.id }) { plan ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(data.categories.getValue(plan.category), style = MaterialTheme.typography.labelMedium)
                        Text(plan.name, style = MaterialTheme.typography.titleMedium)
                        if (plan.volume != "0") Text(stringResource(R.string.site_gb, plan.volume))
                        if (plan.days > 0) Text(stringResource(R.string.site_days, plan.days))
                        if (plan.devices > 0) Text(stringResource(R.string.site_users, plan.devices))
                        Text(stringResource(R.string.site_price, NumberFormat.getIntegerInstance().format(plan.price)),
                            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        if (!plan.available) Text(stringResource(R.string.site_unavailable))
                        else CheckoutDraft(plan, account, onAccountAction)
                    }
                }
            }
        }
    }
}

@Composable
private fun SupportTickets(state: AccountUi, onAction: (MainAction) -> Unit, onOpenAccount: () -> Unit) {
    val page = state.page
    var subject by remember(state.generation) { mutableStateOf("") }
    var newMessage by remember(state.generation) { mutableStateOf("") }
    var target by remember { mutableStateOf<Long?>(null) }
    var reply by remember(target) { mutableStateOf("") }
    state.preview?.let { (name, bytes) ->
        val close = { onAction(AccountAction.CloseFile) }
        AlertDialog(onDismissRequest = close, title = { Text(name) }, text = {
            if (name.endsWith(".txt", ignoreCase = true)) {
                Text(remember(bytes) { bytes.decodeToString(0, minOf(65536, bytes.size)) },
                    Modifier.verticalScroll(rememberScrollState()))
            } else {
                var failed by remember(bytes) { mutableStateOf(false) }
                if (failed) Text(stringResource(R.string.site_failed))
                else AsyncImage(bytes, name, Modifier.fillMaxWidth().height(300.dp),
                    onError = { failed = true })
            }
        }, confirmButton = { TextButton(onClick = close) { Text(stringResource(android.R.string.ok)) } })
    }
    var attachment by remember(target) { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { attachment = it }
    LaunchedEffect(page,state.busy) {
        if (!state.busy && page == null && state.error != null) target=null
        if (!state.busy && page!=null && attachment!=null && state.thread==null && state.error==null) {
            target?.takeIf { id -> page.tickets.any { it.id==id } }?.let { onAction(AccountAction.Messages(it)) }
        }
    }
    LaunchedEffect(state.info,state.busy) {
        if (!state.busy && state.info == R.string.site_ticket_sent) { reply=""; attachment=null }
        if (!state.busy && state.info == R.string.site_ticket_created) { subject=""; newMessage="" }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.account_tickets), style = MaterialTheme.typography.titleLarge)
            val unread = page?.tickets?.sumOf { it.unread } ?: 0
            if (unread > 0) Text(stringResource(R.string.site_ticket_unread, unread),
                style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
        }
        when {
            state.busy && page == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            page == null -> {
                Text(stringResource(R.string.site_tickets_sign_in))
                Button(onClick = onOpenAccount) { Text(stringResource(R.string.account_login)) }
                state.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            }
            else -> {
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.site_ticket_new),style=MaterialTheme.typography.titleMedium)
                        val subscriptions = page.orders.filter { it.issued && !it.disabled && it.status == "approved" }
                        if (subscriptions.isNotEmpty()) {
                            var expanded by remember { mutableStateOf(false) }
                            Box {
                                TextButton(enabled = !state.busy && subject.isBlank() && newMessage.isBlank(),
                                    onClick = { expanded = true }) { Text(stringResource(R.string.a7_traffic)) }
                                DropdownMenu(expanded, { expanded = false }) {
                                    subscriptions.forEach { order ->
                                        val label = "#${order.id} · ${order.title}"
                                        val volume = when (val gb = order.volumeGb) {
                                            null -> ""
                                            0.0 -> stringResource(R.string.a7_unlimited)
                                            else -> stringResource(R.string.a7_volume, NumberFormat.getNumberInstance().format(gb))
                                        }
                                        val title = stringResource(R.string.a7_subject, order.id.toString())
                                        val draft = stringResource(R.string.a7_draft, label, volume)
                                        DropdownMenuItem(text = { Text(label + volume) }, onClick = {
                                            subject = title
                                            newMessage = draft
                                            expanded = false
                                        })
                                    }
                                }
                            }
                        }
                        OutlinedTextField(subject,{subject=it.take(200)},Modifier.fillMaxWidth(),
                            enabled=!state.busy,singleLine=true,label={Text(stringResource(R.string.site_ticket_subject))})
                        OutlinedTextField(newMessage,{newMessage=it.take(4000)},Modifier.fillMaxWidth(),
                            enabled=!state.busy,label={Text(stringResource(R.string.site_ticket_message))},minLines=3)
                        Button(onClick={onAction(AccountAction.TicketCreate(subject,newMessage))},
                            enabled=!state.busy && subject.trim().length>=3 && newMessage.trim().length>=2,
                            modifier=Modifier.fillMaxWidth()) { Text(stringResource(R.string.site_ticket_create)) }
                    }
                }
                state.info?.let { Text(stringResource(it), color=MaterialTheme.colorScheme.primary) }
                if (page.tickets.isEmpty()) Text(stringResource(R.string.a6_empty))
                page.tickets.forEach { ticket ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(ticket.subject, style = MaterialTheme.typography.titleMedium)
                        if(ticket.unread>0) Text(stringResource(R.string.site_ticket_unread,ticket.unread),
                            color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.labelMedium)
                        val status = supportTicketStatusResource(ticket.status)
                        Text("#${ticket.id} · ${stringResource(status)}", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { target=ticket.id; onAction(AccountAction.Messages(ticket.id)) }, enabled = !state.busy) {
                            Text(stringResource(R.string.a6_thread))
                        }
                        state.thread?.takeIf { it.first == ticket.id }?.second?.forEach { message ->
                            HorizontalDivider()
                            Text(
                                stringResource(if (message.staff) R.string.bridge_support else R.string.a6_you) + " · " + message.day,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if(message.body.isNotBlank()) Text(message.body)
                            if (message.attachment.isNotBlank()) {
                                TextButton(enabled = !state.busy && message.messageId > 0, onClick = {
                                    onAction(AccountAction.OpenFile(ticket.id, message.messageId))
                                }) { Text(message.attachment) }
                            }
                        }
                        if(ticket.status!="closed" && target==ticket.id && state.thread?.first==ticket.id) {
                            OutlinedTextField(reply,{reply=it.take(4000)},Modifier.fillMaxWidth(),enabled=!state.busy,
                                label={Text(stringResource(R.string.site_ticket_reply))},minLines=2)
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick={picker.launch(arrayOf("image/png","image/jpeg","text/plain"))},enabled=!state.busy) {
                                    Text(stringResource(R.string.site_ticket_attach))
                                }
                                if (attachment != null) TextButton(enabled = !state.busy, onClick = { attachment = null }) {
                                    Text(stringResource(R.string.a7_remove))
                                }
                            }
                            attachment?.let { uri ->
                                AsyncImage(model=uri, contentDescription=stringResource(R.string.site_ticket_attach),
                                    modifier=Modifier.fillMaxWidth().heightIn(max=240.dp))
                            }
                            Button(onClick={
                                onAction(AccountAction.TicketReply(ticket.id,reply,attachment))

                            },enabled=!state.busy && (reply.isNotBlank() || attachment!=null),modifier=Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.site_ticket_send_reply))
                            }
                        }
                    }
                }
                }
            }
        }
        if (state.error != null && page != null) Text(stringResource(state.error), color = MaterialTheme.colorScheme.error)
    }
}

internal fun supportTicketStatusResource(status: String): Int = when (status.lowercase()) {
    "open", "pending" -> R.string.site_ticket_open
    "closed" -> R.string.site_ticket_closed
    "answered", "replied", "in_progress" -> R.string.site_ticket_answered
    else -> R.string.site_ticket_status_unknown
}
