package com.v2ray.ang.ui.main

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.dto.GroupMapItem
import com.v2ray.ang.dto.LocateTarget
import com.v2ray.ang.dto.RealPingResult
import com.v2ray.ang.dto.ServerSortMode
import com.v2ray.ang.dto.TestServiceMessage
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.ServersCache
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.extension.delay
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.extension.matchesPattern
import com.v2ray.ang.extension.moveItem
import com.v2ray.ang.handler.FreeSubscription
import com.v2ray.ang.handler.GroupLocks
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.ConnectionMonitor
import com.v2ray.ang.handler.SessionInfo
import com.v2ray.ang.helper.MessageHelper
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import com.v2ray.ang.handler.PinResult
import com.v2ray.ang.handler.SubscriptionInfoParser
import com.v2ray.ang.ui.base.BaseViewModel
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.PatternSyntaxException

private fun applyTestDelayResults(
    servers: List<ServersCache>,
    updates: Map<String, Long>,
): List<ServersCache> = servers.map { server ->
    val delayMillis = updates[server.guid]
    if (delayMillis == null || delayMillis == server.testDelayMillis) {
        server
    } else {
        server.copy(testDelayMillis = delayMillis)
    }
}

private fun applyTestDelayResultsToRows(
    rows: List<ServerRowUiModel>,
    updates: Map<String, Long>,
): List<ServerRowUiModel> = rows.map { row ->
    val delayMillis = updates[row.guid]
    if (delayMillis == null || delayMillis == row.testDelayMillis) {
        row
    } else {
        row.copy(testDelayMillis = delayMillis)
    }
}

