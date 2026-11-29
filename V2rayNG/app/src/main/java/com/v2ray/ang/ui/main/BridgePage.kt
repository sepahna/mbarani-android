package com.v2ray.ang.ui.main

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.handler.BridgeResult
import com.v2ray.ang.handler.MockScenario
import com.v2ray.ang.handler.mockBridgeResult

@Composable
internal fun BridgeNavigation(selected: Int, select: (Int) -> Unit) {
    val labels = listOf(R.string.bridge_vpn, R.string.bridge_services, R.string.bridge_account, R.string.bridge_support)
    NavigationBar {
        labels.forEachIndexed { index, label ->
            NavigationBarItem(
                selected = selected == index,
                onClick = { select(index) },
                icon = { Text(listOf("◈", "▦", "◎", "☏")[index]) },
                label = { Text(stringResource(label), maxLines = 1) },
            )
        }
    }
    BackHandler(selected != 0) { select(0) }
}

@Composable
internal fun BridgePage(tab: Int, modifier: Modifier = Modifier) {
    var scenarioName by rememberSaveable { mutableStateOf(MockScenario.POPULATED.name) }
    val scenario = MockScenario.valueOf(scenarioName)
    val result = mockBridgeResult(scenario)
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(when (tab) {
            1 -> R.string.bridge_services
            2 -> R.string.bridge_account
            else -> R.string.bridge_support
        }), style = MaterialTheme.typography.headlineSmall)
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
                    FilterChip(selected = scenario == mode, onClick = { scenarioName = mode.name }, label = { Text(stringResource(label)) })
                }
            }
        }
        val snapshot = when (result) {
            is BridgeResult.Ready -> result.snapshot
            is BridgeResult.Offline -> {
                Text(stringResource(R.string.bridge_offline_notice))
                result.snapshot
            }
            BridgeResult.Empty -> {
                Text(stringResource(R.string.bridge_empty_notice))
                return@Column
            }
            BridgeResult.Error -> {
                Text(stringResource(R.string.bridge_error_notice))
                return@Column
            }
        }
        when (tab) {
            1 -> {
                if (snapshot.bannerVisible) {
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.bridge_demo_banner), Modifier.padding(20.dp), style = MaterialTheme.typography.titleLarge)
                    }
                }
                if (snapshot.announcementVisible) {
                    OutlinedCard { Text(stringResource(R.string.bridge_announcement), Modifier.padding(16.dp)) }
                }
                if (snapshot.config.plansEnabled) {
                    Text(stringResource(R.string.bridge_plans), style = MaterialTheme.typography.titleMedium)
                    snapshot.plans.forEach { plan ->
                        OutlinedCard(Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.bridge_plan, plan.gigabytes, plan.priceToman), Modifier.padding(16.dp))
                        }
                    }
                }
                Text(stringResource(R.string.bridge_servers), style = MaterialTheme.typography.titleMedium)
                snapshot.servers.forEach { server ->
                    Text(stringResource(R.string.bridge_server, server.id, stringResource(
                        if (server.operational) R.string.bridge_online else R.string.bridge_offline
                    )))
                }
            }
            2 -> {
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.bridge_demo_account, snapshot.account.id))
                        Text(stringResource(R.string.bridge_remaining, snapshot.account.remainingGb))
                    }
                }
                Text(stringResource(R.string.bridge_signin_disabled))
            }
            else -> {
                if (snapshot.config.supportEnabled) {
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.bridge_demo_support), Modifier.padding(16.dp))
                    }
                }
            }
        }
    }
}
