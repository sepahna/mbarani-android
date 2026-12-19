package com.v2ray.ang.handler

import android.os.SystemClock
import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.Call
import okhttp3.MultipartBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.ByteString.Companion.decodeBase64
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

internal data class PurchaseRow(
    val id: Long, val title: String, val date: String, val amount: Long, val status: String,
    val provision: String, val disabled: Boolean, val issued: Boolean, val volumeGb: Double? = null,
) {
    val waitingForService get() = status == "pending" || (status == "approved" && !issued && !disabled)
}
internal data class Meter(
    val used: Long?, val remaining: Long?, val expires: String, val enabled: Boolean?, val live: Boolean,
)
internal class TicketPreview(val count: Int, val latest: String)
internal data class PersonalPage(val name: String, val orders: List<PurchaseRow>, val tickets: List<OwnedTicket>,
    val role: String, val mobile: String, val mobileVerified: Boolean, val email: String, val emailVerified: Boolean, val wallet: Long?)
internal class AccountDenied : Exception()
internal class SessionEnded : Exception()
internal class LoginLimited : Exception()

internal object AccountMapping {
    fun staff(row: JsonObject) = (row["is_staff"] ?: row["staff"])?.asString in setOf("1","true")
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
                row.text("config_disabled") != "0", row.text("issued") == "true" || row.text("provision_client").isNotBlank(),
                row.text("volume_gb").toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 })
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
        val unread = row.text("unread_count").toIntOrNull() ?: 0
        require(unread >= 0)
        OwnedTicket(row.text("id").toLong(), row.text("subject").take(180), row.text("status"), unread)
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


internal class Charge(val amount: Long, val status: String, val date: String)
internal class WalletHistory(val balance: Long, val charges: List<Charge>)
internal class PriceQuote(val plan: Int, val code: String, val amount: Long)
internal class CheckoutRequest(val id: String, val plan: Int, val wallet: Boolean,
    val coupon: String, val note: String, val receipt: Uri?)
internal class RenewalRequest(val id: String, val wallet: Boolean, val note: String, val receipt: Uri?)

internal data class Features(val register: Boolean = false, val reset: Boolean = false,
    val emailReset: Boolean = false, val smsVerification: Boolean = false,
    val commerce: Boolean = false, val checkout: Boolean = false, val renewal: Boolean = false)
internal object AccountEmailRules {
    private val addressPattern = Regex("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")
    fun valid(address: String) = address.length <= 190 && addressPattern.matches(address.trim())
    fun resetReady(address: String, code: String, password: String, repeat: String) =
        valid(address) && code.length == 6 && code.all(Char::isDigit) && password.length in 8..72 &&
            password.toByteArray().size <= 72 && password == repeat
    fun asciiDigits(code: String) = code.mapNotNull { it.digitToIntOrNull()?.digitToChar() }.joinToString("")
}
internal class ThreadEntry(val staff: Boolean, val body: String, val day: String, val attachment: String = "", val messageId: Long = 0)
internal class InvalidForm : Exception()
internal class OfflineLogout : Exception()

