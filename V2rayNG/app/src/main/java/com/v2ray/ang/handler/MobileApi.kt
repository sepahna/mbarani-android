package com.v2ray.ang.handler

internal data class MockPlan(val gigabytes: Int, val priceToman: Int)
internal data class MockAccount(val id: String, val remainingGb: Int)
internal data class MockServer(val id: String, val operational: Boolean)
internal data class MockRemoteConfig(val plansEnabled: Boolean, val supportEnabled: Boolean)
internal data class MobileSnapshot(
    val revision: Int,
    val config: MockRemoteConfig,
    val plans: List<MockPlan>,
    val account: MockAccount,
    val servers: List<MockServer>,
    val announcementVisible: Boolean,
    val bannerVisible: Boolean,
    val updateAvailable: Boolean,
)

internal interface MobileApi {
    fun bootstrap(): MobileSnapshot
}

/** Pure local fixtures. No network, credentials, or production side effects. */
internal object MockMobileApi : MobileApi {
    override fun bootstrap() = MobileSnapshot(
        revision = 1,
        config = MockRemoteConfig(plansEnabled = true, supportEnabled = true),
        plans = listOf(MockPlan(5, 55000), MockPlan(20, 125000), MockPlan(50, 250000)),
        account = MockAccount("DEMO-001", 12),
        servers = listOf(MockServer("DEMO-A", true), MockServer("DEMO-B", false)),
        announcementVisible = true,
        bannerVisible = true,
        updateAvailable = false,
    )
}

internal enum class MockScenario { POPULATED, EMPTY, ERROR, OFFLINE }

internal sealed interface BridgeResult {
    data class Ready(val snapshot: MobileSnapshot) : BridgeResult
    data object Empty : BridgeResult
    data object Error : BridgeResult
    data class Offline(val snapshot: MobileSnapshot) : BridgeResult
}

/** Deterministic scenarios for testing the bridge without any network or storage. */
internal fun mockBridgeResult(scenario: MockScenario, api: MobileApi = MockMobileApi): BridgeResult =
    when (scenario) {
        MockScenario.POPULATED -> BridgeResult.Ready(api.bootstrap())
        MockScenario.EMPTY -> BridgeResult.Empty
        MockScenario.ERROR -> BridgeResult.Error
        MockScenario.OFFLINE -> BridgeResult.Offline(api.bootstrap())
    }
