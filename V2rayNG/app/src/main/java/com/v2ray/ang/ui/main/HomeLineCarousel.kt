package com.v2ray.ang.ui.main

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import coil3.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.util.HttpUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.v2ray.ang.handler.LineSpeedPhase
import com.v2ray.ang.handler.formatLatencyMs
import com.v2ray.ang.handler.formatMegabits
import kotlinx.coroutines.launch

private val DownloadColor = androidx.compose.ui.graphics.Color(0xFF1B8A4A)
private val UploadColor = androidx.compose.ui.graphics.Color(0xFF7C4DFF)
private val BannerColor = androidx.compose.ui.graphics.Color(0xFF243044)

@Composable
fun HomeLineCarousel(
    mainViewModel: MainViewModel,
    speedTestViewModel: HomeSpeedTestViewModel,
    vpnRunning: Boolean,
    onRefresh: () -> Unit,
) {
    var banner by remember { mutableStateOf<HomeBanner?>(null) }
    LaunchedEffect(Unit) {
        banner = withContext(Dispatchers.IO) {
            runCatching {
                val body = HttpUtil.getUrlContent(
                    UrlContentRequest(url = AppConfig.APP_BANNER_URL, timeout = 8000)
                )
                body?.let(::parseHomeBanner)
            }.getOrNull()
        }
    }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { if (banner == null) 3 else 4 })
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var cardHeight by remember { mutableStateOf(0.dp) }
    val speed by speedTestViewModel.state.collectAsStateWithLifecycle()
    val slideNames = listOf(
        stringResource(R.string.home_slide_line),
        stringResource(R.string.home_slide_speed),
        stringResource(R.string.home_slide_banner),
    ).let { names -> (if (banner == null) names.take(2) else names) + "Traffic Overview" }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        if (cardHeight == 0.dp) {
            HomeStatusStrip(
                mainViewModel = mainViewModel,
                onRefresh = onRefresh,
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { size ->
                        val measured = with(density) { size.height.toDp() }
                        if (measured > 0.dp) cardHeight = measured
                    },
            )
        } else {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(cardHeight),
                beyondViewportPageCount = 1,
            ) { page ->
                when (page) {
                    0 -> HomeStatusStrip(
                        mainViewModel = mainViewModel,
                        onRefresh = onRefresh,
                        modifier = Modifier.fillMaxSize(),
                    )
                    1 -> HomeSpeedTestCard(
                        state = speed,
                        onStart = { speedTestViewModel.start(useTunnel = vpnRunning) },
                        modifier = Modifier.fillMaxSize(),
                    )
                    2 -> if (banner == null) HomeTrafficCard(Modifier.fillMaxSize()) else banner?.let { HomeRemoteBanner(banner = it, modifier = Modifier.fillMaxSize()) }
                    else -> HomeTrafficCard(Modifier.fillMaxSize())
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            slideNames.forEachIndexed { index, name ->
                val selected = pagerState.currentPage == index
                val color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                }
                Box(
                    modifier = Modifier
                        .padding(horizontal = 3.dp)
                        .width(if (selected) 16.dp else 8.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(color)
                        .semantics {
                            role = Role.Button
                            contentDescription = name
                        }
                        .clickable {
                            scope.launch { pagerState.animateScrollToPage(index) }
                        }
                )
            }
        }
    }
}

@Composable
private fun HomeSpeedTestCard(
    state: HomeSpeedTestUi,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val placeholder = stringResource(R.string.home_speedtest_placeholder)
    val action = when {
        state.running && state.phase == LineSpeedPhase.Download -> stringResource(R.string.home_speedtest_phase_download)
        state.running && state.phase == LineSpeedPhase.Upload -> stringResource(R.string.home_speedtest_phase_upload)
        state.running -> stringResource(R.string.home_speedtest_phase_ping)
        state.failed -> stringResource(R.string.home_speedtest_failed)
        state.tested -> stringResource(R.string.home_speedtest_again)
        else -> stringResource(R.string.home_speedtest_start)
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SpeedMetric(
                    label = stringResource(R.string.home_speedtest_ping),
                    value = state.pingMillis?.let(::formatLatencyMs) ?: placeholder,
                    modifier = Modifier.weight(1f),
                )
                SpeedMetric(
                    label = stringResource(R.string.home_speedtest_jitter),
                    value = state.jitterMillis?.let(::formatLatencyMs) ?: placeholder,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = action,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (state.running) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !state.running, onClick = onStart)
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SpeedMetric(
                    label = stringResource(R.string.home_speedtest_download),
                    value = state.downloadMbps?.let(::formatMegabits) ?: placeholder,
                    valueColor = DownloadColor,
                    modifier = Modifier.weight(1f),
                )
                SpeedMetric(
                    label = stringResource(R.string.home_speedtest_upload),
                    value = state.uploadMbps?.let(::formatMegabits) ?: placeholder,
                    valueColor = UploadColor,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun HomeRemoteBanner(banner: HomeBanner, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val openLabel = stringResource(R.string.home_banner_open)
    Surface(
        modifier = modifier.clickable(enabled = banner.linkUrl.isNotBlank()) {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(banner.linkUrl)))
        },
        shape = RoundedCornerShape(16.dp),
        color = BannerColor,
    ) {
        AsyncImage(
            model = banner.imageUrl,
            contentDescription = openLabel,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
private fun SpeedMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.Start) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
