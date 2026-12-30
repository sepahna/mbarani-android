package com.v2ray.ang.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.LocateTarget
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.SubscriptionUsageInfo
import com.v2ray.ang.handler.FreeSubscription
import com.v2ray.ang.handler.GroupLocks
import com.v2ray.ang.ui.compose.ItemDivider
import com.v2ray.ang.ui.compose.ReorderableGridItem
import com.v2ray.ang.ui.compose.ReorderableListItem
import com.v2ray.ang.ui.compose.colorConfigType
import androidx.compose.ui.graphics.Color
import com.v2ray.ang.ui.compose.colorPing
import com.v2ray.ang.ui.compose.colorPingIdle
import com.v2ray.ang.ui.compose.colorPingRed
import com.v2ray.ang.ui.compose.colorPingSlow
import com.v2ray.ang.ui.compose.verticalScrollbar
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import sh.calvin.reorderable.rememberReorderableLazyListState
import kotlin.math.abs

@Composable
fun GroupPagerPage(
    groupId: String,
    mainViewModel: MainViewModel,
    selectedGuid: String?,
    locateTarget: LocateTarget?,
    doubleColumnDisplay: Boolean,
    searchQuery: String,
    lazyListStates: MutableMap<String, LazyListState>,
    lazyGridStates: MutableMap<String, LazyGridState>,
    onSelectServer: (String) -> Unit,
    onEditServer: (String, ProfileItem) -> Unit,
    onShareServer: (String, ProfileItem) -> Unit,
    onMoreServer: (String, ProfileItem) -> Unit,
    onPingServer: (String) -> Unit,
    usageInfo: SubscriptionUsageInfo?,
    groupTitle: String,
    onOpenLink: (String) -> Unit,
    contentPadding: PaddingValues
) {
    val groupStateFlow = remember(groupId) {
        mainViewModel.serverGroupState(groupId)
    }
    val groupState by groupStateFlow.collectAsStateWithLifecycle()
    val locked by mainViewModel.lockedIds.collectAsStateWithLifecycle()
    val preferences by mainViewModel.serverPreferences.collectAsStateWithLifecycle()
    val displayed = remember(groupState.rows, preferences.pins) {
        preferences.ordered(groupState.rows) { it.guid }
    }
    val canReorder = groupId.isNotEmpty() && searchQuery.isEmpty()
    val actions = remember(
        preferences,
        onSelectServer,
        onEditServer,
        onShareServer,
        onMoreServer,
        onPingServer,
    ) {
        ServerRowActions(
            preferences = preferences,
            select = onSelectServer,
            edit = onEditServer,
            share = onShareServer,
            more = onMoreServer,
            ping = onPingServer,
        )
    }
    // The box floats over the list (the list scrolls underneath it), so the list is padded by the box height.
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    var infoHeightPx by remember { mutableIntStateOf(0) }
    val listPadding = if (usageInfo == null) {
        contentPadding
    } else {
        PaddingValues(
            start = contentPadding.calculateStartPadding(layoutDirection),
            top = contentPadding.calculateTopPadding() + with(density) { infoHeightPx.toDp() },
            end = contentPadding.calculateEndPadding(layoutDirection),
            bottom = contentPadding.calculateBottomPadding()
        )
    }

    Box(Modifier.fillMaxSize()) {
        if (FreeSubscription.isFree(groupId) && groupState.rows.isEmpty()) {
            FreeGroupEmptyState(
                onOpenBuy = { onOpenLink("${AppConfig.SITE_URL}/plans") },
                onCheckFree = { mainViewModel.onAction(MainAction.CheckFreeConfigs) },
                contentPadding = listPadding
            )
        } else {
            ServerListPage(
                locked = locked,
                rows = displayed,
                selectedGuid = selectedGuid,
                locateTarget = locateTarget?.takeIf { it.groupId == groupId },
                canReorder = canReorder,
                doubleColumnDisplay = doubleColumnDisplay,
                groupId = groupId,
                lazyListStates = lazyListStates,
                lazyGridStates = lazyGridStates,
                actions = actions,
                onLocateHandled = { mainViewModel.onAction(MainAction.LocateHandled) },
                onMoveServer = { fromIndex, toIndex ->
                    val from = displayed.getOrNull(fromIndex)
                    val to = displayed.getOrNull(toIndex)
                    if (from != null && to != null && (from.guid in preferences.pins) == (to.guid in preferences.pins)) {
                        mainViewModel.moveServer(groupId,
                            groupState.rows.indexOfFirst { it.guid == from.guid },
                            groupState.rows.indexOfFirst { it.guid == to.guid })
                    }
                },
                contentPadding = listPadding
            )
        }
        if (usageInfo != null) {
            SubscriptionInfoCard(
                info = usageInfo,
                fallbackTitle = groupTitle,
                onOpenLink = onOpenLink,
                onRefresh = { mainViewModel.onAction(MainAction.UpdateGroupSubscription(groupId)) },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .onSizeChanged { infoHeightPx = it.height }
            )
        }
    }
}

