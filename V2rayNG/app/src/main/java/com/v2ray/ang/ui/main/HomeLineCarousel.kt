package com.v2ray.ang.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.v2ray.ang.R
import com.v2ray.ang.handler.LineSpeedPhase
import com.v2ray.ang.handler.formatLatencyMs
import com.v2ray.ang.handler.formatMegabits
import kotlinx.coroutines.launch

private val DownloadColor = androidx.compose.ui.graphics.Color(0xFF1B8A4A)
private val UploadColor = androidx.compose.ui.graphics.Color(0xFF7C4DFF)

@Composable
fun HomeLineCarousel(
    mainViewModel: MainViewModel,
    vpnRunning: Boolean,
    onRefresh: () -> Unit,
    speedTestViewModel: HomeSpeedTestViewModel = viewModel(),
) {
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val scope = rememberCoroutineScope()
    val speed by speedTestViewModel.state.collectAsStateWithLifecycle()
    val slideNames = listOf(
        stringResource(R.string.home_slide_line),
        stringResource(R.string.home_slide_speed),
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp),
            beyondViewportPageCount = 1,
        ) { page ->
            when (page) {
                0 -> HomeStatusStrip(
                    mainViewModel = mainViewModel,
                    onRefresh = onRefresh,
                    modifier = Modifier.fillMaxSize(),
                )
                else -> HomeSpeedTestCard(
                    state = speed,
                    vpnRunning = vpnRunning,
                    onStart = speedTestViewModel::start,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.Center,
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
                        .size(if (selected) 7.dp else 6.dp)
                        .clip(CircleShape)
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
    vpnRunning: Boolean,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val placeholder = stringResource(R.string.home_speedtest_placeholder)
    val status = when {
        !vpnRunning -> stringResource(R.string.home_speedtest_need_vpn)
        state.running && state.phase == LineSpeedPhase.Download -> stringResource(R.string.home_speedtest_phase_download)
        state.running && state.phase == LineSpeedPhase.Upload -> stringResource(R.string.home_speedtest_phase_upload)
        state.running -> stringResource(R.string.home_speedtest_phase_ping)
        state.failed -> stringResource(R.string.home_speedtest_failed)
        else -> ""
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = status.ifEmpty { " " },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    maxLines = 2,
                )
                FilledTonalButton(
                    onClick = onStart,
                    enabled = vpnRunning && !state.running,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(
                            if (state.tested) R.string.home_speedtest_again else R.string.home_speedtest_start
                        )
                    )
                }
            }
        }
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
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = valueColor,
            textAlign = TextAlign.Start,
            maxLines = 1,
        )
    }
}
