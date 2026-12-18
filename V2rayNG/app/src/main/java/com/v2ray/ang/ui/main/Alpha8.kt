package com.v2ray.ang.ui.main

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.v2ray.ang.R
import com.v2ray.ang.handler.PersonalPage
import com.v2ray.ang.handler.SitePlan
import com.v2ray.ang.handler.SitePublicApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ChannelDialog(close: () -> Unit) {
    var posts by remember { mutableStateOf<List<SitePublicApi.Post>?>(null) }
    var failed by remember { mutableStateOf(false) }
    val browser = LocalUriHandler.current
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(refresh) {
        val result = withContext(Dispatchers.IO) { runCatching { SitePublicApi.channel() } }
        result.onSuccess { posts = it }
        loading = false
        failed = result.isFailure
    }
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.a7_channel)) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    TextButton(enabled = !loading, onClick = {
                        loading = true
                        failed = false
                        refresh++
                    }) { Text(stringResource(R.string.site_refresh)) }
                }
                if (loading) item { LinearProgressIndicator() }
                if (failed) item { Text(stringResource(R.string.site_failed)) }
                if (!loading && !failed && posts.isNullOrEmpty()) item { Text(stringResource(R.string.site_empty)) }
                items(posts.orEmpty()) { post ->
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            post.mediaUrl?.let { url ->
                                if (url.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "png", "webp")) {
                                    AsyncImage(url, post.kind, Modifier.fillMaxWidth().height(160.dp))
                                }
                                TextButton(onClick = {
                                    if (runCatching { browser.openUri(url) }.isFailure) failed = true
                                }) { Text(stringResource(R.string.a8_media)) }
                            }
                            if (post.body.isNotBlank()) Text(post.body)
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                if (runCatching { browser.openUri("https://mbarani.ir/channel") }.isFailure) failed = true
            }) { Text(stringResource(R.string.a8_full)) }
        },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(android.R.string.ok)) } })
}

@Composable
internal fun CheckoutDraft(plan: SitePlan, page: PersonalPage?) {
    var open by remember(plan.id, page) { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }) { Text(stringResource(R.string.a8_checkout)) }
    if (!open) return
    var coupon by remember { mutableStateOf("") }
    var reference by remember { mutableStateOf("") }
    var wallet by remember { mutableStateOf(false) }
    var receipt by remember { mutableStateOf<Uri?>(null) }
    var renewal by remember { mutableStateOf<Long?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
        if (it != null) receipt = it
    }
    val close = { open = false }
    AlertDialog(onDismissRequest = close, title = { Text(plan.name) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.a8_gated), color = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.site_price, java.text.NumberFormat.getIntegerInstance().format(plan.price)))
            FilterChip(renewal == null, { renewal = null }, { Text(stringResource(R.string.a8_new)) })
            page?.orders?.filter { it.issued && !it.disabled && it.status == "approved" }?.forEach { order ->
                FilterChip(renewal == order.id, { renewal = order.id }, {
                    Text(stringResource(R.string.a8_renew) + " · " + order.title + " #" + order.id)
                })
            }
            OutlinedTextField(coupon, { coupon = it.take(64) }, singleLine = true,
                label = { Text(stringResource(R.string.a8_coupon)) })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!wallet, { wallet = false }, { Text(stringResource(R.string.a8_card)) })
                FilterChip(wallet, { wallet = true }, { Text(stringResource(R.string.a8_wallet)) })
            }
            if (coupon.isNotBlank()) Text(stringResource(R.string.a8_unverified))
            if (wallet) {
                val balance = page?.wallet
                if (balance == null || balance < 0 || plan.price < 0) {
                    Text(stringResource(R.string.a8_unknown_balance))
                } else {
                    val format = java.text.NumberFormat.getIntegerInstance()
                    Text(stringResource(R.string.a8_balance, format.format(balance)))
                    val difference = balance - plan.price
                    Text(stringResource(
                        if (difference < 0) R.string.a8_short else R.string.a8_remaining,
                        format.format(kotlin.math.abs(difference))
                    ))
                }
            } else {
                OutlinedTextField(reference, { reference = it.take(128) }, singleLine = true,
                    label = { Text(stringResource(R.string.a8_reference)) })
                OutlinedButton(onClick = { picker.launch("image/*") }) { Text(stringResource(R.string.a8_choose)) }
                receipt?.let {
                    AsyncImage(it, stringResource(R.string.a8_choose), Modifier.fillMaxWidth().height(140.dp))
                    TextButton(onClick = { receipt = null }) { Text(stringResource(R.string.a8_remove)) }
                }
            }
        }
    }, confirmButton = {
        TextButton(onClick = close) { Text(stringResource(R.string.a8_done)) }
    })
}