@Composable
private fun FreeGroupEmptyState(
    onOpenBuy: () -> Unit,
    onCheckFree: () -> Unit,
    contentPadding: PaddingValues
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.free_group_empty_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.free_group_empty_message),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onOpenBuy,
            shape = RoundedCornerShape(16.dp)
        ) {
            Text(stringResource(R.string.title_site_buy))
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = onCheckFree,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text(
                text = stringResource(R.string.free_group_check),
                textAlign = TextAlign.Center
            )
        }
    }
}

private class ServerRowActions(
    val preferences: ServerPreferences,
    val select: (String) -> Unit,
    val edit: (String, ProfileItem) -> Unit,
    val share: (String, ProfileItem) -> Unit,
    val more: (String, ProfileItem) -> Unit,
    val ping: (String) -> Unit,
)

@Composable
private fun ServerListPage(
    locked: Set<String>,
    rows: List<ServerRowUiModel>,
    selectedGuid: String?,
    locateTarget: LocateTarget?,
    canReorder: Boolean,
    doubleColumnDisplay: Boolean,
    groupId: String,
    lazyListStates: MutableMap<String, LazyListState>,
    lazyGridStates: MutableMap<String, LazyGridState>,
    actions: ServerRowActions,
    onLocateHandled: () -> Unit,
    onMoveServer: (Int, Int) -> Unit,
    contentPadding: PaddingValues
) {
    if (doubleColumnDisplay) {
        val gridState = remember(groupId) {
            lazyGridStates.getOrPut(groupId) { LazyGridState() }
        }
        val reorderableGridState = if (canReorder) {
            rememberReorderableLazyGridState(gridState) { from, to ->
                onMoveServer(from.index, to.index)
            }
        } else null

        LocateTargetEffect(locateTarget, rows, gridState, onLocateHandled)
        val allowShareAndEdit = !FreeSubscription.isFree(groupId) && groupId !in locked

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = gridState,
            modifier = Modifier
                .fillMaxSize()
                .verticalScrollbar(gridState),
            contentPadding = contentPadding
        ) {
            itemsIndexed(items = rows, key = { _, item -> item.guid }) { _, row ->
                val content: @Composable () -> Unit = {
                    ServerItemColumn(
                        row = row,
                        isSelected = row.guid == selectedGuid,
                        doubleColumnDisplay = true,
                        allowShareAndEdit = allowShareAndEdit && !GroupLocks.protects(locked, row.profile.subscriptionId) && !FreeSubscription.isFree(row.profile.subscriptionId),
                        actions = actions
                    )
                }
                if (canReorder && reorderableGridState != null) {
                    ReorderableItem(
                        reorderableGridState,
                        key = row.guid
                    ) { isDragging ->
                        ReorderableGridItem(
                            scope = this,
                            isDragging = isDragging
                        ) { content() }
                    }
                } else {
                    content()
                }
            }
        }
    } else {
        val listState = remember(groupId) {
            lazyListStates.getOrPut(groupId) { LazyListState() }
        }
        val reorderableState = if (canReorder) {
            rememberReorderableLazyListState(listState) { from, to ->
                onMoveServer(from.index, to.index)
            }
        } else null

        LocateTargetEffect(locateTarget, rows, listState, onLocateHandled)
        val allowShareAndEdit = !FreeSubscription.isFree(groupId) && groupId !in locked

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .verticalScrollbar(listState),
            contentPadding = contentPadding
        ) {
            itemsIndexed(items = rows, key = { _, item -> item.guid }) { _, row ->
                if (canReorder && reorderableState != null) {
                    ReorderableItem(
                        reorderableState,
                        key = row.guid
                    ) { isDragging ->
                        ReorderableListItem(
                            scope = this,
                            isDragging = isDragging
                        ) {
                            ServerItemRow(
                                row = row,
                                isSelected = row.guid == selectedGuid,
                                allowShareAndEdit = allowShareAndEdit && !GroupLocks.protects(locked, row.profile.subscriptionId) && !FreeSubscription.isFree(row.profile.subscriptionId),
                                actions = actions
                            )
                        }
                        ItemDivider()
                    }
                } else {
                    ServerItemRow(
                        row = row,
                        isSelected = row.guid == selectedGuid,
                        allowShareAndEdit = allowShareAndEdit && !GroupLocks.protects(locked, row.profile.subscriptionId) && !FreeSubscription.isFree(row.profile.subscriptionId),
                        actions = actions
                    )
                    ItemDivider()
                }
            }
        }
    }
}

