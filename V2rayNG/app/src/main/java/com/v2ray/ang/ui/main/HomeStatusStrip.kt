package com.v2ray.ang.ui.main

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.extension.toSpeedString
import com.v2ray.ang.extension.toTrafficString

private val DownloadColor = Color(0xFF087F79)
private val UploadColor = Color(0xFF7544BD)

@Composable
fun HomeStatusStrip(
    mainViewModel: MainViewModel,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val downColor = if (dark) Color(0xFF2DD4BF) else DownloadColor
    val upColor = if (dark) Color(0xFFB99BFF) else UploadColor
    val options by mainViewModel.display.collectAsStateWithLifecycle()
    val line by mainViewModel.homeLine.collectAsStateWithLifecycle()
    var showFullIp by rememberSaveable(line.ipAddress) { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    val countryName = countryDisplayName(line.countryCode, locale)
    val label = if (line.throughVpn && !countryName.isNullOrBlank()) {
        stringResource(R.string.home_line_vpn_country, countryName)
    } else {
        stringResource(if (line.throughVpn) R.string.home_line_vpn else R.string.home_line_direct)
    }
    val canRevealIp = line.throughVpn && !line.ipAddress.isNullOrBlank()
    val ipText = when {
        line.ipAddress.isNullOrBlank() -> stringResource(
            if (line.checking) R.string.home_line_unknown else R.string.home_line_unavailable
        )
        canRevealIp && !showFullIp -> maskIpAddress(line.ipAddress)
        else -> line.ipAddress.orEmpty()
    }
    val ipAction = stringResource(if (showFullIp) R.string.home_line_ip_hide else R.string.home_line_ip_show)
    var frozen by remember(line.throughVpn) { mutableStateOf<HomeLineState?>(null) }
    var cursor by remember(line.throughVpn) { mutableStateOf<Int?>(null) }
    val chart = frozen ?: line
    val downloadText = stringResource(R.string.home_speed_down, (cursor?.let { chart.downloadHistory.getOrNull(it)?.toLong() } ?: line.downloadBytesPerSecond).toSpeedString())
    val uploadText = stringResource(R.string.home_speed_up, (cursor?.let { chart.uploadHistory.getOrNull(it)?.toLong() } ?: line.uploadBytesPerSecond).toSpeedString())
    val selectedTime = remember(chart.sampleTimes, cursor, locale) {
        cursor?.let { chart.sampleTimes.getOrNull(it) }?.let {
            java.text.SimpleDateFormat("HH:mm:ss", locale).format(java.util.Date(it))
        }
    }
    val trafficText = stringResource(
        R.string.home_traffic_session,
        (line.sessionUploadBytes + line.sessionDownloadBytes).toTrafficString()
    )
    val version = ipVersionLabel(line.ipAddress)
    val summary = stringResource(R.string.home_line_summary, label, listOfNotNull(version, ipText).joinToString(" "), downloadText, uploadText, trafficText)
    val flag = countryFlagEmoji(line.countryCode)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = summary
            }
            .clickable(onClick = onRefresh),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = flag.ifEmpty { "\uD83C\uDF10" }, fontSize = 22.sp)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                ) {
                    Text(
                        text = label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .semantics {
                                role = Role.Button
                                contentDescription = if (canRevealIp) "$ipText, $ipAction" else ipText
                            }
                            .clickable {
                                if (canRevealIp) showFullIp = !showFullIp else onRefresh()
                            }
                    ) {
                        if (version != null) {
                            Surface(shape = RoundedCornerShape(5.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                                Text(version, Modifier.padding(horizontal = 4.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                        Text(
                            text = ipText,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                textDirection = androidx.compose.ui.text.style.TextDirection.Ltr
                            ),
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (version == "IPv6" && showFullIp) 12.sp else 14.sp,
                            maxLines = 1,
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        )
                    }
                }
                SessionBadge(mainViewModel, line.throughVpn, options)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SpeedTile(downloadText, downColor, Modifier.weight(1f))
                SpeedTile(uploadText, upColor, Modifier.weight(1f))
            }
            if (options.style != 3) SpeedSparkline(
                options = options,
                download = chart.downloadHistory,
                upload = chart.uploadHistory,
                cursor = cursor,
                downloadColor = downColor,
                uploadColor = upColor,
                modifier = Modifier.fillMaxWidth().height(28.dp).scrubRibbon(chart.downloadHistory.isNotEmpty()) { x ->
                    frozen = if (x == null) null else chart
                    cursor = x?.let { ribbonIndex(if (options.style == 0) (if (it > .5f) it * 2 - 1 else it * 2) else it, chart.downloadHistory.size) }
                }
            )
            Text(
                text = selectedTime?.let { "$it  ·  $trafficText" } ?: trafficText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SpeedTile(value: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = value,
        color = color,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
private fun SpeedSparkline(
    options: GraphOptions,
    download: List<Float>,
    upload: List<Float>,
    cursor: Int?,
    downloadColor: Color,
    uploadColor: Color,
    modifier: Modifier = Modifier,
) {
    var previousDown by remember { mutableStateOf(download) }
    var previousUp by remember { mutableStateOf(upload) }
    val progress = remember { Animatable(1f) }
    val animate = options.motion && !options.saver
    LaunchedEffect(download, upload, cursor == null, animate) {
        if (!animate) progress.snapTo(1f)
        if (animate && cursor == null && download.isNotEmpty() && (previousDown != download || previousUp != upload)) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(250))
        }
        previousDown = download
        previousUp = upload
    }
    Canvas(modifier = modifier) {
        val fraction = if (!animate || cursor != null) 1f else progress.value
        fun interpolate(values: List<Float>, old: List<Float>) =
            if (fraction >= 1f) values else values.mapIndexed { i, current ->
                val from = old.getOrNull(i) ?: current
                from + (current - from) * fraction
            }
        val down = interpolate(download, previousDown)
        val up = interpolate(upload, previousUp)
        if (options.style == 0) {
            val padding = size.width / 2 + 4.dp.toPx()
            val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
            for (first in listOf(true, false)) {
                val left = first != rtl
                val values = if (first) down else up
                val color = if (first) downloadColor else uploadColor
                inset(if (left) 0f else padding, 0f, if (left) padding else 0f, 0f) {
                    drawLine(color.copy(alpha = .2f), Offset(0f, size.height), Offset(size.width, size.height))
                    drawSpeedPath(values, color, maxOf(1f, values.maxOrNull() ?: 0f), cursor)
                }
            }
            return@Canvas
        }
        if (options.style == 1) {
            val peak = maxOf(1f, down.maxOrNull() ?: 0f, up.maxOrNull() ?: 0f)
            fun dots(values: List<Float>, color: Color, direction: Float) {
                values.forEachIndexed { index, value ->
                    val count = kotlin.math.ceil(value * 4 / peak).toInt()
                    for (row in 0..3) {
                        val point = Offset(ribbonX(index, values.size), size.height * (.5f + direction * (row + .5f) / 8))
                        drawCircle(if (row < count || cursor == index) color else color.copy(alpha = .13f),
                            1.15.dp.toPx(), point)
                    }
                }
            }
            dots(down, downloadColor, -1f)
            dots(up, uploadColor, 1f)
            return@Canvas
        }
        for (i in 1..3) {
            val y = size.height * i / 4f
            drawLine(Color.Gray.copy(alpha = 0.15f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
        }
        drawLine(
            color = Color.Gray.copy(alpha = 0.28f),
            start = Offset(0f, size.height - 1.dp.toPx()),
            end = Offset(size.width, size.height - 1.dp.toPx()),
            strokeWidth = 1.dp.toPx()
        )
        val scale = maxOf(download.maxOrNull() ?: 0f, upload.maxOrNull() ?: 0f, 1f)
        if (cursor != null) {
            val x = ribbonX(cursor, download.size)
            drawLine(downloadColor.copy(alpha = .65f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
        }
        drawSpeedPath(down, downloadColor, scale, cursor)
        drawSpeedPath(up, uploadColor, scale, cursor)
    }
}

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.ribbonX(index: Int, count: Int): Float =
    if (count < 2) size.width / 2 else 3.dp.toPx() + index.toFloat() / (count - 1) * (size.width - 6.dp.toPx()).coerceAtLeast(0f)

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSpeedPath(values: List<Float>, color: Color, maxValue: Float, cursor: Int?) {
    if (values.isEmpty()) return
    val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
    if (values.size == 1) {
        val y = size.height - (values[0] / maxValue) * size.height
        drawCircle(color = color, radius = 2.dp.toPx(), center = Offset(size.width / 2, y.coerceIn(0f, size.height)))
        return
    }
    val inset = 3.dp.toPx()
    val points = values.mapIndexed { index, value ->
        Offset(
            x = ribbonX(index, values.size),
            y = size.height - inset - (value / maxValue).coerceIn(0f, 1f) * (size.height - 2 * inset).coerceAtLeast(0f),
        )
    }
    val path = Path().apply {
        moveTo(points.first().x, points.first().y)
        for (index in 0 until points.lastIndex) {
            val start = points[index]
            val end = points[index + 1]
            val midX = (start.x + end.x) / 2f
            cubicTo(midX, start.y, midX, end.y, end.x, end.y)
        }
    }
    val fill = Path().apply {
        addPath(path)
        lineTo(points.last().x, size.height)
        lineTo(points.first().x, size.height)
        close()
    }
    drawPath(path = fill, brush = Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), color.copy(alpha = 0f)), startY = 0f, endY = size.height))
    drawPath(path = path, color = color, style = stroke)
    val point = points.getOrNull(cursor ?: points.lastIndex) ?: points.last()
    if (cursor != null) {
        drawCircle(color.copy(alpha = .22f), 8.dp.toPx(), point)
        drawCircle(Color.White, 4.dp.toPx(), point)
    }
    drawCircle(color, 2.5.dp.toPx(), point)
}
