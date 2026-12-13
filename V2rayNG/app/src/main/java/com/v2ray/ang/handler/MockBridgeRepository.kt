package com.v2ray.ang.handler

internal enum class MockScenario { POPULATED, EMPTY, ERROR, OFFLINE }

internal data class CachedMobileSnapshot(val snapshot: MobileSnapshot, val loadedAtMillis: Long)

internal sealed interface BridgeResult {
    data object Loading : BridgeResult
    data class Ready(val cache: CachedMobileSnapshot) : BridgeResult
    data object Empty : BridgeResult
    data object Error : BridgeResult
    data class Offline(val cache: CachedMobileSnapshot?) : BridgeResult
}

internal enum class MockSessionStatus { SIGNED_OUT, ACTIVE, EXPIRED, SIGN_IN_REQUIRED }
internal enum class MockSessionFeedback { UNAVAILABLE, REFRESH_REJECTED }

internal data class MockBridgeState(
    val scenario: MockScenario = MockScenario.POPULATED,
    val result: BridgeResult = BridgeResult.Loading,
    val category: MockPlanCategory? = null,
    val sessionStatus: MockSessionStatus = MockSessionStatus.SIGNED_OUT,
    val feedback: MockSessionFeedback? = null,
    val profile: MockProfile? = null,
    val staging: Boolean = false,
    val busy: Boolean = false,
)

/** Owns only the process-local Bridge lifetime. No VPN, I/O, or persistent credentials. */
internal class MockBridgeRepository(
    private val elapsedMillis: () -> Long,
    private val wallMillis: () -> Long,
    private val api: MobileApi = MockMobileApi,
    private val accessLifetime: Long = 90_000,
    private val refreshLifetime: Long = 600_000,
) {
    private data class Session(
        val identity: MockIdentity,
        val accessUntil: Long,
        val refreshUntil: Long,
    )

    private var scenario = MockScenario.POPULATED
    private var result: BridgeResult = BridgeResult.Loading
    private var category: MockPlanCategory? = null
    private var cache: CachedMobileSnapshot? = null
    private var session: Session? = null
    private var feedback: MockSessionFeedback? = null

    fun startLoad(mode: MockScenario): MockBridgeState {
        scenario = mode
        result = BridgeResult.Loading
        feedback = null
        return state()
    }

    fun finishLoad(): MockBridgeState {
        result = when (scenario) {
            MockScenario.POPULATED -> {
                val snapshot = CachedMobileSnapshot(api.bootstrap(), wallMillis())
                cache = snapshot
                category = category?.takeIf { id -> snapshot.snapshot.plans.any { it.category == id } }
                BridgeResult.Ready(snapshot)
            }
            MockScenario.EMPTY -> {
                cache = null
                category = null
                BridgeResult.Empty
            }
            MockScenario.ERROR -> BridgeResult.Error
            MockScenario.OFFLINE -> BridgeResult.Offline(cache)
        }
        return state()
    }

    fun selectCategory(value: MockPlanCategory?): MockBridgeState {
        category = value
        return state()
    }

    fun signIn(identity: MockIdentity): MockBridgeState {
        if (result !is BridgeResult.Ready) {
            feedback = MockSessionFeedback.UNAVAILABLE
            return state()
        }
        val now = elapsedMillis()
        session = Session(identity, now + accessLifetime, now + refreshLifetime)
        feedback = null
        return state(now)
    }

    fun refresh(): MockBridgeState {
        val now = elapsedMillis()
        val current = session
        feedback = when {
            result !is BridgeResult.Ready -> MockSessionFeedback.UNAVAILABLE
            current == null || now >= current.refreshUntil -> MockSessionFeedback.REFRESH_REJECTED
            else -> {
                session = current.copy(accessUntil = minOf(now + accessLifetime, current.refreshUntil))
                null
            }
        }
        return state(now)
    }

    fun logout(): MockBridgeState {
        session = null
        feedback = null
        return state()
    }

    fun state(now: Long = elapsedMillis()): MockBridgeState {
        val current = session
        val status = when {
            current == null -> MockSessionStatus.SIGNED_OUT
            now >= current.refreshUntil -> MockSessionStatus.SIGN_IN_REQUIRED
            now >= current.accessUntil -> MockSessionStatus.EXPIRED
            else -> MockSessionStatus.ACTIVE
        }
        val profile = current
            ?.takeIf { status == MockSessionStatus.ACTIVE && result is BridgeResult.Ready }
            ?.let { api.profile(it.identity) }
        return MockBridgeState(scenario, result, category, status, feedback, profile)
    }

    fun millisUntilTransition(): Long? {
        val current = session ?: return null
        val now = elapsedMillis()
        return when {
            now < current.accessUntil -> current.accessUntil - now
            now < current.refreshUntil -> current.refreshUntil - now
            else -> null
        }
    }
}