@Composable
private fun LocateTargetEffect(
    target: LocateTarget?,
    rows: List<ServerRowUiModel>,
    state: LazyListState,
    onHandled: () -> Unit,
) {
    if (target == null) return
    LaunchedEffect(target, rows) {
        val index = rows.indexOfFirst { it.guid == target.serverGuid }
        if (index < 0) return@LaunchedEffect
        state.scrollToItem(index, -state.layoutInfo.viewportSize.height / 3)
        onHandled()
    }
}

@Composable
private fun LocateTargetEffect(
    target: LocateTarget?,
    rows: List<ServerRowUiModel>,
    state: LazyGridState,
    onHandled: () -> Unit,
) {
    if (target == null) return
    LaunchedEffect(target, rows) {
        val index = rows.indexOfFirst { it.guid == target.serverGuid }
        if (index < 0) return@LaunchedEffect
        state.scrollToItem(index, -state.layoutInfo.viewportSize.height / 3)
        onHandled()
    }
}

@Composable
private fun ServerItemRow(
    row: ServerRowUiModel,
    isSelected: Boolean,
    allowShareAndEdit: Boolean,
    actions: ServerRowActions
) {
    ServerListItem(
        row = row,
        isSelected = isSelected,
        doubleColumnDisplay = false,
        allowShareAndEdit = allowShareAndEdit,
        actions = actions
    )
}

@Composable
private fun ServerItemColumn(
    row: ServerRowUiModel,
    isSelected: Boolean,
    doubleColumnDisplay: Boolean,
    allowShareAndEdit: Boolean,
    actions: ServerRowActions
) {
    Column {
        ServerListItem(
            row = row,
            isSelected = isSelected,
            doubleColumnDisplay = doubleColumnDisplay,
            allowShareAndEdit = allowShareAndEdit,
            actions = actions
        )
        ItemDivider()
    }
}

