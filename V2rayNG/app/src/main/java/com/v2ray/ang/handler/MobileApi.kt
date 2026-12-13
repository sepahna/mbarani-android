package com.v2ray.ang.handler

internal enum class MockPlanCategory { EVERYDAY, EXTENDED }

internal data class MockPlan(val category: MockPlanCategory, val gigabytes: Int, val priceToman: Int)
internal data class MockAccount(val id: String, val remainingGb: Int, val expiresAt: String? = null)
internal data class MockServer(val id: String, val operational: Boolean)
internal data class MockRemoteConfig(val plansEnabled: Boolean, val supportEnabled: Boolean)

internal enum class MockIdentity { FIRST, SECOND }
internal enum class MockTicketTopic { CONNECTION, APP_SETTINGS, PLAN_DETAILS }
internal enum class MockTicketStatus { OPEN, CLOSED }

internal data class MockTicket(val id: String, val topic: MockTicketTopic, val status: MockTicketStatus)

internal data class MockProfile(val account: MockAccount, val tickets: List<MockTicket>)

internal data class MobileSnapshot(
    val revision: Int,
    val config: MockRemoteConfig,
    val plans: List<MockPlan>,
    val servers: List<MockServer>,
    val announcementVisible: Boolean,
    val bannerVisible: Boolean,
    val updateAvailable: Boolean,
    val banners: List<String> = emptyList(),
    val announcements: List<String> = emptyList(),
    val categories: List<MockPlanCategory> = plans.map { it.category }.distinct(),
)

internal interface MobileApi {
    fun bootstrap(): MobileSnapshot
    fun profile(identity: MockIdentity): MockProfile
}

/** Local fixtures only. Public data never contains a sample profile. */
internal object MockMobileApi : MobileApi {
    override fun bootstrap() = MobileSnapshot(
        revision = 2,
        config = MockRemoteConfig(plansEnabled = true, supportEnabled = true),
        plans = listOf(
            MockPlan(MockPlanCategory.EVERYDAY, 5, 55000),
            MockPlan(MockPlanCategory.EVERYDAY, 20, 125000),
            MockPlan(MockPlanCategory.EXTENDED, 50, 250000),
        ),
        servers = listOf(MockServer("DEMO-A", true), MockServer("DEMO-B", false)),
        announcementVisible = true,
        bannerVisible = true,
        updateAvailable = false,
    )

    override fun profile(identity: MockIdentity) = when (identity) {
        MockIdentity.FIRST -> MockProfile(
            MockAccount("DEMO-001", 12),
            listOf(
                MockTicket("T-DEMO-01", MockTicketTopic.CONNECTION, MockTicketStatus.OPEN),
                MockTicket("T-DEMO-02", MockTicketTopic.APP_SETTINGS, MockTicketStatus.CLOSED),
            ),
        )
        MockIdentity.SECOND -> MockProfile(
            MockAccount("DEMO-002", 31),
            listOf(MockTicket("T-DEMO-03", MockTicketTopic.PLAN_DETAILS, MockTicketStatus.OPEN)),
        )
    }
}
