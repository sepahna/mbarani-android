package com.v2ray.ang.ui.main

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.FreeSubscription
import com.v2ray.ang.dto.GroupMapItem
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.ui.compose.ConfirmDialog
import com.v2ray.ang.ui.compose.LocalDarkTheme
import com.v2ray.ang.ui.compose.QRCodeDialog
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@Composable
fun MainScreen(
    mainViewModel: MainViewModel,
    speedTestViewModel: HomeSpeedTestViewModel,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
) {
    val session by mainViewModel.account.collectAsStateWithLifecycle()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val notices = remember(session.generation, session.page != null) { androidx.compose.material3.SnackbarHostState() }
    val changed = stringResource(R.string.a8_order_changed)
    val orders = session.page?.orders
    val waiting = orders?.any { it.waitingForService } == true ||
        (session.orderNumber != null && orders?.none { it.id == session.orderNumber } == true)
    val dispatch by rememberUpdatedState(onAction)
    LaunchedEffect(waiting, lifecycle, session.generation) {
        while (waiting) {
            kotlinx.coroutines.delay(30_000)
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                dispatch(AccountAction.PollOrders)
            }
        }
    }
    var previous by remember(session.generation, session.page != null) {
        mutableStateOf(emptyMap<Long, String>())
    }
    LaunchedEffect(orders, session.generation) {
        val next = orders.orEmpty().associate { it.id to "${it.status}:${it.issued}:${it.disabled}" }
        val notify = next.any { (id, value) -> previous.containsKey(id) && previous[id] != value }
        previous = next
        if (notify) notices.showSnackbar(changed)
    }
    var serviceTab by rememberSaveable { mutableStateOf(0) }
    val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val groups = uiState.groups
    val isLoading by mainViewModel.isLoading.collectAsStateWithLifecycle()
    val isRunning = uiState.isRunning
    val displayText = mainViewModel.formatStatus(uiState.status)
    val selectedGuid = uiState.selectedGuid
    val doubleColumnDisplay = uiState.doubleColumnDisplay
    val confirmRemove = uiState.confirmRemove
    val shareQRCodeBitmap = uiState.shareQRCodeBitmap

    val isDarkTheme = LocalDarkTheme.current
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showDelAllConfirm by remember { mutableStateOf(false) }
    var showDelDuplicateConfirm by remember { mutableStateOf(false) }
    var showDelInvalidConfirm by remember { mutableStateOf(false) }
    var showRemoveConfirm by rememberSaveable(stateSaver = ServerDeleteTarget.Saver) {
        mutableStateOf<ServerDeleteTarget?>(null)
    }

    var shareTarget by remember { mutableStateOf<Triple<String, ProfileItem, Boolean>?>(null) }
    var tabMenu by remember { mutableStateOf<GroupMapItem?>(null) }
    var moveTarget by remember { mutableStateOf<GroupMapItem?>(null) }
    var deleteTarget by remember { mutableStateOf<GroupMapItem?>(null) }
    var renameGroup by rememberSaveable(stateSaver = GroupRenameTarget.Saver) {
        mutableStateOf<GroupRenameTarget?>(null)
    }
    val removeServer: (String, String) -> Unit = { guid, profileName ->
        if (confirmRemove) {
            showRemoveConfirm = ServerDeleteTarget(guid, profileName)
        } else {
            onAction(MainAction.RemoveServer(guid))
        }
    }

    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { groups.size.coerceAtLeast(1) }
    )

    val lazyListStates = remember { mutableStateMapOf<String, LazyListState>() }
    val lazyGridStates = remember { mutableStateMapOf<String, LazyGridState>() }

    LaunchedEffect(groups) {
        val validGroupIds = groups.map { it.id }.toSet()
        lazyListStates.keys.retainAll(validGroupIds)
        lazyGridStates.keys.retainAll(validGroupIds)
    }

    LaunchedEffect(groups, uiState.selectedGroupId) {
        if (groups.isEmpty()) return@LaunchedEffect
        val selectedIndex = groups.indexOfFirst { it.id == uiState.selectedGroupId }
            .takeIf { it >= 0 } ?: 0
        if (!pagerState.isScrollInProgress && pagerState.settledPage != selectedIndex) {
            pagerState.scrollToPage(selectedIndex)
        }
    }

    val latestGroups by rememberUpdatedState(groups)

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val currentGroups = latestGroups
                if (page in currentGroups.indices) {
                    onAction(MainAction.SelectGroup(currentGroups[page].id))
                }
            }
    }

    MainDialogs(
        showDelAllConfirm = showDelAllConfirm,
        onDismissDelAll = { showDelAllConfirm = false },
        onConfirmDelAll = { showDelAllConfirm = false; onAction(MainAction.RemoveAllServers) },
        showDelDuplicateConfirm = showDelDuplicateConfirm,
        onDismissDelDuplicate = { showDelDuplicateConfirm = false },
        onConfirmDelDuplicate = { showDelDuplicateConfirm = false; onAction(MainAction.RemoveDuplicateServers) },
        showDelInvalidConfirm = showDelInvalidConfirm,
        onDismissDelInvalid = { showDelInvalidConfirm = false },
        onConfirmDelInvalid = { showDelInvalidConfirm = false; onAction(MainAction.RemoveInvalidServers) },
        showRemoveConfirm = showRemoveConfirm,
        onDismissRemove = { showRemoveConfirm = null },
        onConfirmRemove = { guid -> showRemoveConfirm = null; onAction(MainAction.RemoveServer(guid)) }
    )

    if (shareTarget != null) {
        val (guid, profile, more) = shareTarget!!
        ShareMethodDialog(
            guid = guid,
            profile = profile,
            more = more,
            allowShareAndEdit = !FreeSubscription.isFree(profile.subscriptionId) &&
                !FreeSubscription.isFree(uiState.selectedGroupId),
            onDismiss = { shareTarget = null },
            onAction = onAction,
            onRemove = removeServer,
        )
    }
    if (shareQRCodeBitmap != null) {
        QRCodeDialog(bitmap = shareQRCodeBitmap, onDismiss = { onAction(MainAction.DismissQRCodeDialog) })
    }
    tabMenu?.let { group ->
        GroupTabActionDialog(
            name = group.remarks,
            allowRename = group.id != AppConfig.FREE_SUBSCRIPTION_ID,
            allowEdit = group.id != AppConfig.FREE_SUBSCRIPTION_ID,
            allowDelete = group.id != AppConfig.FREE_SUBSCRIPTION_ID,
            onMove = {
                tabMenu = null
                moveTarget = group
            },
            onRename = {
                tabMenu = null
                renameGroup = GroupRenameTarget(group.id, group.remarks)
            },
            onEdit = {
                tabMenu = null
                onAction(MainAction.EditSubscription(group.id))
            },
            onDelete = {
                tabMenu = null
                deleteTarget = group
            },
            onDismiss = { tabMenu = null }
        )
    }
    moveTarget?.let { group ->
        GroupMoveDialog(
            group = group,
            groups = groups,
            onMoveBefore = { beforeId ->
                mainViewModel.moveSubscription(group.id, beforeId)
                moveTarget = null
            },
            onMoveLast = {
                mainViewModel.moveSubscription(group.id, null)
                moveTarget = null
            },
            onDismiss = { moveTarget = null }
        )
    }
    renameGroup?.let { target ->
        NamePromptDialog(
            title = stringResource(R.string.group_tab_rename_title),
            initialName = target.name,
            onConfirm = { name ->
                onAction(MainAction.RenameGroup(target.groupId, name))
                renameGroup = null
            },
            onDismiss = { renameGroup = null }
        )
    }
    deleteTarget?.let { group ->
        ConfirmDialog(
            title = stringResource(R.string.group_tab_delete_title),
            message = stringResource(R.string.group_tab_delete_message, group.remarks),
            confirmText = stringResource(R.string.action_yes),
            dismissText = stringResource(R.string.action_no),
            onConfirm = { mainViewModel.deleteSubscription(group.id) },
            onDismiss = { deleteTarget = null }
        )
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            MainDrawerContent(
                drawerState = drawerState,
                onNavigate = { route ->
                    scope.launch { drawerState.close() }
                    onNavigate(route)
                }
            )
        }
    ) {
        Scaffold(
            snackbarHost = { androidx.compose.material3.SnackbarHost(notices) },
            contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
            topBar = {
                MainTopBar(
                    isLoading = isLoading,
                    showSearch = showSearch,
                    searchQuery = searchQuery,
                    onSearchQueryChange = { query: String ->
                        searchQuery = query
                        onAction(MainAction.Search(query))
                    },
                    onSearchClose = {
                        searchQuery = ""
                        onAction(MainAction.Search(""))
                        showSearch = false
                    },
                    onSearchToggle = { show: Boolean -> showSearch = show },
                    onMenuClick = {
                        if (serviceTab == 0) scope.launch { drawerState.open() }
                        else onNavigate(MainDestination.Settings)
                    },
                    onAction = onAction,
                    isWebsiteScreen = serviceTab != 0,
                    onMoreMenuAction = { action ->
                        when (action) {
                            MainMoreMenuAction.RestartService -> onAction(MainAction.RestartService)
                            MainMoreMenuAction.DeleteAll -> showDelAllConfirm = true
                            MainMoreMenuAction.DeleteDuplicate -> showDelDuplicateConfirm = true
                            MainMoreMenuAction.DeleteInvalid -> showDelInvalidConfirm = true
                            MainMoreMenuAction.ExportAll -> onAction(MainAction.ExportAll)
                            MainMoreMenuAction.LocateSelected -> onAction(MainAction.LocateSelectedServer)
                            MainMoreMenuAction.SortByTestResults -> onAction(MainAction.SortByTestResults)
                            MainMoreMenuAction.TestAll -> onAction(MainAction.TestAllServers)
                            MainMoreMenuAction.TestAllRealPing -> onAction(MainAction.TestRealAllServers)
                            MainMoreMenuAction.UpdateSubscriptions -> onAction(MainAction.UpdateSubscriptions)
                        }
                    }
                )
            },
            bottomBar = {
                Column {
                if (serviceTab == 0) MainBottomBar(
                    displayText = displayText,
                    isRunning = isRunning,
                    isDarkTheme = isDarkTheme,
                    onAction = onAction
                )
                WebsiteTheme { BridgeNavigation(serviceTab) { serviceTab = it } }
                }
            },
            floatingActionButton = {},
        ) { innerPadding ->
            val layoutDirection = LocalLayoutDirection.current

            if (serviceTab == 3 || serviceTab == 4) {
                val account by mainViewModel.account.collectAsStateWithLifecycle()
                WebsiteTheme { AccountPage(account, onAction, Modifier.fillMaxSize(), innerPadding, serviceTab == 3) }
            } else if (serviceTab == 1 || serviceTab == 2) {
                val catalog by mainViewModel.catalog.collectAsStateWithLifecycle()
                val account by mainViewModel.account.collectAsStateWithLifecycle()
                WebsiteTheme {
                SitePage(
                    tab = serviceTab,
                    state = catalog,
                    onAction = onAction,
                    account = account,
                    onAccountAction = onAction,
                    onOpenAccount = { serviceTab = 4 },
                    onSelectTab = { serviceTab = it },
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                )
                }
            } else if (groups.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    HomeLineCarousel(
                        mainViewModel = mainViewModel,
                        speedTestViewModel = speedTestViewModel,
                        vpnRunning = isRunning,
                        onRefresh = { onAction(MainAction.RefreshLine) },
                    )
                if (groups.size > 1) {
                        GroupTabBar(
                            groups = groups,
                            selectedTabIndex = pagerState.currentPage.coerceIn(0, groups.lastIndex),
                            mainViewModel = mainViewModel,
                            onTabClick = { targetIndex ->
                                scope.launch {
                                    pagerState.navigateToPageOptimized(
                                        targetPage = targetIndex,
                                        animateAdjacentPage = true
                                    )
                                }
                            },
                            onTabLongClick = { tabMenu = it }
                        )
                    }

                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        userScrollEnabled = true,
                        beyondViewportPageCount = 1,
                        key = { page -> groups.getOrNull(page)?.id ?: "group-page-$page" }
                    ) { page ->
                        val group = groups.getOrNull(page) ?: return@HorizontalPager

                        GroupPagerPage(
                            groupId = group.id,
                            mainViewModel = mainViewModel,
                            selectedGuid = selectedGuid,
                            locateTarget = uiState.locateTarget,
                            doubleColumnDisplay = doubleColumnDisplay,
                            searchQuery = searchQuery,
                            lazyListStates = lazyListStates,
                            lazyGridStates = lazyGridStates,
                            onSelectServer = { guid -> onAction(MainAction.SelectServer(guid)) },
                            onEditServer = { guid, profile ->
                                if (!FreeSubscription.isFree(group.id)) {
                                    onAction(MainAction.EditServer(guid, profile))
                                }
                            },
                            onShareServer = { guid, profile ->
                                if (!FreeSubscription.isFree(group.id)) {
                                    shareTarget = Triple(guid, profile, false)
                                }
                            },
                            onMoreServer = { guid, profile ->
                                shareTarget = Triple(guid, profile, true)
                            },
                            onRemoveServer = removeServer,
                            onPingServer = { guid -> onAction(MainAction.TestServerRealPing(guid)) },
                            usageInfo = group.usageInfo,
                            groupTitle = group.remarks,
                            onOpenLink = { url -> onAction(MainAction.OpenSubscriptionLink(url)) },
                            contentPadding = PaddingValues(
                                start = 0.dp,
                                top = 0.dp,
                                end = 0.dp,
                                bottom = 80.dp
                            )
                        )
                    }
                }
            }
        }
    }
}