/** Calls are serialized by AccountController. Refresh secrets are sealed in noBackupFilesDir. */
internal class SiteLogin(
    private val vault: RefreshVault,
    private val resolver: ContentResolver,
    private val origin: HttpUrl = "https://mbarani.ir/".toHttpUrl(),
) {
    init {
        require(origin.username.isEmpty() && origin.password.isEmpty() && origin.encodedPath == "/" &&
            origin.query == null && origin.fragment == null)
        require((origin.isHttps && origin.host == "mbarani.ir" && origin.port == 443) ||
            (!origin.isHttps && origin.host == "127.0.0.1" && origin.port == 18332))
    }
    private val http by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(20, TimeUnit.SECONDS).build()
    }
    private var access: String? = null
    private var deadline = 0L
    private var subject = 0L
    private var eligible = emptySet<Long>()
    private var tickets = emptySet<Long>()

    private fun call(path: String, body: JsonObject? = null, authenticated: Boolean = false,
                     apiVersion: String = "alpha6", requestBody: okhttp3.RequestBody? = null): JsonElement {
        if (authenticated && (access == null || SystemClock.elapsedRealtime() >= deadline)) refresh()
        val request = Request.Builder().url(origin.resolve("/api/$apiVersion/$path")!!)
            .header("Cache-Control", "no-store")
        if (requestBody != null) request.post(requestBody)
        else if (body != null) request.post(body.toString().toRequestBody("application/json".toMediaType()))
        if (authenticated) request.header("Authorization", "Bearer " + checkNotNull(access))
        return http.newCall(request.build()).execute().use { r ->
            when (r.code) {
                401,403 -> throw SessionEnded()
                400,409,413,415,422 -> throw InvalidForm()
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
        val email = call("features", apiVersion = "alpha61").asJsonObject
        return Features(flags["register"].asBoolean, flags["reset"].asBoolean,
            email["email"]?.asBoolean == true,email["sms"]?.asBoolean == true,
            flags["commerce"]?.asBoolean == true, flags["checkout"]?.asBoolean == true,
            flags["renewal"]?.asBoolean == true)
    }

    fun restore(): PersonalPage? {
        if (vault.read() == null) return null
        return read()
    }

    fun submit(op: String, mobile: String, password: CharArray, code: String, name: String, email: String = "", lastName: String = "") {
        require(op in setOf("login","register","register-code","forgot","reset","email-request","email-reset","email-code","email-verify"))
        val number = try { OwnerPermit.normalize(mobile) } catch (_: IllegalArgumentException) { throw InvalidForm() }
        val fields = JsonObject().apply {
            addProperty("mobile",number)
            if (op in setOf("login","register","reset","email-reset")) addProperty("password",String(password))
            if (op in setOf("reset","email-reset")) {
                addProperty("password2",get("password").asString)
                addProperty("code",code.map { it.digitToInt().digitToChar() }.joinToString(""))
            }
            if (op=="register") {
                addProperty("password2",get("password").asString)
                addProperty("name",name.trim())
                addProperty("last_name",lastName.trim())
                if (email.isNotBlank()) addProperty("email",email.trim().lowercase())
            }
            if (op in setOf("email-request","email-reset")) addProperty("email",email.trim().lowercase())
            if (op=="email-reset") addProperty("code",AccountEmailRules.asciiDigits(code))
        }
        password.fill('\u0000')
        val result = if (op.startsWith("email-")) {
            val endpoint = when (op) {
                "email-request" -> "password/request"
                "email-reset" -> "password/reset"
                else -> throw InvalidForm()
            }
            call(endpoint,fields,apiVersion="alpha61").asJsonObject
        } else call(op,fields).asJsonObject
        if (op in setOf("login","register")) accept(result)
    }

    fun sendProfileEmailCode(email: String, currentPassword: CharArray) {
        val fields = JsonObject().apply {
            addProperty("email",email.trim().lowercase())
            addProperty("current_password",String(currentPassword))
        }
        currentPassword.fill('\u0000')
        call("profile/email-code",fields,true,"alpha61")
    }

    fun verifyProfileEmail(email: String, code: String) {
        val fields = JsonObject().apply {
            addProperty("email",email.trim().lowercase())
            addProperty("code",AccountEmailRules.asciiDigits(code))
        }
        call("profile/email-verify",fields,true,"alpha61")
    }

    fun sendProfileMobileCode(currentPassword: CharArray) {
        val fields=JsonObject().apply { addProperty("current_password",String(currentPassword)) }
        currentPassword.fill('\u0000')
        call("profile/mobile-code",fields,true,"alpha61")
    }

    fun verifyProfileMobile(code: String) {
        val fields=JsonObject().apply { addProperty("code",AccountEmailRules.asciiDigits(code)) }
        call("profile/mobile-verify",fields,true,"alpha61")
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
        val rows = refreshOrders()
        val history = AccountMapping.tickets(call("tickets",authenticated = true),id)
        tickets = history.map { it.id }.toSet()
        val email = call("profile/email",authenticated=true,apiVersion="alpha61").asJsonObject
        return PersonalPage(me["name"].asString.take(120),rows,history,role,
            me["mobile"]?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            email["mobile_verified"]?.asBoolean == true,
            email["email"]?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
            email["verified"]?.asBoolean == true, me["wallet_balance"]?.asLong)
    }

    fun refreshOrders(): List<PurchaseRow> {
        require(subject > 0)
        val rows = AccountMapping.orders(call("orders",authenticated = true),subject)
        eligible = rows.filter { it.status=="approved" && it.issued && !it.disabled }.map { it.id }.toSet()
        return rows
    }

    fun usage(id: Long): Meter {
        require(id in eligible)
        return AccountMapping.usage(call("orders/$id/usage",authenticated=true).asJsonObject,id)
    }

    fun messages(id: Long): List<ThreadEntry> {
        require(id in tickets)
        val data = call("tickets/$id",authenticated=true).asJsonObject
        if (data["user_id"].asLong!=subject || data["id"].asLong!=id) throw AccountDenied()
        runCatching { call("tickets/$id/seen",JsonObject(),authenticated=true) }
        return data.getAsJsonArray("messages").map {
            val item = it.asJsonObject
            val staff = AccountMapping.staff(item)
            ThreadEntry(staff,item["body"]?.takeIf { value -> value.isJsonPrimitive }?.asString.orEmpty(),
                (item["created_at"] ?: item["at"])?.takeIf { value -> value.isJsonPrimitive }?.asString.orEmpty().take(10),
                item["attachment_name"]?.takeIf { value -> value.isJsonPrimitive }?.asString.orEmpty().take(160), item["id"]?.asLong ?: 0L)
        }
    }

    fun privateFile(ticket: Long, message: Long): ByteArray {
        require(ticket in tickets && message > 0)
        if (access == null || SystemClock.elapsedRealtime() >= deadline) refresh()
        val request = Request.Builder()
            .url(origin.resolve("/api/alpha6/tickets/$ticket/files/$message")!!)
            .header("Authorization", "Bearer " + checkNotNull(access))
            .header("Cache-Control", "no-store").build()
        return http.newCall(request).execute().use { response ->
            if (response.code == 401) throw SessionEnded()
            require(response.code == 200 && response.body.contentType()?.subtype == "octet-stream")
            val source = response.body.source()
            require(!source.request(5L * 1024 * 1024 + 1))
            source.readByteArray()
        }
    }

    private fun attachment(uri: Uri): ByteArray {
        require(uri.scheme == "content")
        val bytes = resolver.openInputStream(uri)?.use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                require(total <= 5 * 1024 * 1024)
                output.write(buffer,0,read)
            }
            output.toByteArray()
        } ?: throw InvalidForm()
        return bytes
    }

    fun delivery(id: Long): String {
        require(id in eligible)
        val result = call("orders/$id/delivery", authenticated = true).asJsonObject
        require(result["id"].asLong == id)
        val url = result["url"].asString
        require(url.length in 10..4096 && url.none { it.isWhitespace() || it.isISOControl() })
        val uri = java.net.URI(url)
        val secure = uri.scheme == "https" && uri.host == "mbarani.ir" && uri.port in setOf(-1, 443)
        val localFixture = !origin.isHttps && uri.scheme == "http" && uri.host == "127.0.0.1" &&
            uri.port == origin.port
        require((secure || localFixture) && uri.userInfo == null &&
            uri.fragment == null)
        return url
    }

    fun walletHistory(): WalletHistory {
        val data = call("wallet", authenticated = true).asJsonObject
        return WalletHistory(data["balance"].asLong, data.getAsJsonArray("charges").take(50).map {
            val row = it.asJsonObject
            Charge(row["amount"].asLong, row["status"].asString.take(24), row["created_at"].asString.take(10))
        })
    }

    fun saveName(name: String) {
        require(name.length in 2..80)
        call("profile/name", JsonObject().apply { addProperty("name", name) }, authenticated = true)
    }

    fun quote(plan: Int, code: String): PriceQuote {
        val result = call("coupons/check", JsonObject().apply {
            addProperty("plan_id", plan)
            addProperty("code", code)
        }, authenticated = true).asJsonObject
        return PriceQuote(plan, code, result["price_after"].asLong.also { require(it >= 0) })
    }

    fun checkout(order: CheckoutRequest): Long {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("request_id", order.id)
            .addFormDataPart("plan_id", order.plan.toString())
            .addFormDataPart("payment_method", if (order.wallet) "wallet" else "card")
            .addFormDataPart("coupon_code", order.coupon)
        if (!order.wallet) {
            form.addFormDataPart("receipt_note", order.note)
            order.receipt?.let { uri ->
                require(uri.scheme == "content")
                val mime = resolver.getType(uri)
                if (mime != "image/png" && mime != "image/jpeg") throw InvalidForm()
                form.addFormDataPart("receipt", "receipt", attachment(uri).toRequestBody(mime.toMediaType()))
            }
        }
        return call("checkout", authenticated = true, requestBody = form.build())
            .asJsonObject["id"].asLong.also { require(it > 0) }
    }

    fun renew(orderId: Long, order: RenewalRequest): Long {
        require(orderId in eligible && order.id.length in 8..64)
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("request_id", order.id)
            .addFormDataPart("payment_method", if (order.wallet) "wallet" else "card")
        if (!order.wallet) {
            form.addFormDataPart("receipt_note", order.note)
            order.receipt?.let { uri ->
                require(uri.scheme == "content")
                val mime = resolver.getType(uri)
                if (mime != "image/png" && mime != "image/jpeg") throw InvalidForm()
                form.addFormDataPart("receipt", "receipt", attachment(uri).toRequestBody(mime.toMediaType()))
            }
        }
        return call("orders/$orderId/renew", authenticated = true, requestBody = form.build())
            .asJsonObject["id"].asLong.also { require(it == orderId) }
    }

    fun createTicket(subject: String, body: String) {
        require(subject.trim().length in 3..200 && body.trim().length in 2..4000)
        val fields = JsonObject().apply { addProperty("subject",subject.trim()); addProperty("body",body.trim()) }
        call("tickets",fields,authenticated=true)
    }

    fun replyTicket(id: Long, body: String, uri: Uri?) {
        require(id in tickets && (body.isNotBlank() || uri != null))
        if (uri == null) {
            call("tickets/$id/messages",JsonObject().apply { addProperty("body",body.trim()) },authenticated=true)
            return
        }
        require(uri.scheme == "content")
        val mime = resolver.getType(uri)?.take(120)?.toMediaType() ?: "application/octet-stream".toMediaType()
        val name = runCatching {
            resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.substringAfterLast('/')?.take(120) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "attachment"
        val bytes = attachment(uri)
        val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("body",body.trim())
            .addFormDataPart("file",name,bytes.toRequestBody(mime))
            .build()
        call("tickets/$id/messages",authenticated=true,requestBody=multipart)
    }
}