@Composable
private fun ServerListItem(
    row: ServerRowUiModel,
    isSelected: Boolean,
    doubleColumnDisplay: Boolean,
    allowShareAndEdit: Boolean,
    actions: ServerRowActions
) {
    val preferences = actions.preferences
    val markerColor = MaterialTheme.colorScheme.primary
    val testResult = when {
        row.testDelayMillis == 0L -> ""
        row.testDelayMillis < 0L -> "—"
        else -> stringResource(R.string.server_test_delay_value, row.testDelayMillis)
    }
    val pingColor = pingColor(row.testDelayMillis)
    val selectedStateDescription = if (isSelected) {
        stringResource(R.string.acc_selected_server)
    } else {
        null
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                if (isSelected) {
                    val x = if (layoutDirection == LayoutDirection.Ltr) 6.dp.toPx() else size.width - 10.dp.toPx()
                    val inset = 10.dp.toPx()
                    drawRect(markerColor, Offset(x, inset), Size(4.dp.toPx(), (size.height - 2 * inset).coerceAtLeast(0f)))
                }
            }
            .semantics {
                if (selectedStateDescription != null) {
                    stateDescription = selectedStateDescription
                }
            }
            .clickable { actions.select(row.guid) }
    ) {
        Spacer(Modifier.width(10.dp))

        if (preferences.density != ListDensity.Normal) {
            Row(Modifier.weight(1f).heightIn(min = 48.dp).padding(start = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = if (preferences.density == ListDensity.Compact) 10.dp else 2.dp)) {
                    ServerName(row, preferences, Modifier.fillMaxWidth())
                    if (preferences.density == ListDensity.Compact) {
                        val subtitle = when {
                            row.statistics.isBlank() -> row.typeDescription
                            row.typeDescription.isBlank() -> row.statistics
                            else -> "${row.typeDescription} · ${row.statistics}"
                        }
                        Text(subtitle,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Text(testResult, Modifier.clickable { actions.ping(row.guid) }.padding(horizontal = 4.dp),
                    color = pingColor, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                IconButton(onClick = { actions.more(row.guid, row.profile) }) {
                    Icon(painterResource(R.drawable.ic_more_vert_24dp), stringResource(R.string.acc_more))
                }
            }
            return@Row
        }
        Column(
            Modifier
                .weight(1f)
                .padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ServerName(row, preferences, Modifier.weight(1f))
                if (doubleColumnDisplay) {
                    IconButton(onClick = { actions.more(row.guid, row.profile) }, Modifier.size(36.dp)) {
                        Icon(
                            painterResource(R.drawable.ic_more_vert_24dp),
                            stringResource(R.string.acc_more),
                            Modifier.size(24.dp)
                        )
                    }
                } else {
                    IconButton(onClick = { actions.ping(row.guid) }, Modifier.size(36.dp)) {
                        Icon(
                            painterResource(R.drawable.ic_speed_24dp),
                            stringResource(R.string.title_real_ping_all_server),
                            Modifier.size(24.dp)
                        )
                    }
                    if (allowShareAndEdit) {
                        IconButton(onClick = { actions.share(row.guid, row.profile) }, Modifier.size(36.dp)) {
                            Icon(
                                painterResource(R.drawable.ic_share_24dp),
                                stringResource(R.string.title_configuration_share),
                                Modifier.size(24.dp)
                            )
                        }
                        IconButton(onClick = { actions.edit(row.guid, row.profile) }, Modifier.size(36.dp)) {
                            Icon(
                                painterResource(R.drawable.ic_edit_24dp),
                                stringResource(R.string.acc_edit),
                                Modifier.size(24.dp)
                            )
                        }
                    }
                    IconButton(onClick = { actions.more(row.guid, row.profile) }, Modifier.size(36.dp)) {
                        Icon(
                            painterResource(R.drawable.ic_more_vert_24dp),
                            stringResource(R.string.acc_more),
                            Modifier.size(24.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (row.subscriptionBadge.isNotBlank()) {
                    Box(
                        Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)), Alignment.Center
                    ) {
                        Text(row.subscriptionBadge.uppercase(), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                }
                Text(
                    row.statistics,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        row.typeDescription,
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodySmall,
                        color = colorConfigType,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (row.importDateText.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            row.importDateText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
                            color = colorImportDate,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                if (testResult.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(pingColor)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            testResult,
                            style = MaterialTheme.typography.bodySmall,
                            color = pingColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private val colorImportDate = Color(0xFF8A8A8A)

private fun pingColor(delayMillis: Long): Color = when {
    delayMillis < 0L -> colorPingIdle
    delayMillis < 300L -> colorPing
    delayMillis < 800L -> colorPingSlow
    else -> colorPingRed
}

internal suspend fun PagerState.navigateToPageOptimized(
    targetPage: Int,
    animateAdjacentPage: Boolean = true
) {
    if (pageCount <= 0) return
    val target = targetPage.coerceIn(0, pageCount - 1)
    val current = settledPage.coerceIn(0, pageCount - 1)
    if (target == current) return

    if (abs(target - current) == 1 && animateAdjacentPage) {
        animateScrollToPage(target)
    } else {
        scrollToPage(target)
    }
}

@Composable
private fun ServerName(row: ServerRowUiModel, preferences: ServerPreferences, modifier: Modifier) {
    val normal = preferences.density == ListDensity.Normal
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (row.guid in preferences.pins) Icon(painterResource(R.drawable.ic_server_pin), stringResource(R.string.pin_remove),
            Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
        if (row.guid in preferences.stars) Icon(painterResource(R.drawable.ic_server_star), stringResource(R.string.star_remove),
            Modifier.size(16.dp), tint = androidx.compose.ui.graphics.Color(0xFFE6A321))
        Text(row.remarks, style = if (normal) MaterialTheme.typography.bodyLarge
            else MaterialTheme.typography.bodyMedium, maxLines = if (normal) 2 else 1, overflow = TextOverflow.Ellipsis)
    }
}
