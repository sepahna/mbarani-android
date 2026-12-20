package com.v2ray.ang.ui.main

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.v2ray.ang.R
import com.v2ray.ang.ui.compose.LocalDarkTheme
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
    onSelectTab: (Int) -> Unit = {},
) {
    val data = state.data
    var channelOpen by remember { mutableStateOf(false) }
    if (channelOpen) ChannelDialog { channelOpen = false }
    val browser = androidx.compose.ui.platform.LocalUriHandler.current
    var linkError by remember { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    val category = selected?.takeIf { data?.categories?.containsKey(it) == true }
    LaunchedEffect(tab) { onAction(ReadCatalog(false)) }
    if (tab == 1) {
        SiteHomePage(state, onAction, onSelectTab, modifier, onOpenChannel = { channelOpen = true })
        return
    }
    key(tab) {
        LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(stringResource(R.string.site_plans), style = MaterialTheme.typography.headlineSmall)
                if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (state.failed || data?.incomplete == true) {
                    Text(stringResource(if (state.failed) R.string.site_failed else R.string.site_partial),
                        color = MaterialTheme.colorScheme.error)
                }
                if (linkError) Text(stringResource(R.string.site_website_link_error), color = MaterialTheme.colorScheme.error)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { channelOpen = true }) { Text(stringResource(R.string.a7_channel)) }
                    TextButton(onClick = {
                        linkError = runCatching { browser.openUri("https://mbarani.ir/plans#compare") }.isFailure
                    }) { Text(stringResource(R.string.site_compare_plans)) }
                    TextButton(onClick = {
                        linkError = runCatching { browser.openUri("https://mbarani.ir/#apps") }.isFailure
                    }) { Text(stringResource(R.string.site_compatible_apps)) }
                    TextButton(onClick = { onAction(ReadCatalog(true)) }, enabled = !state.loading) {
                        Text(stringResource(R.string.site_refresh))
                    }
                }
            }
            if (data == null) return@LazyColumn
            items(data.notices, key = { it.title + it.body }) { notice ->
                ElevatedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) { SiteCopy(notice) } }
            }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(category == null, { selected = null }, { Text(stringResource(R.string.site_all)) })
                    data.categories.forEach { (id, name) ->
                        key(id) {
                            val badge = data.categoryBadges[id]
                            FilterChip(category == id, { selected = id }, {
                                Text(if (badge.isNullOrBlank()) name else "$name · $badge")
                            })
                        }
                    }
                }
                Text(stringResource(R.string.site_read_only), style = MaterialTheme.typography.bodySmall)
            }
            val visible = data.plans.filter { category == null || category == it.category }
            if (visible.isEmpty()) item { Text(stringResource(R.string.site_empty)) }
            items(visible, key = { it.id }) { plan ->
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(
                        Modifier.fillMaxWidth()
                            .background(Brush.linearGradient(listOf(
                                BaraniSitePalette.teal.copy(alpha = if (LocalDarkTheme.current) 0.13f else 0.09f),
                                MaterialTheme.colorScheme.surface,
                                BaraniSitePalette.sky.copy(alpha = if (LocalDarkTheme.current) 0.10f else 0.06f),
                            )))
                            .padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(data.categories.getValue(plan.category), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary)
                        data.categoryBadges[plan.category]?.takeIf { it.isNotBlank() }?.let {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                        Text(plan.name, style = MaterialTheme.typography.titleMedium)
                        if (plan.description.isNotBlank()) Text(plan.description, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (plan.volume != "0") Text(stringResource(R.string.site_gb, plan.volume))
                        if (plan.days > 0) Text(stringResource(R.string.site_days, plan.days))
                        if (plan.devices > 0) Text(stringResource(R.string.site_users, plan.devices))
                        if (plan.discountTitle.isNotBlank()) Text(plan.discountTitle, color = MaterialTheme.colorScheme.tertiary,
                            style = MaterialTheme.typography.labelMedium)
                        plan.originalPrice?.takeIf { it > plan.price }?.let {
                            Text(stringResource(R.string.site_old_price, NumberFormat.getIntegerInstance().format(it)),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(stringResource(R.string.site_price, NumberFormat.getIntegerInstance().format(plan.price)),
                            style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold)
                        if (!plan.available) Text(stringResource(R.string.site_unavailable))
                        else if (account.features.checkout) CheckoutDraft(plan, account, onAccountAction)
                        else SitePrimaryButton(stringResource(R.string.a8_checkout), Modifier.fillMaxWidth()) {
                            onOpenAccount()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SiteHomePage(
    state: CatalogState,
    onAction: (MainAction) -> Unit,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier,
    onOpenChannel: () -> Unit,
) {
    val data = state.data
    val browser = LocalUriHandler.current
    var linkError by remember { mutableStateOf(false) }
    var expandedFaq by rememberSaveable { mutableStateOf<String?>(null) }
    var leaderboardPeriod by rememberSaveable { mutableStateOf("month") }
    var playingStory by rememberSaveable { mutableStateOf<String?>(null) }
    val story = data?.stories?.firstOrNull { it.id == playingStory }
    story?.mediaUrl?.let { url ->
        ChannelPlayback(url, { playingStory = null }) {
            playingStory = null
            if (runCatching { browser.openUri(url) }.isFailure) linkError = true
        }
    }
    fun open(item: com.v2ray.ang.handler.SiteQuickAccess) {
        when (item.id.lowercase()) {
            "plans" -> onSelectTab(2)
            "orders" -> onSelectTab(3)
            "account", "wallet", "tickets" -> onSelectTab(4)
            "channel" -> onOpenChannel()
            else -> {
                val url = when (item.action) {
                    "iframe" -> item.iframeUrl.takeIf {
                        it == "https://uptime.baranix.ir/status/all"
                    }
                    "link" -> item.href.takeIf { it.startsWith("/") && !it.startsWith("//") }
                        ?.let { "https://mbarani.ir$it" }
                    else -> null
                }
                linkError = url == null || runCatching { browser.openUri(url) }.isFailure
            }
        }
    }
    LazyColumn(modifier.imePadding(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column {
                    Text(stringResource(R.string.site_domain), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.site_home), style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.site_home_subtitle), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { onAction(ReadCatalog(true)) }, enabled = !state.loading) {
                    Text(stringResource(R.string.site_refresh))
                }
            }
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.failed || data?.incomplete == true) {
                Text(stringResource(if (state.failed) R.string.site_failed else R.string.site_partial),
                    color = MaterialTheme.colorScheme.error)
            }
            if (linkError) Text(stringResource(R.string.site_website_link_error), color = MaterialTheme.colorScheme.error)
        }
        if (data == null) {
            item { Text(stringResource(if (state.failed) R.string.site_failed else R.string.site_loading_help)) }
            return@LazyColumn
        }
        if (data.homeNotices.isNotEmpty()) item {
            data.homeNotices.forEach { notice ->
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SiteCopy(notice)
                    }
                }
            }
        }
        if (data.stories.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.site_stories), style = MaterialTheme.typography.titleLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    data.stories.forEach { item ->
                        OutlinedCard(Modifier.width(184.dp).clickable {
                            if (item.mediaUrl != null) playingStory = item.id
                            else if (item.coverUrl != null && runCatching { browser.openUri(item.coverUrl) }.isFailure) linkError = true
                        }) {
                            Column {
                                item.coverUrl?.let { AsyncImage(it, item.title, Modifier.fillMaxWidth().height(112.dp)) }
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                                    if (item.body.isNotBlank()) Text(item.body, style = MaterialTheme.typography.bodySmall, maxLines = 3)
                                    if (item.mediaUrl != null) Text(stringResource(R.string.a8_media),
                                        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (data.banners.isNotEmpty()) item {
            val pager = rememberPagerState { data.banners.size }
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column {
                    HorizontalPager(state = pager, key = { data.banners[it].path }) { index ->
                        val banner = data.banners[index]
                        Column(Modifier.fillMaxWidth()) {
                            banner.bytes?.let {
                                AsyncImage(it, banner.caption.title.ifBlank { stringResource(R.string.site_domain) },
                                    Modifier.fillMaxWidth().height(164.dp))
                            }
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                SiteCopy(banner.caption)
                                SitePrimaryButton(stringResource(R.string.site_plan_shortcut), Modifier.fillMaxWidth()) {
                                    onSelectTab(2)
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.Center) {
                        repeat(data.banners.size) { index ->
                            Box(Modifier.padding(horizontal = 3.dp).size(if (pager.currentPage == index) 16.dp else 6.dp, 6.dp)
                                .clip(RoundedCornerShape(50)).background(if (pager.currentPage == index)
                                    MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
                        }
                    }
                }
            }
        }
        items(data.notices, key = { "notice:${it.title}:${it.body}" }) { notice ->
            ElevatedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) { SiteCopy(notice) } }
        }
        data.quickSections.forEach { section ->
            item(key = "section:${section.id}") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(section.title, style = MaterialTheme.typography.titleLarge)
                val columns = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 375)
                    minOf(section.columns, 3) else section.columns.coerceAtMost(4)
                    section.items.chunked(columns).forEach { rowItems ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            rowItems.forEach { item ->
                                key(item.id) { SiteQuickCard(item, Modifier.weight(1f)) { open(item) } }
                            }
                            repeat((columns - rowItems.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        if (data.leaderboards.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.site_top_users), style = MaterialTheme.typography.titleLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "month" to R.string.site_top_month,
                        "year" to R.string.site_top_year,
                        "popular" to R.string.site_top_popular,
                    ).forEach { (period, label) ->
                        val available = data.leaderboards.any { it.id == period }
                        FilterChip(leaderboardPeriod == period, { leaderboardPeriod = period },
                            { Text(stringResource(label)) }, enabled = available)
                    }
                }
                data.leaderboards.firstOrNull { it.id == leaderboardPeriod }?.entries?.forEach { leader ->
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text("#${leader.rank}", color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(leader.name, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
        if (data.articles.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.site_latest_articles), style = MaterialTheme.typography.titleLarge)
                data.articles.take(6).forEach { article ->
                    Card(Modifier.fillMaxWidth().clickable {
                        linkError = runCatching { browser.openUri("https://mbarani.ir${article.link}") }.isFailure
                    }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.width(4.dp).heightIn(min = 28.dp).clip(RoundedCornerShape(4.dp))
                                .background(Brush.verticalGradient(listOf(BaraniSitePalette.teal, BaraniSitePalette.sky))))
                            Text(article.title, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        if (data.help.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.site_home_faq), style = MaterialTheme.typography.titleLarge)
                data.help.forEach { faq ->
                    val id = faq.title + "|" + faq.body
                    Card(Modifier.fillMaxWidth().clickable {
                        expandedFaq = if (expandedFaq == id) null else id
                    }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(faq.title, style = MaterialTheme.typography.titleSmall)
                            if (expandedFaq == id && faq.body.isNotBlank()) Text(faq.body,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SiteQuickCard(item: com.v2ray.ang.handler.SiteQuickAccess, modifier: Modifier, onClick: () -> Unit) {
    val tint = item.color.takeIf { it.matches(Regex("#[0-9a-fA-F]{6}")) }
        ?.let { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() }
        ?: MaterialTheme.colorScheme.primary
    val icon = when (item.icon.lowercase()) {
        "package" -> R.drawable.ic_description_24dp
        "message-circle" -> R.drawable.ic_ticket_24dp
        "phone" -> R.drawable.ic_feedback_24dp
        "video" -> R.drawable.ic_video_24dp
        "book-open" -> R.drawable.ic_description_24dp
        "megaphone" -> R.drawable.ic_channel_24dp
        "wallet" -> R.drawable.ic_description_24dp
        "link" -> R.drawable.ic_share_24dp
        "ify:solar:gamepad-bold-duotone" -> R.drawable.ic_drawer_game
        "ify:solar:dollar-broken" -> R.drawable.ic_cart_24dp
        "ify:solar:server-broken" -> R.drawable.ic_gauge_24dp
        "ify:line-md:downloading" -> R.drawable.ic_cloud_download_24dp
        else -> R.drawable.ic_cart_24dp
    }
    OutlinedCard(modifier.clickable(role = Role.Button, onClick = onClick)) {
        Column(Modifier.fillMaxWidth().heightIn(min = 92.dp).padding(8.dp),
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = androidx.compose.ui.Alignment.Center) {
                Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            }
            Text(item.title, maxLines = 2, style = MaterialTheme.typography.labelSmall,
                lineHeight = 14.sp, fontWeight = FontWeight.Medium)
            if (item.subtitle.isNotBlank()) Text(item.subtitle, maxLines = 2,
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 12.sp)
            if (item.badge.isNotBlank()) Text(item.badge, maxLines = 1,
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
        }
    }
}

@Composable
internal fun SupportTickets(state: AccountUi, onAction: (MainAction) -> Unit, onOpenAccount: () -> Unit) {
    val page = state.page
    var subject by remember(state.generation) { mutableStateOf("") }
    var newMessage by remember(state.generation) { mutableStateOf("") }
    var target by remember { mutableStateOf<Long?>(null) }
    var reply by remember(target) { mutableStateOf("") }
    state.preview?.let { (name, mime, bytes) ->
        val close = { onAction(AccountAction.CloseFile) }
        AlertDialog(onDismissRequest = close, title = { Text(name) }, text = {
            if (mime == "text/plain" || name.endsWith(".txt", ignoreCase = true)) {
                Text(remember(bytes) { bytes.decodeToString(0, minOf(65536, bytes.size)) },
                    Modifier.verticalScroll(rememberScrollState()))
            } else if (mime.startsWith("video/")) {
                TicketVideoPlayback(bytes)
            } else if (mime.startsWith("image/")) {
                var failed by remember(bytes) { mutableStateOf(false) }
                if (failed) Text(stringResource(R.string.site_failed))
                else AsyncImage(bytes, name, Modifier.fillMaxWidth().height(300.dp), onError = { failed = true })
            } else {
                Text(stringResource(R.string.site_ticket_file_download_unavailable))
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
                                OutlinedButton(onClick={picker.launch(arrayOf("image/*","video/*","audio/*","text/plain","application/pdf"))},enabled=!state.busy) {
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

@Composable
private fun TicketVideoPlayback(bytes: ByteArray) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var file by remember(bytes) { mutableStateOf<java.io.File?>(null) }
    LaunchedEffect(bytes) {
        file = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            java.io.File.createTempFile("ticket-media-", ".video", java.io.File(context.cacheDir, "ticket-media").apply { mkdirs() })
                .apply { writeBytes(bytes) }
        }
    }
    val mediaFile = file ?: return
    val video = remember(context, mediaFile) { android.widget.VideoView(context) }
    var failed by remember(bytes) { mutableStateOf(false) }
    DisposableEffect(video, lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) video.pause()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); video.stopPlayback(); mediaFile.delete() }
    }
    AndroidView(modifier = Modifier.fillMaxWidth().height(220.dp), factory = {
        video.apply {
            setMediaController(android.widget.MediaController(context))
            setOnErrorListener { _, _, _ -> failed = true; true }
            setOnPreparedListener {
                if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) start()
            }
            val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".cache", mediaFile)
            setVideoURI(uri)
        }
    })
    if (failed) Text(stringResource(R.string.site_failed), color = MaterialTheme.colorScheme.error)
}

internal fun supportTicketStatusResource(status: String): Int = when (status.lowercase()) {
    "open", "pending" -> R.string.site_ticket_open
    "closed" -> R.string.site_ticket_closed
    "answered", "replied", "in_progress" -> R.string.site_ticket_answered
    else -> R.string.site_ticket_status_unknown
}