class MainViewModel(
    application: Application,
    private val dataSource: MainDataSource
) : BaseViewModel(application) {

    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default
    private val preloadDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)

    // ---------- UI state ----------
    private val _uiState = MutableStateFlow(
        MainUiState(
            selectedGroupId = dataSource.getSelectedSubscriptionId(),
            selectedGuid = dataSource.getSelectServer(),
            confirmRemove = dataSource.getConfirmRemove(),
            doubleColumnDisplay = dataSource.getDoubleColumnDisplay()
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _homeLine = MutableStateFlow(HomeLineState())
    val homeLine: StateFlow<HomeLineState> = _homeLine.asStateFlow()
    private var lineLookupJob: Job? = null

    internal val panel = MutableStateFlow(false)
    internal val display = MutableStateFlow(GraphOptions())
    private var smartId: String? = null
    private var smartGroup: String? = null
    private val measured = mutableMapOf<String, Long>()
    internal val ready = MutableStateFlow<String?>(null)
    private var pendingGuid: String? = null
    private var previousSession = SessionInfo()
    internal val session = flow {
        while (true) {
            emit(if (uiState.value.isRunning) ConnectionMonitor.readInfo() else SessionInfo())
            kotlinx.coroutines.delay(1000)
        }
    }.flowOn(ioDispatcher).onEach { next ->
        if (next.switches > 0 && (next.started != previousSession.started || next.switches != previousSession.switches)) {
            refreshSelectedGuid()
            refreshEndpoint(settle = true)
        }
        previousSession = next
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), SessionInfo())

    private fun sessionCommand(started: Long, command: String) {
        MessageHelper.sendMsg2ServiceForResult(getApplication<Application>(), AppConfig.MSG_SESSION_CONTROL,
            "$started|$command") { if (!it) toastError(R.string.toast_action_not_allowed) }
    }

    internal fun cancelSmart() {
        if (smartId != null && smartId == testRequests.bulk?.id) cancelAllPing()
        smartId = null
        smartGroup = null
        pendingGuid = null
        ready.value = null
        measured.clear()
    }

    internal fun consumeReady(guid: String): Boolean {
        if (ready.value != guid || uiState.value.isRunning || smartId == null ||
            smartGroup != uiState.value.selectedGroupId || currentServers().none { it.guid == guid }) {
            cancelSmart()
            return false
        }
        cancelSmart()
        updateSelectedGuid(guid)
        pendingGuid = guid
        return true
    }

    private fun chooseSmart(request: MainTestRequests.Bulk) {
        val samples = measured.toMap()
        val stars = preferences.value.stars
        viewModelScope.launch {
            val winner = withContext(ioDispatcher) {
                val members = dataSource.getServerGuidList(request.groupId).filter {
                    samples.containsKey(it) && dataSource.decodeServerConfig(it)?.let { profile ->
                        SessionInfo.member(request.groupId, profile.subscriptionId)
                    } == true
                }
                SessionInfo.best(members, stars, samples)
            }
            if (request.id != smartId || request.groupId != uiState.value.selectedGroupId || uiState.value.isRunning) return@launch
            if (winner == null) {
                cancelSmart()
                toastError(R.string.sc_none)
            } else ready.value = winner
        }
    }

    // ---------- Keyword filtering ----------
    @Volatile
    private var keywordFilter: String = ""
    private var filterJob: Job? = null

    // ---------- Groups & cache ----------
    private val cacheMutex = Mutex()
    private val groupDataCache = mutableMapOf<String, List<ServersCache>>()
    private val groupUiFlows = ConcurrentHashMap<String, MutableStateFlow<ServerGroupUiState>>()
    private val groupServerFlows = ConcurrentHashMap<String, StateFlow<List<ServersCache>>>()
    private val groupLoadMutexes = ConcurrentHashMap<String, Mutex>()
    private val serverOrderPersistenceJobs = mutableMapOf<String, Job>()

    private var setupGroupJob: Job? = null
    private var preloadJob: Job? = null
    private var selectedGroupLoadJob: Job? = null
    private var reloadJob: Job? = null
    private var testResultFlushJob: Job? = null
    private val pendingTestResults = linkedMapOf<String, Long>()

    private val testRequests = MainTestRequests()
    private var bulkTestJob: Job? = null

    private val initialPageReady = CompletableDeferred<Unit>()

    // ---------- Service events ----------
    private val preferenceMutex = Mutex()
    private val preferences = MutableStateFlow(ServerPreferences())
    internal val serverPreferences = preferences.asStateFlow()

    private fun updatePreferences(change: (ServerPreferences) -> ServerPreferences) {
        viewModelScope.launch {
            preferenceMutex.withLock {
                val previous = preferences.value
                val next = change(previous)
                withContext(ioDispatcher) { next.save(previous) }
                preferences.value = next
            }
        }
    }

    init {
        viewModelScope.launch {
            preferenceMutex.withLock {
                preferences.value = withContext(ioDispatcher) { ServerPreferences.load() }
            }
        }
        collectServiceEvents()
        setupGroupTab()
    }

    private fun collectServiceEvents() {
        viewModelScope.launch {
            dataSource.mainServiceEvent.collect { event ->
                handleServiceEvent(event)
            }
        }
    }

    private fun handleServiceEvent(event: MainServiceEvent) {
        when (event) {
            MainServiceEvent.StateRunning -> updateRunningState(true, clearTestingText = false)
            MainServiceEvent.StateNotRunning -> updateRunningState(false, clearTestingText = false)
            MainServiceEvent.StateStartSuccess -> {
                pendingGuid?.let { guid ->
                    pendingGuid = null
                    viewModelScope.launch {
                        val active = withContext(ioDispatcher) { ConnectionMonitor.readInfo() }
                        if (uiState.value.isRunning) sessionCommand(active.started, "smart|$guid")
                    }
                }
                toastSuccess(R.string.toast_services_success)
                updateRunningState(true)
            }

            is MainServiceEvent.StateStartFailure -> {
                pendingGuid = null
                if (!event.message.isNullOrBlank()) {
                    toastError(event.message)
                } else {
                    toastError(R.string.toast_services_failure)
                }
                updateRunningState(false)
            }

            MainServiceEvent.StateStopSuccess -> {
                pendingGuid = null
                updateRunningState(false)
            }
            is MainServiceEvent.Traffic -> {
                if (!uiState.value.isRunning) return
                _homeLine.update { state ->
                    state.withTraffic(
                        uploadBytes = event.sample.uploadBytes,
                        downloadBytes = event.sample.downloadBytes,
                        elapsedMillis = event.sample.elapsedMillis,
                        sessionUploadBytes = event.sample.sessionUploadBytes,
                        sessionDownloadBytes = event.sample.sessionDownloadBytes,
                    )
                }
            }
            is MainServiceEvent.MeasureDelayResult -> {
                if (!uiState.value.isRunning || !testRequests.completeCurrent(event.requestId)) return
                _uiState.update { it.copy(isTesting = testRequests.isTesting, status = MainStatus.ConnectionTest(event.result)) }
            }

            is MainServiceEvent.MeasureConfigSuccess -> {
                if (testRequests.singleOrNull(event.requestId) != null) {
                    val delayMillis = event.result.delayMillis
                    val guid = event.result.guid
                    viewModelScope.launch {
                        applyDelayToCache(guid, delayMillis)
                        applyDelayToOpenGroups(guid, delayMillis)
                    }
                    return
                }
                val request = testRequests.bulk?.takeIf { it.id == event.requestId } ?: return
                if (smartId == request.id) measured[event.result.guid] = event.result.delayMillis
                queueTestResult(event.result, request)
            }

            is MainServiceEvent.MeasureConfigNotify -> {
                if (event.requestId == testRequests.bulk?.id) {
                    _uiState.update { it.copy(status = MainStatus.TestProgress(event.progress)) }
                }
            }

            is MainServiceEvent.MeasureConfigFinish -> {
                if (testRequests.completeSingle(event.requestId) != null) {
                    if (testRequests.bulk == null) resetTestStatus()
                    return
                }
                val request = testRequests.bulk?.takeIf { it.id == event.requestId } ?: return
                val scheduledFlush = testResultFlushJob
                testResultFlushJob = viewModelScope.launch {
                    scheduledFlush?.cancelAndJoin()
                    if (testRequests.bulk?.id != request.id) return@launch
                    flushPendingTestResults(request)
                    onTestsFinished(request.id)
                }
            }

            is MainServiceEvent.MeasureDelayCancelled -> {
                if (testRequests.completeCurrent(event.requestId)) resetTestStatus()
            }

            is MainServiceEvent.MeasureConfigCancelled -> {
                val singleCancelled = testRequests.completeSingle(event.requestId) != null
                val bulkCancelled = testRequests.completeBulk(event.requestId) != null
                if (bulkCancelled) cancelPendingTestResults()
                if (event.requestId == smartId) cancelSmart()
                if (singleCancelled || bulkCancelled) resetTestStatus()
            }
        }
    }

    private fun queueTestResult(result: RealPingResult, request: MainTestRequests.Bulk) {
        pendingTestResults[result.guid] = result.delayMillis
        if (testResultFlushJob?.isActive == true) return

        testResultFlushJob = viewModelScope.launch {
            while (pendingTestResults.isNotEmpty()) {
                delay(TEST_RESULT_FLUSH_INTERVAL_MS)
                flushPendingTestResults(request)
            }
        }
    }

    private suspend fun flushPendingTestResults(request: MainTestRequests.Bulk) {
        if (pendingTestResults.isEmpty()) return
        if (testRequests.bulk?.id != request.id) return

        val updates = cacheMutex.withLock {
            val drained = pendingTestResults.toMap()
            pendingTestResults.clear()
            groupDataCache[request.groupId]?.let { cached ->
                groupDataCache[request.groupId] = applyTestDelayResults(cached, drained)
            }
            drained
        }
        if (updates.isEmpty()) return
        if (testRequests.bulk?.id != request.id) return
        mutableServerGroupState(request.groupId).update { current ->
            current.copy(
                servers = applyTestDelayResults(current.servers, updates),
                rows = applyTestDelayResultsToRows(current.rows, updates),
            )
        }
    }

    internal fun formatStatus(status: MainStatus): String = when (status) {
        MainStatus.Disconnected -> dataSource.getString(R.string.connection_not_connected)
        MainStatus.Connected -> dataSource.getString(R.string.connection_connected)
        MainStatus.Testing -> dataSource.getString(R.string.connection_test_testing)
        is MainStatus.TestProgress -> dataSource.getString(
            R.string.connection_running_task_left,
            status.progress
        )

        is MainStatus.TestFinished -> dataSource.getString(R.string.compact_tests_finished, status.progress)
        is MainStatus.ConnectionTest -> formatConnectionTestResult(status.result)
    }

    private fun formatConnectionTestResult(result: ConnectionTestResult): String {
        val status = if (result.delayMillis >= 0) {
            val delay = dataSource.getString(R.string.server_test_delay_value, result.delayMillis)
            dataSource.getString(R.string.connection_test_available, delay)
        } else {
            val detail = result.errorMessage.ifBlank {
                dataSource.getString(R.string.connection_test_empty_message)
            }
            dataSource.getString(R.string.connection_test_error, detail)
        }

        if (result.delayMillis < 0 || (result.country == null && result.ipAddress == null)) {
            return status
        }

        val unknown = dataSource.getString(R.string.value_unknown)
        return "$status\n(${result.country ?: unknown}) ${result.ipAddress ?: unknown}"
    }

    // ---------- Public state accessors ----------
    fun serversForGroup(groupId: String): StateFlow<List<ServersCache>> =
        groupServerFlows.computeIfAbsent(groupId) {
            val groupState = mutableServerGroupState(groupId)
            groupState
                .map { it.servers }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000),
                    initialValue = groupState.value.servers,
                )
        }

    internal fun serverGroupState(groupId: String): StateFlow<ServerGroupUiState> =
        mutableServerGroupState(groupId).asStateFlow()

    private fun mutableServerGroupState(groupId: String): MutableStateFlow<ServerGroupUiState> =
        groupUiFlows.computeIfAbsent(groupId) { MutableStateFlow(ServerGroupUiState()) }

    private fun currentServers(): List<ServersCache> =
        mutableServerGroupState(uiState.value.selectedGroupId).value.servers

    // ---------- Action handler ----------
    private val _lockedIds = MutableStateFlow<Set<String>>(emptySet())
    val lockedIds = _lockedIds.asStateFlow()
    private val _pinBusy = MutableStateFlow(false)
    val pinBusy = _pinBusy.asStateFlow()
    private val _pinRevision = MutableStateFlow(0)
    val pinRevision = _pinRevision.asStateFlow()

    private fun setPin(action: MainAction.SetPin) {
        if (!_pinBusy.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val result = withContext(ioDispatcher) {
                    MmkvManager.updatePin(action.id, action.op, action.old, action.pin, action.repeat).also {
                        _lockedIds.value = MmkvManager.lockedGroups()
                    }
                }
                when (result) {
                    PinResult.OK -> {
                        _pinRevision.value++
                        setupGroupTab(forceRefresh = true)
                        toast(R.string.toast_success)
                    }
                    PinResult.INVALID -> toastError(R.string.pin_invalid)
                    PinResult.WRONG -> toastError(R.string.pin_wrong)
                    PinResult.WAIT -> toastError(R.string.pin_wait)
                    PinResult.FAILED -> toastError(R.string.toast_failure)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Group PIN operation failed", e)
                toastError(R.string.toast_failure)
            } finally {
                _pinBusy.value = false
            }
        }
    }

    fun onAction(action: MainAction) {
        when (action) {
            is MainAction.Panel -> panel.value = action.open
            is MainAction.SessionCommand -> sessionCommand(action.started, action.command)
            is MainAction.Display -> {
                display.value = action.options
                viewModelScope.launch(preloadDispatcher) {
                    MmkvManager.encodeSettings(SessionInfo.SAVER, action.options.saver)
                    MmkvManager.encodeSettings(SessionInfo.MOTION, action.options.motion)
                    MmkvManager.encodeSettings(SessionInfo.STYLE, action.options.style)
                }
            }
            MainAction.SmartConnect -> {
                if (uiState.value.isRunning || uiState.value.isTesting || uiState.value.selectedGroupId.isBlank()
                    || keywordFilter.isNotBlank() || currentServers().isEmpty()) {
                    toastError(R.string.sc_group)
                } else {
                    panel.value = false
                    testAllRealPing(smart = true)
                }
            }
            is MainAction.SetPin -> setPin(action)
            is MainAction.SetDensity -> updatePreferences { it.copy(density = action.value) }
            is MainAction.ToggleMark -> updatePreferences { it.toggle(action.guid, action.pin) }
            MainAction.Initialize -> initialize()
            MainAction.RefreshGroups -> setupGroupTab(forceRefresh = true)
            MainAction.TestAllServers -> testAllRealPing(true)
            MainAction.TestRealAllServers -> testAllRealPing()
            MainAction.CancelTesting -> cancelAllPing()
            MainAction.RemoveAllServers -> removeAllServerAsync()
            MainAction.RemoveDuplicateServers -> removeDuplicateServerAsync()
            MainAction.RemoveInvalidServers -> removeInvalidServerAsync()
            MainAction.SortByTestResults -> sortByTestResultsAsync()
            is MainAction.SortServers -> sortServersAsync(action.mode)
            MainAction.UpdateSubscriptions -> importConfigViaSub(uiState.value.selectedGroupId)
            is MainAction.UpdateGroupSubscription -> importConfigViaSub(action.groupId)
            MainAction.CheckFreeConfigs -> checkFreeConfigs()
            MainAction.ExportAll -> exportAllAsync()
            is MainAction.SelectGroup -> subscriptionIdChanged(action.groupId)
            is MainAction.SelectServer -> updateSelectedGuid(action.guid)
            is MainAction.RemoveServer -> removeServerAndRefresh(action.guid)
            is MainAction.RenameGroup -> renameGroup(action.groupId, action.name)
            is MainAction.TestServerRealPing -> testServerRealPing(action.guid)
            is MainAction.Search -> filterConfig(action.query)
            is MainAction.ImportBatchConfig -> importBatchConfig(action.configText)
            MainAction.LocateHandled -> consumeLocateTarget()
            MainAction.RefreshLine -> refreshEndpoint()
            is MainAction.ShareQRCode -> {
                if (isFreeServer(action.guid) || GroupLocks.protects(lockedIds.value, dataSource.decodeServerConfig(action.guid)?.subscriptionId)) return
                val bitmap = dataSource.share2QRCode(action.guid)
                _uiState.update { it.copy(shareQRCodeBitmap = bitmap) }
            }

            MainAction.DismissQRCodeDialog -> {
                _uiState.update { it.copy(shareQRCodeBitmap = null) }
            }

            MainAction.ToggleService,
            MainAction.TestCurrentServer,
            MainAction.ImportQRcode,
            MainAction.ImportClipboard,
            MainAction.AddSubscription,
            MainAction.ImportConfigLocal,
            is MainAction.ImportManually,
            MainAction.RestartService,
            MainAction.LocateSelectedServer,
            is MainAction.EditServer,
            is MainAction.ShareClipboard,
            is MainAction.ShareFullContent,
            is MainAction.OpenSubscriptionLink,
            is MainAction.OpenSite,
            is MainAction.EditSubscription -> {
                // Handled by Activity via its onAction lambda
            }
        }
    }

    // ---------- Initialization ----------
    fun initialize() {
        viewModelScope.launch(preloadDispatcher) {
            display.value = GraphOptions(MmkvManager.decodeSettingsBool(SessionInfo.SAVER),
                MmkvManager.decodeSettingsBool(SessionInfo.MOTION, true),
                MmkvManager.decodeSettingsInt(SessionInfo.STYLE, 0).coerceIn(0, 3))
        }
        refreshEndpoint()
        viewModelScope.launch(preloadDispatcher) {
            try {
                initialPageReady.await()
                delay(32)
                dataSource.initAssets()
                dataSource.syncSubscriptions()
                launch(ioDispatcher) { refreshBuiltinFreeGroup() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Main background initialization failed", error)
            }
        }
    }

    /** Reads the site feed into the built-in free group without a progress toast. */
    private suspend fun refreshBuiltinFreeGroup() {
        val item = dataSource.getSubscriptionItem(AppConfig.FREE_SUBSCRIPTION_ID) ?: return
        val result = dataSource.updateConfigViaSub(
            SubscriptionCache(AppConfig.FREE_SUBSCRIPTION_ID, item)
        )
        if (result.successCount > 0) {
            setupGroupTab(forceRefresh = true)
            refreshSelectedGuid()
        }
    }

    fun refreshUiSettings() {
        _uiState.update {
            it.copy(
                confirmRemove = dataSource.getConfirmRemove(),
                doubleColumnDisplay = dataSource.getDoubleColumnDisplay()
            )
        }
    }

    // ---------- Group & server loading ----------
    private suspend fun buildServersCache(guids: List<String>): List<ServersCache> =
        guids.mapNotNull { guid ->
            currentCoroutineContext().ensureActive()
            val profile = dataSource.decodeServerConfig(guid) ?: return@mapNotNull null
            val affiliation = dataSource.decodeAffiliationInfo(guid)
            ServersCache(
                guid = guid,
                profile = profile.copy(),
                testDelayMillis = affiliation?.testDelayMillis ?: 0L
            )
        }

    private suspend fun loadGroup(
        groupId: String,
        forceRefresh: Boolean = false
    ): List<ServersCache> {
        val loadMutex = groupLoadMutexes.computeIfAbsent(groupId) { Mutex() }
        return loadMutex.withLock {
            if (!forceRefresh) {
                cacheMutex.withLock { groupDataCache[groupId]?.let { return@withLock it } }
            }
            val servers = buildServersCache(dataSource.getServerGuidList(groupId))
            currentCoroutineContext().ensureActive()
            cacheMutex.withLock { groupDataCache[groupId] = servers }
            servers
        }
    }

    private fun applyKeywordFilter(servers: List<ServersCache>): List<ServersCache> {
        val keyword = keywordFilter.trim()
        if (keyword.isEmpty()) return servers
        val regex = try {
            Regex(keyword, RegexOption.IGNORE_CASE)
        } catch (_: PatternSyntaxException) {
            return servers
        }
        return servers.filter { cache ->
            val profile = cache.profile
            profile.remarks.matchesPattern(regex, keyword) ||
                    profile.description.orEmpty().matchesPattern(regex, keyword) ||
                    profile.server.orEmpty().matchesPattern(regex, keyword) ||
                    profile.configType.name.matchesPattern(regex, keyword)
        }
    }

    private fun updateGroupUi(groupId: String, servers: List<ServersCache>) {
        val filteredServers = applyKeywordFilter(servers)
        mutableServerGroupState(groupId).value = ServerGroupUiState(
            servers = filteredServers,
            rows = buildServerRows(groupId, filteredServers)
        )
    }

    private fun buildServerRows(groupId: String, servers: List<ServersCache>): List<ServerRowUiModel> {
        val subscriptionRemarks = if (groupId.isEmpty()) {
            servers.asSequence()
                .map { it.profile.subscriptionId }
                .filter { it.isNotEmpty() }
                .distinct()
                .associateWith { subscriptionId ->
                    dataSource.getSubscriptionItem(subscriptionId)?.remarks.orEmpty()
                }
        } else {
            emptyMap()
        }
        return servers.map { server ->
            buildServerRowUiModel(
                server = server,
                subscriptionRemarks = subscriptionRemarks[server.profile.subscriptionId].orEmpty()
            )
        }
    }

    fun getSubscriptions(): List<SubscriptionCache> = dataSource.getSubscriptions()

    private fun resolveSelectedGroup(groups: List<GroupMapItem>): String {
        val current = uiState.value.selectedGroupId
        val stored = dataSource.getSelectedSubscriptionId()
        val resolved = when {
            groups.isEmpty() -> ""
            groups.any { it.id == stored } -> stored
            groups.any { it.id == current } -> current
            else -> groups.first().id
        }
        if (resolved != stored) {
            dataSource.setSelectedSubscriptionId(resolved)
        }
        return resolved
    }

    private fun radialPreloadOrder(groups: List<GroupMapItem>, selectedIndex: Int): List<String> {
        if (groups.isEmpty()) return emptyList()
        val result = ArrayList<String>((groups.size - 1).coerceAtLeast(0))
        for (distance in 1 until groups.size) {
            val right = selectedIndex + distance
            val left = selectedIndex - distance
            if (right in groups.indices) result += groups[right].id
            if (left in groups.indices) result += groups[left].id
        }
        return result
    }

    fun setupGroupTab(forceRefresh: Boolean = false): Job {
        setupGroupJob?.cancel()
        preloadJob?.cancel()
        selectedGroupLoadJob?.cancel()

        return viewModelScope.launch(ioDispatcher) {
            try {
                if (forceRefresh) {
                    cacheMutex.withLock { groupDataCache.clear() }
                }
                _lockedIds.value = dataSource.lockedIds()
                val groups = dataSource.getSubscriptions().map {
                    GroupMapItem(
                        id = it.guid,
                        remarks = it.subscription.remarks,
                        usageInfo = it.subscription.usageInfo?.let { info ->
                            SubscriptionInfoParser.withWebPageFallback(info, it.subscription.url)
                        },
                    )
                }
                val selectedGroup = resolveSelectedGroup(groups)
                val validIds = groups.mapTo(HashSet()) { it.id }
                groupUiFlows.keys.removeAll { it !in validIds }
                groupServerFlows.keys.removeAll { it !in validIds }
                groupLoadMutexes.keys.removeAll { it !in validIds }

                _uiState.update {
                    it.copy(
                        groups = groups,
                        selectedGroupId = selectedGroup,
                        selectedGuid = dataSource.getSelectServer(),
                    )
                }
                groups.forEach { mutableServerGroupState(it.id) }

                if (groups.isEmpty()) {
                    cacheMutex.withLock { groupDataCache.clear() }
                    return@launch
                }

                val selectedServers = loadGroup(selectedGroup, forceRefresh)
                updateGroupUi(selectedGroup, selectedServers)

                if (!initialPageReady.isCompleted) {
                    initialPageReady.complete(Unit)
                }

                val selectedIndex =
                    groups.indexOfFirst { it.id == selectedGroup }.coerceAtLeast(0)
                val preloadOrder = radialPreloadOrder(groups, selectedIndex)
                preloadJob = viewModelScope.launch(preloadDispatcher) {
                    preloadOrder.forEach { groupId ->
                        ensureActive()
                        delay(32)
                        val servers = loadGroup(groupId, forceRefresh)
                        updateGroupUi(groupId, servers)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to set up group tabs", error)
            } finally {
                if (!initialPageReady.isCompleted) {
                    initialPageReady.complete(Unit)
                }
            }
        }.also { setupGroupJob = it }
    }

    // ---------- Business actions (coroutine-based) ----------
    private fun importBatchConfig(configText: String) {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val (count, countSub) = dataSource.importBatchConfig(
                        configText, uiState.value.selectedGroupId, true
                    )
                    when {
                        count > 0 -> {
                            toast(dataSource.getString(R.string.title_import_config_count, count))
                            setupGroupTab(forceRefresh = true)
                        }

                        countSub > 0 -> setupGroupTab(forceRefresh = true)
                        else -> toastError(R.string.toast_failure)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Failed to import batch config", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    fun importSavedSubscription(subId: String) {
        if (subId.isEmpty()) return
        viewModelScope.launch {
            val item = withContext(ioDispatcher) { dataSource.getSubscriptionItem(subId) } ?: return@launch
            if (!item.enabled || item.url.isBlank()) return@launch
            importConfigViaSub(subId)
        }
    }

    private fun checkFreeConfigs() {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val item = dataSource.getSubscriptionItem(AppConfig.FREE_SUBSCRIPTION_ID)
                    if (item == null) {
                        toast(R.string.title_update_subscription_no_subscription)
                        return@withContext
                    }
                    val result = dataSource.updateConfigViaSub(
                        SubscriptionCache(AppConfig.FREE_SUBSCRIPTION_ID, item)
                    )
                    when (FreeSubscription.interpretCheck(result)) {
                        FreeSubscription.ConfigCheck.Arrived -> {
                            setupGroupTab(forceRefresh = true)
                            refreshSelectedGuid()
                        }

                        FreeSubscription.ConfigCheck.NothingNew ->
                            toast(R.string.free_group_check_empty)

                        FreeSubscription.ConfigCheck.Failed ->
                            toastError(R.string.toast_failure)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Free config check failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun importConfigViaSub(subId: String) {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val result = if (subId.isEmpty()) {
                        dataSource.updateConfigViaSubAll()
                    } else {
                        val item = dataSource.getSubscriptionItem(subId) ?: return@withContext
                        dataSource.updateConfigViaSub(SubscriptionCache(subId, item))
                    }
                    when {
                        result.successCount + result.failureCount + result.skipCount == 0 ->
                            toast(R.string.title_update_subscription_no_subscription)

                        result.successCount > 0 && result.failureCount + result.skipCount == 0 ->
                            toast(
                                getQuantityString(
                                    R.plurals.title_update_config_count,
                                    result.configCount,
                                    result.configCount,
                                )
                            )

                        else ->
                            toast(dataSource.getString(R.string.title_update_subscription_result, result.configCount, result.successCount, result.failureCount, result.skipCount))
                    }
                    if (result.successCount > 0) {
                        setupGroupTab(forceRefresh = true)
                        refreshSelectedGuid()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Subscription update failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun isFreeServer(guid: String): Boolean {
        val listedInFreeGroup = guid in dataSource.getServerGuidList(AppConfig.FREE_SUBSCRIPTION_ID)
        return FreeSubscription.blocksExport(
            dataSource.decodeServerConfig(guid)?.subscriptionId,
            listedInFreeGroup,
        )
    }

    private fun exportAllAsync() {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val groupId = uiState.value.selectedGroupId
                    val source = if (groupId.isEmpty() && keywordFilter.isEmpty()) {
                        dataSource.getServerGuidList("")
                    } else {
                        currentServers().map { it.guid }
                    }
                    val freeGroupGuids = dataSource.getServerGuidList(AppConfig.FREE_SUBSCRIPTION_ID).toSet()
                    val list = FreeSubscription.exportableGuids(source.filterNot { GroupLocks.protects(lockedIds.value, dataSource.decodeServerConfig(it)?.subscriptionId) }, freeGroupGuids) { guid ->
                        dataSource.decodeServerConfig(guid)?.subscriptionId
                    }
                    val ret = dataSource.shareNonCustomConfigsToClipboard(list)
                    if (ret > 0) {
                        toast(dataSource.getString(R.string.title_export_config_count, ret))
                    } else {
                        toastError(R.string.toast_failure)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Export failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun removeAllServerAsync() {
        val group = uiState.value.selectedGroupId
        if (group in lockedIds.value || (group.isEmpty() && lockedIds.value.isNotEmpty())) {
            toastError(R.string.toast_action_not_allowed)
            return
        }
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val count =
                        if (uiState.value.selectedGroupId.isEmpty() && keywordFilter.isEmpty()) {
                            dataSource.removeAllServer()
                        } else {
                            val guids = currentServers().map { it.guid }
                            guids.forEach { dataSource.removeServer(it) }
                            guids.size
                        }
                    viewModelScope.launch(ioDispatcher) {
                        cacheMutex.withLock { groupDataCache.clear() }
                    }
                    setupGroupTab(forceRefresh = true)
                    toast(dataSource.getString(R.string.title_del_config_count, count))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Delete all failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun removeDuplicateServerAsync() {
        val group = uiState.value.selectedGroupId
        if (group in lockedIds.value || (group.isEmpty() && lockedIds.value.isNotEmpty())) {
            toastError(R.string.toast_action_not_allowed)
            return
        }
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val seen = HashSet<ProfileItem>()
                    val duplicates = ArrayList<String>()
                    currentServers().forEach { server ->
                        val profile = server.profile
                        if (!profile.configType.isComplexType()) {
                            val identity = profile.duplicateIdentity()
                            if (!seen.add(identity)) duplicates += server.guid
                        }
                    }
                    duplicates.forEach { dataSource.removeServer(it) }
                    setupGroupTab(forceRefresh = true)
                    toast(dataSource.getString(R.string.title_del_duplicate_config_count, duplicates.size))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Delete duplicate failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun removeInvalidServerAsync() {
        val group = uiState.value.selectedGroupId
        if (group in lockedIds.value || (group.isEmpty() && lockedIds.value.isNotEmpty())) {
            toastError(R.string.toast_action_not_allowed)
            return
        }
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val count = removeInvalidServerInternal()
                    viewModelScope.launch(ioDispatcher) {
                        cacheMutex.withLock { groupDataCache.clear() }
                        setupGroupTab(forceRefresh = true)
                    }
                    toast(dataSource.getString(R.string.title_del_config_count, count))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Delete invalid failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun removeInvalidServerInternal(): Int {
        val visibleServersOnly =
            uiState.value.selectedGroupId.isNotEmpty() || keywordFilter.isNotBlank()
        return if (visibleServersOnly) {
            currentServers().sumOf { server ->
                dataSource.removeInvalidServerByGuid(server.guid)
            }
        } else {
            dataSource.removeInvalidServersInGroup("")
        }
    }

    private fun sortByTestResultsAsync() {
        sortServersAsync(ServerSortMode.Ping)
    }

    private fun sortServersAsync(mode: ServerSortMode) {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    sortServersInternal(mode)
                    cacheMutex.withLock { groupDataCache.clear() }
                    setupGroupTab(forceRefresh = true)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Sort servers failed: $mode", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun sortServersInternal(mode: ServerSortMode) {
        val subs = if (uiState.value.selectedGroupId.isEmpty()) {
            dataSource.getSubsList()
        } else {
            listOf(uiState.value.selectedGroupId)
        }
        subs.forEach { dataSource.sortServersForSub(it, mode) }
    }

    fun focusSubscription(groupId: String) {
        if (groupId.isEmpty()) return
        dataSource.setSelectedSubscriptionId(groupId)
    }

    fun subscriptionIdChanged(id: String) {
        if (_uiState.value.groups.none { it.id == id }) return
        mutableServerGroupState(id)
        if (uiState.value.selectedGroupId != id) {
            cancelSmart()
            dataSource.setSelectedSubscriptionId(id)
            _uiState.update { it.copy(selectedGroupId = id) }
        }
        selectedGroupLoadJob?.cancel()
        selectedGroupLoadJob = viewModelScope.launch(ioDispatcher) {
            try {
                updateGroupUi(id, loadGroup(id))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to load selected group: $id", error)
            }
        }
    }

    fun reloadServerList() {
        val groupId = uiState.value.selectedGroupId
        selectedGroupLoadJob?.cancel()
        selectedGroupLoadJob = viewModelScope.launch(ioDispatcher) {
            updateGroupUi(groupId, loadGroup(groupId, forceRefresh = true))
        }
    }

    fun reloadAllGroups(groupIds: List<String>) {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch(preloadDispatcher) {
            val selected = uiState.value.selectedGroupId
            val order = buildList {
                if (selected in groupIds) add(selected)
                addAll(groupIds.filter { it != selected })
            }
            order.forEachIndexed { index, groupId ->
                ensureActive()
                if (index > 0) delay(32)
                updateGroupUi(groupId, loadGroup(groupId, forceRefresh = true))
            }
        }
    }

    fun filterConfig(keyword: String) {
        if (keyword == keywordFilter) return
        if (smartId != null) cancelSmart()
        keywordFilter = keyword
        filterJob?.cancel()
        filterJob = viewModelScope.launch(defaultDispatcher) {
            delay(300)
            val snapshot = cacheMutex.withLock { groupDataCache.toMap() }
            ensureActive()
            snapshot.forEach { (groupId, servers) ->
                ensureActive()
                updateGroupUi(groupId, servers)
            }
        }
    }

    fun updateSelectedGuid(guid: String) {
        cancelSmart()
        if (guid != uiState.value.selectedGuid && _homeLine.value.throughVpn) {
            lineLookupJob?.cancel()
            _homeLine.update { it.awaitingEndpoint() }
        }
        dataSource.setSelectServer(guid)
        _uiState.update { it.copy(selectedGuid = guid) }
    }

    fun refreshSelectedGuid() {
        _uiState.update { it.copy(selectedGuid = dataSource.getSelectServer()) }
    }

    fun moveSubscription(groupId: String, beforeGroupId: String?) {
        if (groupId.isEmpty()) return
        viewModelScope.launch(ioDispatcher) {
            if (!dataSource.moveSubscriptionBefore(groupId, beforeGroupId)) return@launch
            setupGroupTab(forceRefresh = true).join()
        }
    }

    fun deleteSubscription(groupId: String) {
        if (groupId.isEmpty() || FreeSubscription.isFree(groupId) || groupId in lockedIds.value) return
        viewModelScope.launch(ioDispatcher) {
            dataSource.removeSubscription(groupId)
            cacheMutex.withLock { groupDataCache.clear() }
            setupGroupTab(forceRefresh = true).join()
            refreshSelectedGuid()
        }
    }

    private fun renameGroup(groupId: String, name: String) {
        viewModelScope.launch(ioDispatcher) {
            val outcome = applyStoredRename(
                requestedName = name,
                allowed = groupId.isNotEmpty() && !FreeSubscription.isFree(groupId),
                currentName = { dataSource.getSubscriptionItem(groupId)?.remarks },
                save = { trimmed ->
                    val item = dataSource.getSubscriptionItem(groupId)
                        ?: error("Missing category $groupId")
                    item.remarks = trimmed
                    dataSource.encodeSubscription(groupId, item)
                },
            )
            when (outcome) {
                RenameOutcome.Updated -> setupGroupTab(forceRefresh = true).join()
                is RenameOutcome.Failed -> LogUtil.e(
                    AppConfig.TAG,
                    "Failed to rename category $groupId",
                    outcome.error,
                )
                RenameOutcome.Empty,
                RenameOutcome.NotAllowed,
                RenameOutcome.Missing,
                RenameOutcome.Unchanged -> Unit
            }
        }
    }

    fun removeServerAndRefresh(guid: String) {
        if (guid == uiState.value.selectedGuid || GroupLocks.protects(lockedIds.value, dataSource.decodeServerConfig(guid)?.subscriptionId)) {
            toast(R.string.toast_action_not_allowed)
            return
        }
        viewModelScope.launch(ioDispatcher) {
            dataSource.removeServer(guid)
            cacheMutex.withLock { groupDataCache.clear() }
            setupGroupTab(forceRefresh = true).join()
        }
    }

    fun moveServer(groupId: String, fromPosition: Int, toPosition: Int) {
        val groupState = mutableServerGroupState(groupId).value
        val servers = groupState.servers.toMutableList()
        if (!servers.moveItem(fromPosition, toPosition)) return
        val rows = groupState.rows.toMutableList()
        rows.moveItem(fromPosition, toPosition)
        val guids = servers.map { it.guid }
        mutableServerGroupState(groupId).value = ServerGroupUiState(servers, rows)
        // A drag emits several moves; serialize writes so an older order cannot overwrite a newer one.
        val previousPersistenceJob = serverOrderPersistenceJobs[groupId]
        serverOrderPersistenceJobs[groupId] = viewModelScope.launch(ioDispatcher) {
            previousPersistenceJob?.join()
            dataSource.encodeServerList(guids, groupId)
            cacheMutex.withLock { groupDataCache[groupId] = servers }
        }
    }

    // ---------- Testing ----------
    fun cancelAllPing() {
        smartId = null
        smartGroup = null
        ready.value = null
        measured.clear()
        bulkTestJob?.cancel()
        bulkTestJob = null
        testRequests.cancelBulk()
        testRequests.cancelSingles()
        testRequests.invalidateCurrent()
        cancelPendingTestResults()
        resetTestStatus()
        dataSource.cancelAllPing()
    }

    private fun resetTestStatus() {
        _uiState.update {
            it.copy(
                isTesting = testRequests.isTesting,
                status = if (testRequests.isTesting) MainStatus.Testing
                else if (it.isRunning) MainStatus.Connected else MainStatus.Disconnected
            )
        }
    }

    fun testAllRealPing(onlyTcp: Boolean = false, smart: Boolean = false) {
        cancelAllPing()
        val groupId = uiState.value.selectedGroupId
        val servers = currentServers()
        if (servers.isEmpty()) {
            return
        }
        val serverGuids = servers.map { it.guid }
        mutableServerGroupState(groupId).update { current ->
            current.copy(
                servers = current.servers.map { server ->
                    if (server.testDelayMillis == 0L) server
                    else server.copy(testDelayMillis = 0L)
                },
                rows = current.rows.map { row ->
                    if (row.testDelayMillis == 0L) row
                    else row.copy(testDelayMillis = 0L)
                }
            )
        }
        val request = testRequests.beginBulk(groupId, serverGuids.size)
        if (smart) {
            smartId = request.id
            smartGroup = groupId
            viewModelScope.launch {
                kotlinx.coroutines.delay(300_000)
                if (smartId == request.id) {
                    cancelSmart()
                    toastError(R.string.sc_none)
                }
            }
        }
        val message = TestServiceMessage(
            key = AppConfig.MSG_MEASURE_CONFIG_START,
            subscriptionId = if (smart) "" else groupId,
            serverGuids = serverGuids,
            onlyTcp = onlyTcp
        )
        _uiState.update {
            it.copy(
                isTesting = true,
                status = MainStatus.TestProgress(request.initialProgress)
            )
        }
        bulkTestJob = viewModelScope.launch {
            withContext(ioDispatcher) {
                dataSource.clearAllTestDelayResults(serverGuids)
                val resetGuids = serverGuids.toHashSet()
                cacheMutex.withLock {
                    groupDataCache[groupId]?.let { cached ->
                        groupDataCache[groupId] = cached.map { server ->
                            if (server.guid !in resetGuids || server.testDelayMillis == 0L) server
                            else server.copy(testDelayMillis = 0L)
                        }
                    }
                }
            }
            dataSource.sendMsg2TestService(message, request.id)
        }
    }

    private fun cancelPendingTestResults() {
        testResultFlushJob?.cancel()
        testResultFlushJob = null
        pendingTestResults.clear()
    }

    fun testServerRealPing(guid: String) {
        if (guid.isBlank() || testRequests.hasSingleGuid(guid)) return
        val requestId = testRequests.beginSingle(guid)
        applyDelayToOpenGroups(guid, 0L)
        if (testRequests.bulk == null) {
            _uiState.update { it.copy(isTesting = true, status = MainStatus.Testing) }
        }
        viewModelScope.launch(ioDispatcher) {
            dataSource.encodeServerTestDelayMillis(guid, 0L)
            applyDelayToCache(guid, 0L)
            dataSource.sendMsg2TestService(
                TestServiceMessage(
                    key = AppConfig.MSG_MEASURE_CONFIG_START,
                    serverGuids = listOf(guid),
                ),
                requestId,
            )
        }
    }

    private fun applyDelayToOpenGroups(guid: String, delayMillis: Long) {
        val updates = mapOf(guid to delayMillis)
        groupUiFlows.keys.forEach { id ->
            mutableServerGroupState(id).update { current ->
                if (current.servers.none { it.guid == guid } && current.rows.none { it.guid == guid }) {
                    current
                } else {
                    current.copy(
                        servers = applyTestDelayResults(current.servers, updates),
                        rows = applyTestDelayResultsToRows(current.rows, updates),
                    )
                }
            }
        }
    }

    private suspend fun applyDelayToCache(guid: String, delayMillis: Long) {
        val updates = mapOf(guid to delayMillis)
        cacheMutex.withLock {
            groupDataCache.keys.toList().forEach { id ->
                val cached = groupDataCache[id] ?: return@forEach
                if (cached.none { it.guid == guid }) return@forEach
                groupDataCache[id] = applyTestDelayResults(cached, updates)
            }
        }
    }

    fun testCurrentServerRealPing() {
        if (!uiState.value.isRunning) return
        val requestId = testRequests.beginCurrent()
        _uiState.update { it.copy(isTesting = true, status = MainStatus.Testing) }
        dataSource.testCurrentServerRealPing(requestId)
    }

    private fun onTestsFinished(requestId: String) {
        val request = testRequests.completeBulk(requestId) ?: return
        if (request.id == smartId) chooseSmart(request)
        _uiState.update {
            it.copy(
                isTesting = testRequests.isTesting,
                status = if (testRequests.isTesting) MainStatus.Testing else MainStatus.TestFinished(request.finalProgress)
            )
        }
        viewModelScope.launch(ioDispatcher) {
            cacheMutex.withLock { groupDataCache.clear() }
            reloadAllGroups(_uiState.value.groups.map { it.id })
        }
    }

    fun triggerLocateSelectedServer() {
        val selected = dataSource.getSelectServer() ?: return
        val profile = dataSource.decodeServerConfig(selected) ?: return
        val groupId = profile.subscriptionId
        if (_uiState.value.groups.none { it.id == groupId }) return
        viewModelScope.launch(ioDispatcher) {
            updateGroupUi(groupId, loadGroup(groupId))
            if (_uiState.value.selectedGroupId != groupId) {
                dataSource.setSelectedSubscriptionId(groupId)
            }
            val target = LocateTarget(groupId, selected)
            _uiState.update {
                it.copy(selectedGroupId = groupId, locateTarget = target)
            }
        }
    }

    private fun consumeLocateTarget() {
        _uiState.update { it.copy(locateTarget = null) }
    }

    // ---------- Running state ----------
    private fun updateRunningState(running: Boolean, clearTestingText: Boolean = true) {
        if (!running || clearTestingText) testRequests.invalidateCurrent()
        _uiState.update { state ->
            state.copy(
                isRunning = running,
                isTesting = testRequests.isTesting,
                status = if (!clearTestingText && state.isRunning == running) state.status
                else if (running) MainStatus.Connected else MainStatus.Disconnected
            )
        }
        syncHomeLine(running, restarted = running && clearTestingText)
    }

    private fun syncHomeLine(running: Boolean, restarted: Boolean) {
        val current = _homeLine.value
        if (!restarted && current.throughVpn == running && (current.ipAddress != null || current.checking)) return
        val switched = restarted || current.throughVpn != running
        _homeLine.update { state ->
            val reset = if (switched) state.clearedTraffic() else state
            reset.copy(
                throughVpn = running,
                checking = true,
                ipAddress = if (switched) null else state.ipAddress,
                countryCode = if (switched) null else state.countryCode,
            )
        }
        refreshEndpoint(settle = running)
    }

    private fun refreshEndpoint(settle: Boolean = false) {
        val throughVpn = _homeLine.value.throughVpn
        lineLookupJob?.cancel()
        _homeLine.update { it.copy(checking = true) }
        lineLookupJob = viewModelScope.launch {
            if (settle && throughVpn) delay(700)
            val endpoint = runCatching {
                withContext(ioDispatcher) { dataSource.lookupPublicEndpoint(throughVpn) }
            }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    LogUtil.e(AppConfig.TAG, "Home line lookup failed, throughVpn=$throughVpn", error)
                }
                .getOrNull()
            if (!isActive || _homeLine.value.throughVpn != throughVpn) return@launch
            _homeLine.update { state ->
                state.copy(
                    checking = false,
                    ipAddress = endpoint?.ipAddress,
                    countryCode = endpoint?.country,
                )
            }
        }
    }

    override fun onCleared() {
        setupGroupJob?.cancel()
        preloadJob?.cancel()
        selectedGroupLoadJob?.cancel()
        reloadJob?.cancel()
        filterJob?.cancel()
        cancelAllPing()
        lineLookupJob?.cancel()
        dataSource.close()
        super.onCleared()
    }

    // ---------- Factory ----------
    class Factory(private val application: Application, private val dataSource: MainDataSource) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(MainViewModel::class.java)) {
                return MainViewModel(application, dataSource) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }

    private companion object {
        const val TEST_RESULT_FLUSH_INTERVAL_MS = 500L
    }
}
