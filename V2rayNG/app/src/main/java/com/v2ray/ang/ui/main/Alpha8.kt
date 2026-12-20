package com.v2ray.ang.ui.main

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import com.v2ray.ang.handler.CheckoutRequest
import com.v2ray.ang.handler.SitePlan
import com.v2ray.ang.handler.SitePublicApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ChannelDialog(close: () -> Unit) {
    var posts by remember { mutableStateOf<List<SitePublicApi.Post>?>(null) }
    var failed by remember { mutableStateOf(false) }
    val browser = LocalUriHandler.current
    var playing by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(refresh) {
        val result = withContext(Dispatchers.IO) { runCatching { SitePublicApi.channel() } }
        result.onSuccess { posts = it }
        loading = false
        failed = result.isFailure
    }
    playing?.let { url ->
        ChannelPlayback(url, { playing = null }) {
            playing = null
            if (runCatching { browser.openUri(url) }.isFailure) failed = true
        }
        return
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
                items(posts.orEmpty(), key = { if (it.id > 0) it.id else it.hashCode() }) { post ->
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            if (post.body.isNotBlank()) Text(post.body)
                            val image = post.thumbnail ?: post.poster ?: post.mediaUrl?.takeIf {
                                post.mediaType == "image" || it.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "png", "webp")
                            }
                            image?.let { source ->
                                val description = post.mediaName.ifBlank { post.body.take(80) }
                                    .ifBlank { stringResource(R.string.a8_media) }
                                AsyncImage(source, description,
                                    Modifier.fillMaxWidth().heightIn(max = 300.dp))
                            }
                            post.mediaUrl?.let { url ->
                                if (post.mediaType == "audio" || post.mediaType == "video" ||
                                    url.substringAfterLast('.').lowercase() in setOf("mp4", "webm", "mp3", "m4a", "mov")) {
                                    TextButton(onClick = { playing = url }) {
                                        Text(stringResource(R.string.a8_media) + post.mediaName.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty())
                                    }
                                }
                            }
                            if (post.reactions.isNotEmpty()) {
                                Text(post.reactions.joinToString("   ") { "${it.emoji} ${it.count}" },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            post.moreUrl?.let { url ->
                                TextButton(onClick = { if (runCatching { browser.openUri(url) }.isFailure) failed = true }) {
                                    Text(stringResource(R.string.a8_full))
                                }
                            }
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
internal fun ChannelPlayback(url: String, close: () -> Unit, openExternally: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var failed by remember(url) { mutableStateOf(false) }
    val video = remember(context, url) { VideoView(context) }
    DisposableEffect(video, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) video.pause()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            video.stopPlayback()
        }
    }
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.a8_media)) },
        text = {
            if (failed) Column {
                Text(stringResource(R.string.site_failed))
                TextButton(onClick = openExternally) { Text(stringResource(R.string.a8_full)) }
            }
            else AndroidView(modifier = Modifier.fillMaxWidth().height(220.dp), factory = {
                video.apply {
                    setMediaController(MediaController(context))
                    setOnErrorListener { _, _, _ -> failed = true; true }
                    setOnPreparedListener {
                        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) start()
                    }
                    setVideoURI(Uri.parse(url))
                }
            })
        }, confirmButton = {
            TextButton(onClick = close) { Text(stringResource(android.R.string.ok)) }
        })
}

@Composable
internal fun CheckoutDraft(plan: SitePlan, account: AccountUi, send: (MainAction) -> Unit) {
    val page = account.page
    var open by remember(plan.id, page) { mutableStateOf(false) }
    SitePrimaryButton(stringResource(R.string.a8_checkout), Modifier.fillMaxWidth()) { open = true }
    if (!open) return
    var coupon by remember { mutableStateOf("") }
    var reference by remember { mutableStateOf("") }
    var wallet by remember { mutableStateOf(false) }
    var receipt by remember { mutableStateOf<Uri?>(null) }
    val requestId = remember { java.util.UUID.randomUUID().toString() }
    val quote = account.quote?.takeIf { it.plan == plan.id && it.code == coupon.trim() }
    val price = quote?.amount ?: plan.price
    val sent = account.submitted == requestId
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
        if (it != null) receipt = it
    }
    val close = { open = false }
    AlertDialog(onDismissRequest = close, title = { Text(plan.name) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!account.features.checkout || page == null) {
                Text(stringResource(R.string.a8_gated), color = MaterialTheme.colorScheme.primary)
            }
            if (account.busy) LinearProgressIndicator()
            account.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            if (sent) account.orderNumber?.let { Text(stringResource(R.string.a8_created, it)) }
            Text(stringResource(R.string.site_price, java.text.NumberFormat.getIntegerInstance().format(price)))
            OutlinedTextField(coupon, { coupon = it.take(64) }, singleLine = true,
                label = { Text(stringResource(R.string.a8_coupon)) })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!wallet, { wallet = false }, { Text(stringResource(R.string.a8_card)) })
                FilterChip(wallet, { wallet = true }, { Text(stringResource(R.string.a8_wallet)) })
            }
            if (coupon.isNotBlank() && quote == null) {
                Text(stringResource(R.string.a8_unverified))
                if (page != null && account.features.commerce && account.features.checkout) {
                    TextButton(enabled = !account.busy && !sent, onClick = {
                        send(AccountAction.Quote(plan.id, coupon.trim()))
                    }) { Text(stringResource(R.string.a8_validate)) }
                }
            }
            if (wallet) {
                val balance = account.history?.balance ?: page?.wallet
                if (balance == null || balance < 0 || plan.price < 0) {
                    Text(stringResource(R.string.a8_unknown_balance))
                } else {
                    val format = java.text.NumberFormat.getIntegerInstance()
                    Text(stringResource(R.string.a8_balance, format.format(balance)))
                    val difference = balance - price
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
        if (account.features.checkout && account.features.commerce && page != null && !sent) {
            Button(enabled = !account.busy && (coupon.isBlank() || quote != null) &&
                (wallet || receipt != null || reference.trim().length >= 4), onClick = {
                send(AccountAction.Purchase(CheckoutRequest(requestId, plan.id, wallet, coupon.trim(),
                    reference.trim(), if (wallet) null else receipt)))
            }) { Text(stringResource(R.string.a8_submit_order)) }
        }
    }, dismissButton = {
        TextButton(enabled = !account.busy, onClick = close) { Text(stringResource(R.string.a8_done)) }
    })
}
