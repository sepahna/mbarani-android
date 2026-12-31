package com.v2ray.ang.ui.main

import android.os.SystemClock
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.handler.LinkQuality
import com.v2ray.ang.handler.SessionInfo
import kotlinx.coroutines.delay

@Composable
private fun clock(active: Boolean): Long {
    val owner = LocalLifecycleOwner.current
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(owner, active) {
        if (active) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = SystemClock.elapsedRealtime()
                delay(1000)
            }
        }
    }
    return now
}

private val LinkQuality.label get() = when (this) {
    LinkQuality.EXCELLENT -> R.string.sc_excellent
    LinkQuality.VERY_WEAK -> R.string.sc_very_weak
    LinkQuality.GOOD -> R.string.sc_good
    LinkQuality.FAIR -> R.string.sc_fair
    LinkQuality.WEAK -> R.string.sc_weak
    LinkQuality.LOST -> R.string.sc_lost
    LinkQuality.WAIT -> R.string.sc_wait
}

@Composable
private fun SessionInfo.qualityText(): String {
    val label = stringResource(quality.label)
    return if (latency < 0 || quality == LinkQuality.LOST) label
        else stringResource(R.string.sc_with_ping, label, latency.toString())
}

@Composable
internal fun SessionBadge(vm: MainViewModel, running: Boolean, options: GraphOptions) {
    val info by vm.session.collectAsStateWithLifecycle()
    val now = clock(running)
    val dark = MaterialTheme.colorScheme.surface.luminance() < .5f
    val color = when (if (running) info.quality else LinkQuality.WAIT) {
        LinkQuality.EXCELLENT, LinkQuality.GOOD -> if (dark) Color(0xFF73E3AC) else Color(0xFF006640)
        LinkQuality.FAIR -> if (dark) Color(0xFFFFD865) else Color(0xFF755700)
        LinkQuality.WEAK -> if (dark) Color(0xFFFFAB71) else Color(0xFF954100)
        LinkQuality.VERY_WEAK, LinkQuality.LOST -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }
    val open = { vm.onAction(MainAction.Panel(true)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(onClick = open, modifier = Modifier.widthIn(max = 142.dp), color = color.copy(alpha = .09f), contentColor = color,
            shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.padding(horizontal = 5.dp, vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (running) info.qualityText() else stringResource(R.string.sc_smart),
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall)
                if (running && info.started > 0) Text(
                    if (info.deadline > 0) "⏱ " + SessionInfo.time(info.deadline - now) else SessionInfo.time(now - info.started), maxLines = 1, softWrap = false,
                    style = MaterialTheme.typography.labelSmall)
            }
        }
        if (options.style != 3) Box(Modifier.size(36.dp).combinedClickable(
            onClickLabel = stringResource(R.string.sc_animation), onLongClick = open,
            onLongClickLabel = stringResource(R.string.sc_panel),
            onClick = {
                if (options.saver) open() else vm.onAction(MainAction.Display(options.copy(motion = !options.motion)))
            }), contentAlignment = Alignment.Center) {
            Text(if (options.saver) "☾" else if (options.motion) "Ⅱ" else "▶", color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun SwitchLine(title: Int, checked: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Switch(checked, change, enabled = enabled)
    }
}

@Composable
internal fun SessionControls(vm: MainViewModel, state: MainUiState, options: GraphOptions) {
    val show by vm.panel.collectAsStateWithLifecycle()
    if (!show) return
    val info by vm.session.collectAsStateWithLifecycle()
    val now = clock(state.isRunning)
    val group = state.groups.firstOrNull { it.id == state.selectedGroupId && it.id.isNotEmpty() }
    val close = { vm.onAction(MainAction.Panel(false)) }
    val set = { value: GraphOptions -> vm.onAction(MainAction.Display(value)) }
    val command = { value: String -> vm.onAction(MainAction.SessionCommand(info.started, value)) }
    Dialog(onDismissRequest = close) {
        Surface(shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.sc_panel), style = MaterialTheme.typography.titleLarge)
                if (!state.isRunning) {
                    Text(group?.remarks ?: stringResource(R.string.sc_group), color = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.sc_pref), style = MaterialTheme.typography.bodySmall)
                    Button({ vm.onAction(MainAction.SmartConnect) }, Modifier.fillMaxWidth(),
                        enabled = group != null && !state.isTesting) { Text(stringResource(R.string.sc_smart)) }
                } else if (info.started > 0) {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text(stringResource(R.string.sc_time), style = MaterialTheme.typography.labelMedium)
                            Text(SessionInfo.time(now - info.started), style = MaterialTheme.typography.headlineSmall)
                            Text(stringResource(R.string.sc_quality) + " · " + info.qualityText(),
                                style = MaterialTheme.typography.bodySmall)
                            if (info.smart) TextButton({ command("manual|0") }) { Text(stringResource(R.string.sc_manual)) }
                        }
                    }
                    Text(stringResource(R.string.sc_auto), style = MaterialTheme.typography.titleSmall)
                    if (info.deadline > 0) {
                        Text(stringResource(R.string.sc_left) + "  " + SessionInfo.time(info.deadline - now))
                        OutlinedButton({ command("timer|0") }) { Text(stringResource(R.string.sc_cancel)) }
                    } else {
                        var input by rememberSaveable { mutableStateOf("30") }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            listOf(15, 30, 60, 120).forEach {
                                FilterChip(input == it.toString(), { input = it.toString() }, { Text(it.toString()) })
                            }
                        }
                        val valid = (input.toIntOrNull() ?: 0) in 1..1440
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(input, { s -> if (s.length <= 4 && s.all(Char::isDigit)) input = s },
                                Modifier.weight(1f), singleLine = true, label = { Text(stringResource(R.string.sc_minutes)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                            Button({ command("timer|${input.toInt()}") }, enabled = valid) { Text(stringResource(R.string.sc_apply)) }
                        }
                        if (!valid) Text(stringResource(R.string.sc_range), color = MaterialTheme.colorScheme.error)
                    }
                }
                HorizontalDivider()
                SwitchLine(R.string.sc_saver, options.saver) { set(options.copy(saver = it)) }
                Text(stringResource(R.string.sc_note), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.sc_graph), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(R.string.sc_dual, R.string.sc_dots, R.string.sc_classic, R.string.sc_off).forEachIndexed { index, label ->
                        FilterChip(options.style == index, { set(options.copy(style = index)) }, { Text(stringResource(label)) })
                    }
                }
                SwitchLine(R.string.sc_animation, options.motion && !options.saver && options.style != 3,
                    !options.saver && options.style != 3) { set(options.copy(motion = it)) }
                TextButton(close, Modifier.align(Alignment.End)) { Text(stringResource(R.string.sc_close)) }
            }
        }
    }
}
