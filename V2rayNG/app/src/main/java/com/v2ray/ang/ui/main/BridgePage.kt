package com.v2ray.ang.ui.main

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.handler.BridgeResult
import com.v2ray.ang.handler.MockBridgeState
import com.v2ray.ang.handler.MockIdentity
import com.v2ray.ang.handler.MockPlanCategory
import com.v2ray.ang.handler.MockProfile
import com.v2ray.ang.handler.MockScenario
import com.v2ray.ang.handler.MockSessionFeedback
import com.v2ray.ang.handler.MockSessionStatus
import com.v2ray.ang.handler.MockTicketStatus
import com.v2ray.ang.handler.MockTicketTopic
import java.util.Date

@Composable
internal fun BridgeNavigation(selected: Int, select: (Int) -> Unit) {
    val selectedTab = when (selected) {
        0 -> 0
        1 -> 1
        2 -> 2
        3 -> 3
        else -> 4
    }
    val items = listOf(
        Triple(0, R.string.bridge_vpn, R.drawable.ic_power_24dp),
        Triple(1, R.string.site_home, R.drawable.ic_home_24dp),
        Triple(2, R.string.site_plans, R.drawable.ic_cart_24dp),
        Triple(3, R.string.bridge_orders, R.drawable.ic_description_24dp),
        Triple(4, R.string.bridge_account, R.drawable.ic_account_24dp),
    )
    Box(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.96f))
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .navigationBarsPadding()
    ) {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(24.dp))
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { (index, label, icon) ->
                val title = stringResource(label)
                val active = selectedTab == index
                Column(
                    Modifier.weight(1f).heightIn(min = 56.dp)
                        .background(if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            RoundedCornerShape(18.dp))
                        .semantics {
                            contentDescription = title
                            role = Role.Tab
                            this.selected = active
                        }
                        .clickable { select(index) }
                        .padding(horizontal = 2.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(painterResource(icon), contentDescription = null,
                        tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp))
                    Text(title, maxLines = 1, style = MaterialTheme.typography.labelSmall,
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    BackHandler(selected != 0) { select(0) }
}

@Composable
internal fun BridgePage(
    tab: Int,
    state: MockBridgeState,
    onAction: (BridgeAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(when (tab) {
                1 -> R.string.bridge_services
                2 -> R.string.bridge_account
                else -> R.string.bridge_support
            }),
            style = MaterialTheme.typography.headlineSmall,
        )
        if (com.v2ray.ang.BuildConfig.DEBUG) {
            FilterChip(selected = state.staging, enabled = !state.busy,
                onClick = { onAction(BridgeAction.ToggleEnvironment) },
                label = { Text(stringResource(R.string.bridge_local_api)) })
        }
        if (state.busy && state.result !is BridgeResult.Loading) LinearProgressIndicator()
        if (state.staging && state.feedback != null) {
            Text(stringResource(R.string.bridge_local_error))
            OutlinedButton(onClick = { onAction(BridgeAction.Load(state.scenario)) }) {
                Text(stringResource(R.string.bridge_retry))
            }
        }
        if (!state.staging) {
            Text(stringResource(R.string.bridge_mock_notice), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.bridge_scenario), style = MaterialTheme.typography.titleMedium)
            val scenarios = listOf(
                MockScenario.POPULATED to R.string.bridge_scenario_ready,
                MockScenario.EMPTY to R.string.bridge_scenario_empty,
                MockScenario.ERROR to R.string.bridge_scenario_error,
                MockScenario.OFFLINE to R.string.bridge_scenario_offline,
            )
            scenarios.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { (mode, label) ->
                        FilterChip(
                            selected = state.scenario == mode,
                            onClick = { onAction(BridgeAction.Load(mode)) },
                            label = { Text(stringResource(label)) },
                        )
                    }
                }
            }
        }
        val cache = when (val result = state.result) {
            BridgeResult.Loading -> {
                CircularProgressIndicator()
                Text(stringResource(R.string.bridge_loading))
                null
            }
            is BridgeResult.Ready -> result.cache
            BridgeResult.Empty -> {
                Text(stringResource(R.string.bridge_empty_notice))
                null
            }
            BridgeResult.Error -> {
                Text(stringResource(if (state.staging) R.string.bridge_local_error else R.string.bridge_error_notice))
                null
            }
            is BridgeResult.Offline -> {
                if (tab == 1 && result.cache != null) {
                    Text(stringResource(R.string.bridge_offline_notice))
                    val time = android.text.format.DateFormat.getTimeFormat(LocalContext.current)
                        .format(Date(result.cache.loadedAtMillis))
                    Text(stringResource(R.string.bridge_cache_time, time))
                } else {
                    Text(stringResource(R.string.bridge_offline_no_data))
                }
                result.cache
            }
        }
        if (state.result !is BridgeResult.Loading && state.result !is BridgeResult.Ready) {
            OutlinedButton(onClick = { onAction(BridgeAction.Load(state.scenario)) }) {
                Text(stringResource(R.string.bridge_retry))
            }
        }
        val snapshot = cache?.snapshot
        when (tab) {
            1 -> if (snapshot != null) {
                snapshot.banners.forEach { text ->
                    ElevatedCard(Modifier.fillMaxWidth()) { Text(text, Modifier.padding(20.dp)) }
                }
                snapshot.announcements.forEach { text ->
                    OutlinedCard { Text(text, Modifier.padding(16.dp)) }
                }
                if (!state.staging && snapshot.bannerVisible) {
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.bridge_demo_banner), Modifier.padding(20.dp), style = MaterialTheme.typography.titleLarge)
                    }
                }
                if (!state.staging && snapshot.announcementVisible) {
                    OutlinedCard { Text(stringResource(R.string.bridge_announcement), Modifier.padding(16.dp)) }
                }
                if (snapshot.config.plansEnabled) {
                    Text(stringResource(R.string.bridge_plans), style = MaterialTheme.typography.titleMedium)
                    val categories = snapshot.categories
                    val filters = listOf(null to R.string.bridge_all_categories) + categories.map { category ->
                        category to when (category) {
                            MockPlanCategory.EVERYDAY -> R.string.bridge_category_everyday
                            MockPlanCategory.EXTENDED -> R.string.bridge_category_extended
                        }
                    }
                    filters.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { (category, label) ->
                                FilterChip(
                                    selected = state.category == category,
                                    onClick = { onAction(BridgeAction.SelectCategory(category)) },
                                    label = { Text(stringResource(label)) },
                                )
                            }
                        }
                    }
                    snapshot.plans.filter { state.category == null || state.category == it.category }.forEach { plan ->
                        key(plan.category, plan.gigabytes) {
                            OutlinedCard(Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.bridge_plan, plan.gigabytes, plan.priceToman), Modifier.padding(16.dp))
                            }
                        }
                    }
                }
                if (!state.staging) Text(stringResource(R.string.bridge_servers), style = MaterialTheme.typography.titleMedium)
                snapshot.servers.forEach { server ->
                    key(server.id) {
                        Text(stringResource(R.string.bridge_server, server.id, stringResource(
                            if (server.operational) R.string.bridge_online else R.string.bridge_offline
                        )))
                    }
                }
            }
            2 -> BridgeAccount(state, onAction)
            else -> if (state.result is BridgeResult.Ready && snapshot?.config?.supportEnabled == true) {
                BridgeTickets(state.profile)
            }
        }
    }
}

