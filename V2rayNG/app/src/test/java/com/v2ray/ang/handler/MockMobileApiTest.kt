package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class MockMobileApiTest {
    private var elapsed = 0L
    private var wall = 1_000L

    private fun repository(api: MobileApi = MockMobileApi) = MockBridgeRepository(
        elapsedMillis = { elapsed },
        wallMillis = { wall },
        api = api,
        accessLifetime = 100L,
        refreshLifetime = 500L,
    )

    @Test
    fun catalogIsDeterministicAndSynthetic() {
        val snapshot = MockMobileApi.bootstrap()
        assertEquals(snapshot, MockMobileApi.bootstrap())
        assertTrue(snapshot.servers.all { it.id.startsWith("DEMO-") })
        assertTrue(snapshot.plans.all { it.gigabytes > 0 && it.priceToman > 0 })
        assertEquals(MockPlanCategory.entries.toSet(), snapshot.plans.map { it.category }.toSet())
        assertFalse(snapshot.updateAvailable)
        assertTrue(snapshot.bannerVisible)
        assertTrue(snapshot.announcementVisible)
    }

    @Test
    fun stateStartsLoadingAndRetryPreservesTheCurrentScenario() {
        val repo = repository()
        assertEquals(BridgeResult.Loading, repo.state().result)
        assertInstanceOf(BridgeResult.Ready::class.java, repo.finishLoad().result)
        assertEquals(MockPlanCategory.EXTENDED, repo.selectCategory(MockPlanCategory.EXTENDED).category)
        assertEquals(BridgeResult.Loading, repo.startLoad(MockScenario.ERROR).result)
        assertEquals(BridgeResult.Error, repo.finishLoad().result)
        assertEquals(BridgeResult.Loading, repo.startLoad(repo.state().scenario).result)
        assertEquals(BridgeResult.Error, repo.finishLoad().result)
        repo.startLoad(MockScenario.EMPTY)
        val empty = repo.finishLoad()
        assertEquals(BridgeResult.Empty, empty.result)
        assertNull(empty.category)
    }

    @Test
    fun accountsNeverSharePrivateDataAndLogoutClearsTheProfile() {
        val repo = repository()
        repo.finishLoad()
        assertNull(repo.state().profile)
        val first = requireNotNull(repo.signIn(MockIdentity.FIRST).profile)
        val second = requireNotNull(repo.signIn(MockIdentity.SECOND).profile)
        assertEquals("DEMO-001", first.account.id)
        assertEquals("DEMO-002", second.account.id)
        assertTrue(first.tickets.map { it.id }.intersect(second.tickets.map { it.id }.toSet()).isEmpty())
        val loggedOut = repo.logout()
        assertNull(loggedOut.profile)
        assertEquals(MockSessionStatus.SIGNED_OUT, loggedOut.sessionStatus)
        assertEquals(MockSessionFeedback.REFRESH_REJECTED, repo.refresh().feedback)
    }

    @Test
    fun accessExpiresAndRefreshRestoresOnlyTheCurrentAccount() {
        val repo = repository()
        repo.finishLoad()
        repo.signIn(MockIdentity.SECOND)
        assertEquals(100L, repo.millisUntilTransition())
        elapsed = 100L
        assertEquals(MockSessionStatus.EXPIRED, repo.state().sessionStatus)
        assertNull(repo.state().profile)
        assertEquals("DEMO-002", repo.refresh().profile?.account?.id)
        elapsed = 500L
        assertEquals(MockSessionStatus.SIGN_IN_REQUIRED, repo.state().sessionStatus)
        assertNull(repo.refresh().profile)
        assertEquals(MockSessionFeedback.REFRESH_REJECTED, repo.state().feedback)
        assertNull(repo.millisUntilTransition())
    }

    @Test
    fun offlineUsesOnlyPreviouslyLoadedPublicData() {
        val repo = repository()
        repo.startLoad(MockScenario.OFFLINE)
        assertEquals(BridgeResult.Offline(null), repo.finishLoad().result)
        assertEquals(MockSessionFeedback.UNAVAILABLE, repo.signIn(MockIdentity.FIRST).feedback)

        repo.startLoad(MockScenario.POPULATED)
        val cache = (repo.finishLoad().result as BridgeResult.Ready).cache
        repo.signIn(MockIdentity.FIRST)
        wall = 9_000L
        repo.startLoad(MockScenario.OFFLINE)
        val offline = repo.finishLoad()
        assertEquals(BridgeResult.Offline(cache), offline.result)
        assertEquals(1_000L, cache.loadedAtMillis)
        assertNull(offline.profile)
        assertNull(repo.signIn(MockIdentity.SECOND).profile)
        assertEquals(MockSessionFeedback.UNAVAILABLE, repo.refresh().feedback)
        repo.logout()
        repo.startLoad(MockScenario.POPULATED)
        assertNull(repo.finishLoad().profile)
    }

    @Test
    fun emptyErrorAndOfflineDoNotCallTheDataSource() {
        val neverCalled = object : MobileApi {
            override fun bootstrap(): MobileSnapshot = error("Unexpected catalog read")
            override fun profile(identity: MockIdentity): MockProfile = error("Unexpected private read")
        }
        val repo = repository(neverCalled)
        for (scenario in listOf(MockScenario.EMPTY, MockScenario.ERROR, MockScenario.OFFLINE)) {
            repo.startLoad(scenario)
            assertNull(repo.finishLoad().profile)
            assertNull(repo.signIn(MockIdentity.FIRST).profile)
        }
    }
}
