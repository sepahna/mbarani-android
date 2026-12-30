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
    LinkQuality.GOOD -> R.string.sc_good
    LinkQuality.FAIR -> R.string.sc_fair
    LinkQuality.WEAK -> R.string.sc_weak
    LinkQuality.LOST -> R.string.sc_lost
    LinkQuality.WAIT -> R.string.sc_wait
}

@Composable
internal fun SessionBadge(vm: MainViewModel, running: Boolean, options: GraphOptions) {
    val info by vm.session.collectAsStateWithLifecycle()
    val now = clock(running)
    val color = when (if (running) info.quality else LinkQuality.WAIT) {
        LinkQuality.GOOD -> MaterialTheme.colorScheme.tertiary
        LinkQuality.WEAK, LinkQuality.LOST -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }
    val open = { vm.onAction(MainAction.Panel(true)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(onClick = open, color = color.copy(alpha = .09f), contentColor = color,
            shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (running) stringResource(info.quality.label) else stringResource(R.string.sc_smart),
                    style = MaterialTheme.typography.labelSmall)
                if (running && info.started > 0) Text(
                    if (info.deadline > 0) "⏱ " + SessionInfo.time(info.deadline - now) else SessionInfo.time(now - info.started),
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
                            val ping = if (info.failures == 0 && info.latency >= 0) " · ${info.latency} ms" else ""
                            Text(stringResource(R.string.sc_quality) + " · " + stringResource(info.quality.label) + ping,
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
