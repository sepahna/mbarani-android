package com.v2ray.ang.ui.main

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.v2ray.ang.R
import com.v2ray.ang.util.TrafficLedger
import com.v2ray.ang.extension.toTrafficString
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun HomeTrafficCard(modifier: Modifier = Modifier, active: Boolean = true) {
    val context = LocalContext.current
    var period by remember { mutableIntStateOf(1) }
    var series by remember { mutableStateOf(List(3) { emptyList<TrafficLedger.Usage>() }) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(context, active, lifecycle) {
        if (!active) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
        while (true) {
            series = withContext(Dispatchers.IO) { (0..2).map { TrafficLedger.read(context,it) } }
            delay(10000)
        }
        }
    }
    val totals = remember(series) { series.map { it.fold(TrafficLedger.Usage()) { a,b -> a+b } } }
    var cursor by remember(period, active) { mutableStateOf<Int?>(null) }
    val values = if (period == 0) {
        series[period].take(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) + 1)
    } else series[period]
    val sample = cursor?.let { values.getOrNull(it) }
    val display = sample ?: totals[period]
    val chart = remember(values) { values.map { it.total.toFloat() } }
    val axis = remember(period, cursor, values) {
        cursor?.let { i ->
            val calendar = java.util.Calendar.getInstance()
            when (period) {
                0 -> "%02d:00".format(i)
                else -> {
                    if (period == 1) calendar.add(java.util.Calendar.DAY_OF_YEAR, i - 6)
                    else calendar.set(java.util.Calendar.DAY_OF_MONTH, i + 1)
                    java.text.SimpleDateFormat("dd MMM", java.util.Locale.getDefault()).format(calendar.time)
                }
            }
        }
    }
    val accent = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha=.15f)
    Surface(modifier=modifier, shape=RoundedCornerShape(20.dp), color=MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalArrangement=Arrangement.spacedBy(2.dp)) {
            val yesterday = series[1].getOrNull(5)?.total ?: 0L
            val difference = dailyDifference(totals[0].total, yesterday)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.compact_traffic), Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val value = if (difference == null) "—" else yesterday.toTrafficString()
                val change = when {
                    difference == null -> ""
                    difference == 0L -> "  ="
                    difference > 0 -> "  ↑ " + difference.toTrafficString()
                    else -> "  ↓ " + (-difference).toTrafficString()
                }
                Text(stringResource(R.string.yesterday_usage) + " " + value + change,
                    style = MaterialTheme.typography.labelSmall, maxLines = 1, color = accent)
            }
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                listOf(stringResource(R.string.compact_today),stringResource(R.string.compact_week),stringResource(R.string.compact_month)).forEachIndexed { i,label ->
                    Surface(modifier=Modifier.weight(1f).clickable { period=i }, shape=RoundedCornerShape(8.dp), color=if(period==i) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface) {
                        Column(Modifier.padding(horizontal = 4.dp, vertical = 1.dp)) {
                            Text(label, style=MaterialTheme.typography.labelSmall)
                            Text(totals[i].total.toTrafficString(), style=MaterialTheme.typography.labelMedium, maxLines=1, overflow=TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Canvas(Modifier.fillMaxWidth().weight(1f).scrubRibbon(active && chart.isNotEmpty()) { x ->
                cursor = x?.let { ribbonIndex(it, chart.size) }
            }) {
                for (i in 1..3) {
                    val y = size.height * i / 4
                    drawLine(grid, Offset(0f, y), Offset(size.width, y))
                }
                cursor?.let {
                    val x = ribbonX(it, chart.size)
                    drawLine(accent.copy(alpha = .65f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                }
                drawSpeedPath(chart, accent, (chart.maxOrNull() ?: 0f).coerceAtLeast(1f), cursor)
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                if (sample != null && axis != null) {
                    val delta = ribbonChange(sample.total, values.getOrNull((cursor ?: 0) - 1)?.total)
                    Text(axis, style = MaterialTheme.typography.labelSmall)
                    Text(sample.total.toTrafficString(), color = accent, style = MaterialTheme.typography.labelSmall)
                    Text(if (delta == null) "—" else (if (delta > 0) "+" else "") + "$delta%",
                        style = MaterialTheme.typography.labelSmall)
                } else {
                Text(stringResource(listOf(R.string.compact_midnight,R.string.compact_six_days,R.string.compact_day_one)[period]),style=MaterialTheme.typography.labelSmall)
                Text(stringResource(R.string.compact_today),style=MaterialTheme.typography.labelSmall)
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Text("↓ "+display.down.toTrafficString(),color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.labelMedium)
                Text("↑ "+display.up.toTrafficString(),color=MaterialTheme.colorScheme.tertiary,style=MaterialTheme.typography.labelMedium)
            }
        }
    }
}

// RC2 does not create records for idle days. Do not infer a baseline from missing data.
internal fun dailyDifference(today: Long, yesterday: Long): Long? =
    if (yesterday > 0) today - yesterday else null
