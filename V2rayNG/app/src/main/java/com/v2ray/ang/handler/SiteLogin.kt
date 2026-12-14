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
internal class PersonalPage(val name: String, val orders: List<PurchaseRow>, val tickets: List<OwnedTicket>, val role: String, val mobile: String)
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
                row.text("config_disabled") != "0", row.text("issued") == "true" || row.text("provision_client").isNotBlank())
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
        OwnedTicket(row.text("id").toLong(), row.text("subject").take(180), row.text("status"))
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


internal class Features(val register: Boolean = false, val reset: Boolean = false)
internal class ThreadEntry(val staff: Boolean, val body: String, val day: String)
internal class InvalidForm : Exception()
internal class OfflineLogout : Exception()

/** Calls are serialized by AccountController. Refresh secrets are sealed in noBackupFilesDir. */
internal class SiteLogin(private val vault: RefreshVault) {
    private val http by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(20, TimeUnit.SECONDS).build()
    }
    private var access: String? = null
    private var deadline = 0L
    private var subject = 0L
    private var eligible = emptySet<Long>()
    private var tickets = emptySet<Long>()

    private fun call(path: String, body: JsonObject? = null, authenticated: Boolean = false): JsonElement {
        if (authenticated && (access == null || SystemClock.elapsedRealtime() >= deadline)) refresh()
        val request = Request.Builder().url("https://mbarani.ir/api/alpha6/$path")
            .header("Cache-Control", "no-store")
        if (body != null) request.post(body.toString().toRequestBody("application/json".toMediaType()))
        if (authenticated) request.header("Authorization", "Bearer " + checkNotNull(access))
        return http.newCall(request.build()).execute().use { r ->
            when (r.code) {
                401,403 -> throw SessionEnded()
                400,422 -> throw InvalidForm()
                429 -> throw LoginLimited()
            }
            require(r.code == 200 && r.body.contentType()?.subtype == "json")
            val source = r.body.source()
            require(!source.request(2_000_001L))
            JsonParser.parseString(source.readUtf8())
        }
    }

    private fun accept(data: JsonObject) {
        val next = data["refresh_token"].asString
        val bearer = data["access_token"].asString
        require(next.length == 48 && bearer.length == 48)
        vault.write(next)
        access = bearer
        deadline = SystemClock.elapsedRealtime() + (data["expires_in"].asLong.coerceIn(30,300) - 15) * 1000
    }

    private fun refreshBody(secret: String) = JsonObject().apply { addProperty("refresh_token", secret) }

    private fun refresh() {
        val saved = vault.read() ?: throw SessionEnded()
        accept(call("refresh", refreshBody(saved)).asJsonObject)
    }

    fun features(): Features {
        val flags = call("features").asJsonObject
        return Features(flags["register"].asBoolean, flags["reset"].asBoolean)
    }

    fun restore(): PersonalPage? {
        if (vault.read() == null) return null
        return read()
    }

    fun submit(op: String, mobile: String, password: CharArray, code: String, name: String) {
        require(op in setOf("login","register","register-code","forgot","reset"))
        val number = try { OwnerPermit.normalize(mobile) } catch (_: IllegalArgumentException) { throw InvalidForm() }
        val fields = JsonObject().apply {
            addProperty("mobile",number)
            if (op in setOf("login","register","reset")) addProperty("password",String(password))
            if (op in setOf("register","reset")) {
                addProperty("password2",get("password").asString)
                addProperty("code",code.map { it.digitToInt().digitToChar() }.joinToString(""))
            }
            if (op=="register") addProperty("name",name.trim())
        }
        password.fill('\u0000')
        val result = call(op,fields).asJsonObject
        if (op=="login") accept(result)
    }

    fun forget() {
        subject = 0
        access = null
        eligible = emptySet()
        tickets = emptySet()
        vault.write(null)
    }

    fun logout() {
        val old = try { vault.read() } finally { forget() }
        if (old != null) try { call("logout",refreshBody(old)) } catch (_: Exception) { throw OfflineLogout() }
    }

    fun read(): PersonalPage {
        val me = call("me",authenticated = true).asJsonObject
        val id = me["id"].asLong
        val role = me["role"].asString
        if (id<=0 || (subject!=0L && subject!=id) || role !in setOf("user","admin")) throw AccountDenied()
        subject = id
        val rows = AccountMapping.orders(call("orders",authenticated = true),id)
        eligible = rows.filter { it.status=="approved" && it.issued && !it.disabled }.map { it.id }.toSet()
        val history = AccountMapping.tickets(call("tickets",authenticated = true),id)
        tickets = history.map { it.id }.toSet()
        return PersonalPage(me["name"].asString.take(120),rows,history,role,
            me["mobile"]?.takeIf { it.isJsonPrimitive }?.asString.orEmpty())
    }

    fun usage(id: Long): Meter {
        require(id in eligible)
        return AccountMapping.usage(call("orders/$id/usage",authenticated=true).asJsonObject,id)
    }

    fun messages(id: Long): List<ThreadEntry> {
        require(id in tickets)
        val data = call("tickets/$id",authenticated=true).asJsonObject
        if (data["user_id"].asLong!=subject || data["id"].asLong!=id) throw AccountDenied()
        return data.getAsJsonArray("messages").map {
            val item = it.asJsonObject
            ThreadEntry(item["staff"].asBoolean,item["body"].asString,
                item["at"]?.takeIf { value -> value.isJsonPrimitive }?.asString.orEmpty().take(10))
        }
    }
}
