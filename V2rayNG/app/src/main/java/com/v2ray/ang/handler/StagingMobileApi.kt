package com.v2ray.ang.handler

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType

/** Separate staging lifetime. Never persists credentials or participates in tunnel startup. */
internal class StagingMobileApi(private val origin: HttpUrl, private val vault: RefreshVault? = null) {
    init {
        require(origin.isHttps || origin.host == "127.0.0.1")
        require(origin.username.isEmpty() && origin.password.isEmpty() && origin.encodedPath == "/")
        require(origin.query == null && origin.fragment == null)
    }

    private val http = OkHttpClient.Builder().followRedirects(false).proxy(java.net.Proxy.NO_PROXY)
        .callTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
        .followSslRedirects(false).retryOnConnectionFailure(false).build()
    private class Tokens(val access: String, val refresh: String)
    private var tokens: Tokens? = null
    private var deadline = 0L
    fun refreshDelay() = (deadline - System.nanoTime() / 1_000_000 - 5_000).coerceAtLeast(1_000)
    fun active() = tokens != null
    private var cache: CachedMobileSnapshot? = null
    private class Rejected(val status: Int) : Exception()

    private fun call(path: String, body: JsonObject? = null, access: String? = null): JsonObject {
        val request = Request.Builder().url(origin.resolve("/api/mobile/v1/$path")!!)
        if (body != null) request.post(body.toString().toRequestBody("application/json".toMediaType()))
        if (access != null) request.header("Authorization", "Bearer $access")
        return http.newCall(request.build()).execute().use {
            if (!it.isSuccessful) throw Rejected(it.code)
            if (it.code == 204) JsonObject() else JsonParser.parseString(it.body.string()).asJsonObject
        }
    }

    suspend fun load(): BridgeResult = withContext(Dispatchers.IO) {
        synchronized(this@StagingMobileApi) {
            try {
                val data = call("bootstrap")
                val plans = data.getAsJsonArray("plans").map {
                    val plan = it.asJsonObject
                    require(plan["currency"].asString == "IRR")
                    MockPlan(MockPlanCategory.valueOf(plan["category"].asString),
                        units(plan["bytes"].asLong, 1_000_000_000), units(plan["amount"].asLong, 10))
                }
                val categories = call("plan-categories").getAsJsonArray("items").map {
                    MockPlanCategory.valueOf(it.asString)
                }
                require(categories.containsAll(plans.map { it.category }))
                fun notices(name: String) = data.getAsJsonArray(name).map { it.asJsonObject["text"].asString }
                val snapshot = MobileSnapshot(1, MockRemoteConfig(true, true), plans, emptyList(),
                    data.getAsJsonArray("announcements").size() > 0,
                    data.getAsJsonArray("banners").size() > 0, false,
                    notices("banners"), notices("announcements"), categories)
                if (plans.isEmpty() && !snapshot.announcementVisible && !snapshot.bannerVisible) {
                    cache = null
                    BridgeResult.Empty
                } else {
                    val loaded = CachedMobileSnapshot(snapshot, System.currentTimeMillis())
                    cache = loaded
                    BridgeResult.Ready(loaded)
                }
            } catch (_: IOException) {
                BridgeResult.Offline(cache)
            } catch (_: Exception) {
                BridgeResult.Error
            }
        }
    }

    private fun units(value: Long, divisor: Long): Int {
        require(value >= 0 && value % divisor == 0L && value / divisor <= Int.MAX_VALUE)
        return (value / divisor).toInt()
    }

    private fun exchange(path: String, body: JsonObject) {
        tokens = null
        vault?.write(null)
        val start = System.nanoTime() / 1_000_000
        val data = call("auth/$path", body)
        val remaining = data["expires_in"].asLong
        require(remaining in 1..600)
        deadline = start + remaining * 1000
        vault?.write(data["refresh_token"].asString)
        tokens = Tokens(data["access_token"].asString, data["refresh_token"].asString)
    }

    private fun refreshBody() = JsonObject().apply {
        addProperty("refresh_token", checkNotNull(tokens).refresh)
    }

    private suspend fun <T> session(block: () -> T): Result<T> = withContext(Dispatchers.IO) {
        synchronized(this@StagingMobileApi) {
            try {
                Result.success(block())
            } catch (error: Exception) {
                Result.failure(IllegalStateException(if (error is IOException) "offline" else "unavailable"))
            }
        }
    }

    suspend fun login(identity: MockIdentity, password: String) = session {
        check(tokens == null)
        exchange("login", JsonObject().apply {
            addProperty("identity", identity.name)
            addProperty("password", password)
        })
    }

    suspend fun restore() = session {
        if (tokens == null) vault?.read()?.let { saved ->
            exchange("refresh", JsonObject().apply { addProperty("refresh_token", saved) })
        }
        active()
    }

    suspend fun refresh() = session { exchange("refresh", refreshBody()) }

    private fun authenticated(path: String): JsonObject {
        try {
            return call(path, access = checkNotNull(tokens).access)
        } catch (error: Rejected) {
            if (error.status != 401) throw error
            exchange("refresh", refreshBody())
            try {
                return call(path, access = checkNotNull(tokens).access)
            } catch (retry: Rejected) {
                if (retry.status == 401) {
                    tokens = null
                    vault?.write(null)
                }
                throw retry
            }
        }
    }

    suspend fun profile() = session {
        val id = authenticated("me")["id"].asString
        val subscription = authenticated("subscription")
        val remaining = subscription["remaining_bytes"].asLong
        val tickets = mutableListOf<MockTicket>()
        var cursor = 0
        do {
            val page = authenticated("tickets?cursor=$cursor")
            page.getAsJsonArray("items").forEach {
                val row = it.asJsonObject
                tickets.add(MockTicket(row["id"].asString, MockTicketTopic.valueOf(row["topic"].asString),
                    MockTicketStatus.valueOf(row["status"].asString)))
            }
            if (page["next_cursor"].isJsonNull) break
            cursor = page["next_cursor"].asInt.also { require(it > cursor && it <= 10000) }
        } while (true)
        MockProfile(MockAccount(id, units(remaining, 1_000_000_000), subscription["expires_at"].asString), tickets)
    }

    suspend fun logout() = session {
        val saved = tokens?.refresh ?: vault?.read()
        tokens = null
        vault?.write(null)
        if (saved != null) call("auth/logout", JsonObject().apply { addProperty("refresh_token", saved) })
        Unit
    }
}
