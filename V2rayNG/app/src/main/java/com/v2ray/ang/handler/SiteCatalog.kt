package com.v2ray.ang.handler

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

internal data class SitePlan(
    val id: Int, val category: Int, val name: String, val price: Long,
    val volume: String, val days: Int, val devices: Int, val available: Boolean,
)
internal data class SiteText(val title: String, val body: String)
internal data class SiteBanner(val path: String, val caption: SiteText, val bytes: ByteArray? = null)
internal data class SiteCatalog(
    val categories: Map<Int, String> = emptyMap(),
    val plans: List<SitePlan> = emptyList(),
    val notices: List<SiteText> = emptyList(),
    val help: List<SiteText> = emptyList(),
    val banners: List<SiteBanner> = emptyList(),
    val incomplete: Boolean = false,
)

internal object SitePublicApi {
    private const val ORIGIN = "https://mbarani.ir"
    private val client by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .callTimeout(12, TimeUnit.SECONDS).retryOnConnectionFailure(false).build()
    }
    private val allowed = setOf("/api/channel", "/api/plans", "/api/plan-categories", "/api/home",
        "/api/announcements", "/api/plans-guide", "/app-banner.php")
    private val media = Regex("/uploads/(hero|carousel|app-banner)/[A-Za-z0-9_-]+[.](png|webp|jpe?g)")

    internal fun imagePath(value: String): String? =
        value.removePrefix(ORIGIN).takeIf { media.matches(it) }

    data class Post(val body: String, val kind: String, val mediaUrl: String?)

    fun channel(): List<Post> {
        val feed = JsonParser.parseString(read("/api/channel").decodeToString()).asJsonObject
        return feed.getAsJsonArray("posts").take(60).mapNotNull {
            val row = it.asJsonObject
            val mediaUrl = row.str("media_url")
                .takeIf { path -> Regex("/uploads/channel/[A-Za-z0-9_.-]+").matches(path) }
                ?.let { path -> ORIGIN + path }
            val body = row.str("body")
            if (body.isBlank() && mediaUrl == null) null else Post(body, row.str("kind"), mediaUrl)
        }
    }

    private fun read(path: String, image: Boolean = false): ByteArray {
        require(if (image) media.matches(path) else path in allowed)
        val max = if (image) 3_000_000L else 512_000L
        val request = Request.Builder().url(ORIGIN + path).get().build()
        return client.newCall(request).execute().use { response ->
            require(response.code == 200)
            val body = response.body
            val type = body.contentType()
            require(if (image) type?.type == "image" else type?.subtype == "json")
            require(body.contentLength() <= max)
            val source = body.source()
            require(!source.request(max + 1))
            source.readByteArray()
        }
    }

    private fun JsonObject.str(k: String) = get(k)?.takeIf { it.isJsonPrimitive }
        ?.asString?.trim()?.take(4096).orEmpty()
    private fun JsonObject.text() = SiteText(str("title"), str("body"))
    private fun rows(json: String) = JsonParser.parseString(json).asJsonArray.map { it.asJsonObject }
    private fun JsonObject.active() = str("is_active") in setOf("1", "true")

    internal fun products(categories: String, plans: String): SiteCatalog {
        val groups = rows(categories).filter { it.active() }.associate {
            it.str("id").toInt() to it.str("name").also { name -> require(name.isNotEmpty()) }
        }
        // The plans endpoint also returns products from hidden categories.
        val items = rows(plans).filter { it.active() && it.str("category_id").toInt() in groups }.map {
            val volume = it.str("volume_gb").toBigDecimal()
            require(volume.signum() >= 0 && volume.scale() in 0..6 && volume.precision() <= 16)
            SitePlan(it.str("id").toInt(), it.str("category_id").toInt(), it.str("name"),
                it.str("price").toLong(), volume.stripTrailingZeros().toPlainString(),
                it.str("duration_days").toInt(), it.str("users_count").toInt(),
                it.str("in_stock") in setOf("1", "true"))
        }
        require(items.all { it.category in groups && it.price >= 0 && it.name.isNotBlank() &&
            it.days >= 0 && it.devices >= 0 } && items.distinctBy { it.id }.size == items.size)
        return SiteCatalog(groups, items)
    }

    internal fun notices(json: String) = rows(json).filter {
        it.active() && it.str("audience") == "all"
    }.map { it.text() }

    internal fun home(json: String): SiteCatalog {
        val fields = JsonObject()
        JsonReader(json.reader()).use { reader ->
            reader.beginObject()
            while (reader.hasNext()) {
                val key = reader.nextName()
                if (key in setOf("accordion", "hero_mode", "hero_slides", "carousel")) {
                    fields.add(key, JsonParser.parseReader(reader))
                } else reader.skipValue()
            }
            reader.endObject()
        }
        val hero = fields.str("hero_mode") == "hero"
        val slides = fields.getAsJsonArray(if (hero) "hero_slides" else "carousel")
        val banners = slides?.toList().orEmpty().mapNotNull { item ->
            val row = item.asJsonObject
            val url = if (hero) row.str("bg_m").ifBlank { row.str("bg") } else row.str("url")
            imagePath(url)?.let { SiteBanner(it, SiteText(row.str("title"), row.str("desc"))) }
        }
        return SiteCatalog(banners = banners, help = fields.getAsJsonArray("accordion")
            ?.toList().orEmpty().map { it.asJsonObject.text() })
    }

    suspend fun fetch(): SiteCatalog = coroutineScope {
        fun json(path: String) = read(path).decodeToString()
        val core = async { products(json("/api/plan-categories"), json("/api/plans")) }
        val home = async { runCatching { home(json("/api/home")) }.getOrNull() }
        val notices = async { runCatching { notices(json("/api/announcements")) }.getOrNull() }
        val guide = async { runCatching {
            val g = JsonParser.parseString(json("/api/plans-guide")).asJsonObject
            listOf(SiteText(g.str("help_title"), g.getAsJsonArray("help_steps")
                .joinToString("\n") { it.asString })) + g.getAsJsonArray("compare_items").map { it.asJsonObject.text() }
        }.getOrNull() }
        val app = async { runCatching {
            imagePath(JsonParser.parseString(json("/app-banner.php")).asJsonObject.str("image"))
        }.getOrNull() }
        val base = core.await()
        val content = home.await()
        val path = app.await()
        val images = (content?.banners.orEmpty() + listOfNotNull(path?.let {
            SiteBanner(it, SiteText("", ""))
        })).distinctBy { it.path }.take(8).map { banner ->
            async { banner.copy(bytes = runCatching { read(banner.path, true) }.getOrNull()) }
        }.awaitAll()
        base.copy(notices = notices.await().orEmpty(), banners = images,
            help = content?.help.orEmpty() + guide.await().orEmpty(),
            incomplete = content == null || notices.await() == null || guide.await() == null ||
                path == null || images.any { it.bytes == null })
    }
}
