package com.v2ray.ang.handler

import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString.Companion.decodeBase64
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

internal data class PurchaseRow(
    val id: Long, val title: String, val date: String, val amount: Long, val status: String,
    val provision: String, val disabled: Boolean, val issued: Boolean,
)
internal data class Meter(
    val used: Long?, val remaining: Long?, val expires: String, val enabled: Boolean?, val live: Boolean,
)
internal class TicketPreview(val count: Int, val latest: String)
internal class PersonalPage(val name: String, val orders: List<PurchaseRow>, val preview: TicketPreview?)
internal class AccountDenied : Exception()
internal class SessionEnded : Exception()
internal class LoginLimited : Exception()

internal object AccountMapping {
    fun unread(row: JsonObject): TicketPreview {
        val count = row.get("count").asInt
        require(count >= 0)
        val latest = if (count > 0) row.get("peek")?.takeIf { it.isJsonObject }
            ?.asJsonObject?.text("body")?.take(320).orEmpty() else ""
        return TicketPreview(count, latest)
    }
    private fun JsonObject.text(name: String) = get(name)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
    fun orders(rows: JsonElement, owner: Long): List<PurchaseRow> {
        val orders = rows.asJsonArray.map { element ->
            val row = element.asJsonObject
            if (row.text("user_id").toLongOrNull() != owner) throw AccountDenied()
            val id = row.text("id").toLong()
            require(id > 0)
            PurchaseRow(id, row.text("plan_name").take(150), row.text("created_at").take(10),
                row.text("amount").toLong(), row.text("status"), row.text("provision_status"),
                row.text("config_disabled") != "0", row.text("provision_client").isNotBlank())
        }
        require(orders.distinctBy { it.id }.size == orders.size)
        return orders
    }
    fun usage(row: JsonObject, orderId: Long): Meter {
        if (row.text("order_id").toLongOrNull() != orderId) throw AccountDenied()
        val live = row.text("live") == "true"
        fun count(field: String) = row.text(field).toLongOrNull()?.takeIf { live && it >= 0 }
        return Meter(count("used_bytes"), count("remaining_bytes")?.takeIf { (count("limit_bytes") ?: 0) > 0 },
            row.text("expires_at").take(10), row.text("enable").toBooleanStrictOrNull()?.takeIf { live }, live)
    }
    fun tickets(rows: JsonElement, owner: Long) = rows.asJsonArray.map {
        val row = it.asJsonObject
        if (row.text("user_id").toLongOrNull() != owner) throw AccountDenied()
        OwnedTicket(row.text("id").toLong(), row.text("subject").take(180))
    }
    fun claims(token: String, permit: OwnerPermit, now: Long): Pair<Long, Long> {
        // Restrict the issued token before /me. The backend verifies its signature and ownership.
        val parts = token.split('.')
        require(parts.size == 3 && token.length <= 2048)
        val claims = JsonParser.parseString(requireNotNull(parts[1].decodeBase64()).utf8()).asJsonObject
        val id = claims.text("sub").toLong()
        if (!permit.subject(id) || claims.text("role") != "user") throw AccountDenied()
        val end = minOf(claims.text("exp").toLong(), permit.expires, now + 600)
        if (end <= now) throw SessionEnded()
        return id to end
    }
}

/** Encrypted RAM only. One instance per login. No cookie store, disk cache, refresh or redirects. */
internal class SiteLogin {
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(15, TimeUnit.SECONDS).build()
    private var closed = false
    private var active: Call? = null
    private var sealed: ByteArray? = null
    private var cipher: TokenCipher? = null
    private var subject = 0L
    private var until = 0L
    private var deadline = 0L
    private var eligible = emptySet<Long>()
    private fun now() = System.currentTimeMillis() / 1000
    @Synchronized fun remainingMs() = minOf(until * 1000 - System.currentTimeMillis(),
        deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)

    @Synchronized fun close() {
        closed = true
        active?.cancel()
        sealed?.fill(0)
        sealed = null
        cipher = null
        eligible = emptySet()
        subject = 0L
    }

    private fun encryption(): TokenCipher {
        val alias = "barani.owner5.ram.v1"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"
        ).apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setKeySize(256)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
        return TokenCipher(key)
    }

    private fun request(path: String, login: JsonObject? = null): JsonElement {
        val builder = Request.Builder().url("https://mbarani.ir/api/$path").header("Cache-Control", "no-store")
        if (login != null) {
            require(path == "auth/login")
            builder.post(login.toString().toRequestBody("application/json".toMediaType()))
        } else {
            val token = synchronized(this) {
                if (closed || remainingMs() <= 0) throw SessionEnded()
                checkNotNull(cipher).open(checkNotNull(sealed))
            }
            builder.header("Authorization", "Bearer $token")
        }
        val call = http.newCall(builder.build())
        synchronized(this) {
            if (closed) throw SessionEnded()
            active = call
        }
        return try {
            call.execute().use { r ->
                if (r.code == 429) throw LoginLimited()
                if (r.code in listOf(401, 403)) throw SessionEnded()
                require(r.code == 200 && r.body.contentType()?.subtype == "json")
                val source = r.body.source()
                require(!source.request(2_000_001L))
                val result = JsonParser.parseString(source.readUtf8())
                synchronized(this) {
                    if (closed || (login == null && remainingMs() <= 0)) throw SessionEnded()
                }
                result
            }
        } finally {
            synchronized(this) { active = null }
        }
    }

    fun open(mobile: String, password: CharArray, permit: OwnerPermit): PersonalPage {
        val phone = OwnerPermit.normalize(mobile)
        if (!permit.phone(phone) || permit.expires <= now()) throw AccountDenied()
        val protection = encryption()
        val login = JsonObject().apply {
            addProperty("mobile", phone)
            addProperty("password", String(password))
            addProperty("remember", false)
        }
        password.fill('\u0000')
        val result = try { request("auth/login", login).asJsonObject } finally { login.remove("password") }
        val token = result.get("access_token").asString
        val (id, end) = AccountMapping.claims(token, permit, now())
        synchronized(this) {
            if (closed) throw SessionEnded()
            cipher = protection
            sealed = protection.seal(token)
            until = end
            deadline = SystemClock.elapsedRealtime() + (end - now()) * 1000
            subject = id
        }
        return read()
    }

    fun read(): PersonalPage {
        val me = request("auth/me").asJsonObject
        val id = synchronized(this) { subject }
        if (id <= 0 || me.get("id").asLong != id || me.get("role").asString != "user") throw AccountDenied()
        val rows = AccountMapping.orders(request("orders"), id)
        synchronized(this) {
            if (closed) throw SessionEnded()
            eligible = rows.filter { it.status == "approved" && it.issued && !it.disabled }.map { it.id }.toSet()
        }
        // The list route runs global retention. Only the owner-filtered badge is read-only.
        val preview = try {
            AccountMapping.unread(request("tickets/badge").asJsonObject)
        } catch (_: java.io.IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
        return PersonalPage(me.get("name").asString.take(100), rows, preview)
    }

    fun usage(id: Long): Meter {
        synchronized(this) { require(id in eligible) }
        return AccountMapping.usage(request("orders/$id/usage").asJsonObject, id)
    }
}
