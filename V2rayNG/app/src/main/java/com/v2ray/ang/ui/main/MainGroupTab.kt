package com.v2ray.ang.ui.main

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.window.Dialog
import com.v2ray.ang.handler.PinOperation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.dto.GroupMapItem
import com.v2ray.ang.dto.entities.ServersCache
import kotlinx.coroutines.flow.StateFlow

private val TAB_BAR_PADDING = 3.dp
private val TAB_SPACING = 2.dp
private val TAB_HEIGHT = 30.dp
private val SELECTED_TAB_MARGIN = 12.dp

/**
 * Subscription group tabs: a floating rounded bar whose selected tab is a tinted pill and whose
 * server count is a small badge.
 *
 * While all tabs fit, they share the bar width equally (like Telegram's folder tabs); once they
 * no longer fit, they keep their natural width and the bar scrolls horizontally, keeping the
 * selected tab in view.
 */
@Composable
fun GroupTabBar(
    groups: List<GroupMapItem>,
    selectedTabIndex: Int,
    mainViewModel: MainViewModel,
    onTabClick: (Int) -> Unit,
    onTabLongClick: (GroupMapItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val locks by mainViewModel.lockedIds.collectAsStateWithLifecycle()
    val selectedIndex = selectedTabIndex.coerceIn(0, groups.lastIndex)
    val colors = MaterialTheme.colorScheme
    // The plain surface color equals the screen background in dark mode, so the bar needs its own tone there.
    val dark = colors.surface.luminance() < 0.5f

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = CircleShape,
        color = if (dark) colors.surfaceContainerHigh else colors.surface,
        border = BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = if (dark) 0.6f else 0.35f)),
        shadowElevation = 3.dp
    ) {
        BoxWithConstraints {
            val barPaddingPx = with(LocalDensity.current) { TAB_BAR_PADDING.roundToPx() }
            val availablePx = constraints.maxWidth - 2 * barPaddingPx
            Row(
                Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(TAB_BAR_PADDING)
            ) {
                EqualOrNaturalTabsLayout(availablePx = availablePx) {
                    groups.forEachIndexed { index, group ->
                        key(group.id) {
                            val serverFlow = remember(group.id, mainViewModel) {
                                mainViewModel.serversForGroup(group.id)
                            }
                            GroupTabItem(
                                group = group,
                                locked = group.id in locks,
                                selected = index == selectedIndex,
                                serverFlow = serverFlow,
                                onClick = { onTabClick(index) },
                                onLongClick = if (group.id.isEmpty()) null else {
                                    { onTabLongClick(group) }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Lays the tabs out in a row. If every tab fits in an equal share of [availablePx] they all get
 * that share; otherwise, if they still fit together, the spare space is spread evenly; otherwise
 * they keep their natural width (the parent scrolls).
 */
@Composable
private fun EqualOrNaturalTabsLayout(
    availablePx: Int,
    content: @Composable () -> Unit
) {
    Layout(content = content) { measurables, _ ->
        if (measurables.isEmpty()) return@Layout layout(0, 0) {}

        val spacing = TAB_SPACING.roundToPx()
        val tabHeight = TAB_HEIGHT.roundToPx()
        val count = measurables.size
        val gaps = spacing * (count - 1)
        val natural = measurables.map { it.maxIntrinsicWidth(tabHeight) }
        val equalShare = (availablePx - gaps) / count

        val widths = when {
            availablePx <= 0 -> natural
            natural.all { it <= equalShare } -> List(count) { equalShare }
            natural.sum() + gaps <= availablePx -> {
                val extra = (availablePx - gaps - natural.sum()) / count
                natural.map { it + extra }
            }
            else -> natural
        }

        val placeables = measurables.mapIndexed { i, measurable ->
            measurable.measure(Constraints.fixed(widths[i], tabHeight))
        }
        layout(widths.sum() + gaps, tabHeight) {
            var x = 0
            placeables.forEach { placeable ->
                placeable.placeRelative(x, 0)
                x += placeable.width + spacing
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupTabItem(
    locked: Boolean,
    group: GroupMapItem,
    selected: Boolean,
    serverFlow: StateFlow<List<ServersCache>>,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?
) {
    val servers by serverFlow.collectAsStateWithLifecycle()
    // The default group (empty id) never showed a count.
    val count = if (group.id.isEmpty()) 0 else servers.size
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    val bringIntoView = remember { BringIntoViewRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val marginPx = with(LocalDensity.current) { SELECTED_TAB_MARGIN.toPx() }

    // Bring the tab in with some room around it so the pill never ends up flush against the bar's
    // rounded edge; at the first and last tab the scroll stops at the bar's own inner padding.
    LaunchedEffect(selected, size) {
        if (selected && size != IntSize.Zero) {
            bringIntoView.bringIntoView(
                Rect(-marginPx, 0f, size.width + marginPx, size.height.toFloat())
            )
        }
    }

    // One selectable node: name, count and selected state are announced together.
    Row(
        modifier = Modifier
            .bringIntoViewRequester(bringIntoView)
            .onSizeChanged { size = it }
            .clip(CircleShape)
            .background(if (selected) colors.primary.copy(alpha = 0.12f) else Color.Transparent)
            .combinedClickable(
                role = Role.Tab,
                onClick = onClick,
                onLongClick = onLongClick?.let { longClick ->
                    {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        longClick()
                    }
                }
            )
            .semantics { this.selected = selected }
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (locked) "🔒 ${group.remarks}" else group.remarks,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = if (selected) colors.primary else colors.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        if (count > 0) {
            Spacer(Modifier.width(3.dp))
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
                    .clip(CircleShape)
                    .background(if (selected) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.55f))
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
                    color = if (selected) colors.onPrimary else colors.surface,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
internal fun GroupTabActionDialog(
    locked: Boolean,
    onPin: (PinOperation) -> Unit,
    name: String,
    allowRename: Boolean,
    allowEdit: Boolean,
    allowDelete: Boolean,
    onMove: () -> Unit,
    onRename: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 20.dp, bottom = 8.dp)) {
                Text(
                    name,
                    modifier = Modifier.padding(horizontal = 24.dp),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onMove, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(R.string.group_tab_move),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (allowRename) {
                    TextButton(onClick = onRename, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            stringResource(R.string.group_tab_rename),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                if (allowEdit) {
                    TextButton(onClick = onEdit, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            stringResource(R.string.group_tab_edit),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                if (allowDelete) {
                    TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            stringResource(R.string.group_tab_delete),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.action_cancel), modifier = Modifier.fillMaxWidth())
                }
                if (allowRename) {
                    TextButton(onClick = { onPin(if (locked) PinOperation.UNLOCK else PinOperation.LOCK) }) {
                        Text(stringResource(if (locked) R.string.pin_unlock else R.string.pin_lock), Modifier.fillMaxWidth())
                    }
                    if (locked) TextButton(onClick = { onPin(PinOperation.CHANGE) }) {
                        Text(stringResource(R.string.pin_change), Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
internal fun GroupMoveDialog(
    group: GroupMapItem,
    groups: List<GroupMapItem>,
    onMoveBefore: (String) -> Unit,
    onMoveLast: () -> Unit,
    onDismiss: () -> Unit
) {
    val real = groups.filter { it.id.isNotEmpty() }
    val index = real.indexOfFirst { it.id == group.id }
    val beforeTargets = real.filter { other ->
        val otherIndex = real.indexOfFirst { it.id == other.id }
        other.id != group.id &&
            otherIndex != index + 1 &&
            !(index > 0 && other.id == real.first().id)
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(top = 20.dp, bottom = 8.dp)) {
                Text(
                    stringResource(R.string.group_tab_move_title),
                    modifier = Modifier.padding(horizontal = 24.dp),
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(8.dp))
                Column(
                    Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    if (real.size < 2) {
                        Text(
                            stringResource(R.string.group_tab_move_only_one),
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                        )
                    } else {
                        if (index > 0) {
                            TextButton(
                                onClick = { onMoveBefore(real.first().id) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    stringResource(R.string.group_tab_move_first),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                        beforeTargets.forEach { other ->
                            TextButton(
                                onClick = { onMoveBefore(other.id) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    stringResource(R.string.group_tab_move_before, other.remarks),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                        if (index in 0 until real.lastIndex) {
                            TextButton(onClick = onMoveLast, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    stringResource(R.string.group_tab_move_last),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.action_cancel), modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}