@Composable
private fun BridgeAccount(state: MockBridgeState, onAction: (BridgeAction) -> Unit) {
    val online = !state.busy && state.result is BridgeResult.Ready
    val profile = state.profile
    if (profile != null) {
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.bridge_demo_account, profile.account.id))
                Text(stringResource(R.string.bridge_remaining, profile.account.remainingGb))
                profile.account.expiresAt?.let { Text(stringResource(R.string.bridge_until, it)) }
            }
        }
    }
    when (state.sessionStatus) {
        MockSessionStatus.SIGNED_OUT -> Text(stringResource(R.string.bridge_choose_account))
        MockSessionStatus.ACTIVE -> Unit
        MockSessionStatus.EXPIRED -> Text(stringResource(R.string.bridge_session_expired))
        MockSessionStatus.SIGN_IN_REQUIRED -> Text(stringResource(R.string.bridge_session_sign_in_again))
    }
    if (state.sessionStatus == MockSessionStatus.ACTIVE || state.sessionStatus == MockSessionStatus.EXPIRED) {
        OutlinedButton(enabled = online, onClick = { onAction(BridgeAction.RefreshSession) }) {
            Text(stringResource(R.string.bridge_refresh_session))
        }
    }
    if (state.sessionStatus != MockSessionStatus.SIGNED_OUT) {
        OutlinedButton(onClick = { onAction(BridgeAction.SignOut) }) {
            Text(stringResource(R.string.bridge_sign_out))
        }
    }
    if (state.staging && (state.busy || state.sessionStatus == MockSessionStatus.ACTIVE)) return
    val password = remember(state.staging) { mutableStateOf("") }
    if (state.staging) {
        OutlinedTextField(value = password.value, onValueChange = { password.value = it.take(128) },
            label = { Text(stringResource(R.string.summary_pref_socks_password)) },
            visualTransformation = PasswordVisualTransformation(), singleLine = true)
    }
    MockIdentity.entries.forEach { identity ->
        val label = when (identity) {
            MockIdentity.FIRST -> R.string.bridge_sign_in_first
            MockIdentity.SECOND -> R.string.bridge_sign_in_second
        }
        OutlinedButton(enabled = online && (!state.staging || password.value.isNotEmpty()), onClick = {
            if (state.staging) {
                onAction(BridgeAction.Login(identity, password.value))
                password.value = ""
            } else onAction(BridgeAction.SignIn(identity))
        }) {
            Text(stringResource(label))
        }
    }
    if (!state.staging) when (state.feedback) {
        MockSessionFeedback.UNAVAILABLE -> Text(stringResource(R.string.bridge_offline_no_data))
        MockSessionFeedback.REFRESH_REJECTED -> Text(stringResource(R.string.bridge_session_sign_in_again))
        null -> Unit
    }
}

@Composable
private fun BridgeTickets(profile: MockProfile?) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.bridge_demo_support), Modifier.padding(16.dp))
    }
    if (profile == null) {
        Text(stringResource(R.string.bridge_tickets_sign_in))
        return
    }
    profile.tickets.forEach { ticket ->
        key(ticket.id) {
            val topic = when (ticket.topic) {
                MockTicketTopic.CONNECTION -> R.string.bridge_ticket_connection
                MockTicketTopic.APP_SETTINGS -> R.string.bridge_ticket_settings
                MockTicketTopic.PLAN_DETAILS -> R.string.bridge_ticket_plan
            }
            val status = when (ticket.status) {
                MockTicketStatus.OPEN -> R.string.bridge_ticket_open
                MockTicketStatus.CLOSED -> R.string.bridge_ticket_closed
            }
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(topic), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.bridge_ticket_detail, ticket.id, stringResource(status)))
                }
            }
        }
    }
}
