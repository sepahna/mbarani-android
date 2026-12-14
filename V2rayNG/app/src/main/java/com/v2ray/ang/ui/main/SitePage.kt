package com.v2ray.ang.ui.main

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
internal fun SitePage(tab: Int, state: CatalogState, onAction: (MainAction) -> Unit, modifier: Modifier) {
    val data = state.data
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
                    Text("mbarani.ir", style = MaterialTheme.typography.labelLarge)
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
            if (data == null || tab == 2) return@LazyColumn
            if (tab == 3) {
                items(data.help) { text ->
                    OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) { SiteCopy(text) } }
                }
                return@LazyColumn
            }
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
                    }
                }
            }
        }
    }
}
