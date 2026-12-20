package com.v2ray.ang.handler

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

internal data class SitePlan(
    val id: Int, val category: Int, val name: String, val price: Long,
    val volume: String, val days: Int, val devices: Int, val available: Boolean,
    val description: String = "", val originalPrice: Long? = null, val discountTitle: String = "",
)
internal data class SiteText(val title: String, val body: String)
internal data class SiteBanner(val path: String, val caption: SiteText, val bytes: ByteArray? = null)
internal data class SiteQuickAccess(
    val id: String, val title: String, val subtitle: String, val icon: String,
    val action: String, val href: String, val iframeUrl: String, val span: Int,
    val badge: String, val color: String,
)
internal data class SiteQuickSection(val id: String, val title: String, val columns: Int, val items: List<SiteQuickAccess>)
internal data class SiteArticle(val title: String, val link: String)
internal data class SiteStory(val id: String, val title: String, val body: String, val type: String,
    val mediaUrl: String?, val coverUrl: String?)
internal data class PublicLeader(val rank: Int, val name: String)
internal data class PublicLeaderboard(val id: String, val entries: List<PublicLeader>)
internal data class SiteCatalog(
    val categories: Map<Int, String> = emptyMap(),
    val categoryBadges: Map<Int, String> = emptyMap(),
    val plans: List<SitePlan> = emptyList(),
    val notices: List<SiteText> = emptyList(),
    val help: List<SiteText> = emptyList(),
    val banners: List<SiteBanner> = emptyList(),
    val quickSections: List<SiteQuickSection> = emptyList(),
    val articles: List<SiteArticle> = emptyList(),
    val stories: List<SiteStory> = emptyList(),
    val homeNotices: List<SiteText> = emptyList(),
    val leaderboards: List<PublicLeaderboard> = emptyList(),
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

    data class Post(
        val id: Long, val body: String, val kind: String, val mediaUrl: String?,
        val mediaName: String, val mediaType: String, val thumbnail: String?,
        val poster: String?, val moreUrl: String?, val reactions: List<ChannelReaction>,
    )
    data class ChannelReaction(val emoji: String, val count: Int)

    fun channel(): List<Post> {
        return parseChannel(read("/api/channel").decodeToString())
    }

    internal fun parseChannel(json: String): List<Post> {
        val feed = JsonParser.parseString(json).asJsonObject
        val posts = feed.getAsJsonArray("posts") ?: return emptyList()
        return posts.take(60).mapNotNull {
            val row = it.asJsonObject
            val mediaUrl = row.str("media_url")
                .takeIf { path -> Regex("/uploads/channel/[A-Za-z0-9_.-]+").matches(path) }
                ?.let { path -> ORIGIN + path }
            val body = row.str("body")
            val thumbnail = row.str("media_thumb").takeIf { value ->
                value.length <= 180_000 && value.matches(Regex("data:image/(png|jpeg|webp);base64,[A-Za-z0-9+/=]+"))
            }
            val posterPath = row.str("media_poster").takeIf { path ->
                Regex("/uploads/channel/[A-Za-z0-9_.-]+").matches(path)
            }
            val moreUrl = row.str("more_url").takeIf { url ->
                runCatching { java.net.URI(url) }.getOrNull()?.let { uri ->
                    uri.scheme == "https" && uri.host == "mbarani.ir" && uri.userInfo == null
                } == true
            }
            val reactions = row.getAsJsonArray("reactions")?.take(12)?.mapNotNull { item ->
                runCatching {
                    val reaction = item.asJsonObject
                    val emoji = reaction.str("emoji").take(16)
                    val count = reaction.get("count")?.asInt?.coerceIn(0, 1_000_000) ?: 0
                    if (emoji.isNotBlank() && count > 0) ChannelReaction(emoji, count) else null
                }.getOrNull()
            }.orEmpty()
            if (body.isBlank() && mediaUrl == null) null else Post(
                row.get("id")?.asLong ?: 0L, body, row.str("kind").take(32), mediaUrl,
                row.str("media_name").take(100), row.str("media_type").take(16), thumbnail,
                posterPath?.let { ORIGIN + it }, moreUrl, reactions,
            )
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
    private fun publicLeaders(reader: JsonReader): JsonArray {
        val result = JsonArray()
        reader.beginArray()
        var index = 0
        while (reader.hasNext()) {
            if (index++ >= 10) {
                reader.skipValue()
                continue
            }
            var rank: Int? = null
            var name = ""
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "rank" -> rank = if (reader.peek() == JsonToken.NUMBER) runCatching { reader.nextInt() }.getOrNull()
                        else { reader.skipValue(); null }
                    "name" -> name = if (reader.peek() == JsonToken.STRING) reader.nextString()
                        .filterNot { it.isISOControl() || it.code in 0x202a..0x202e || it.code in 0x2066..0x2069 }
                        .trim().take(60)
                        else { reader.skipValue(); "" }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            val safeRank = rank ?: continue
            if (name.isNotBlank()) result.add(JsonObject().apply {
                addProperty("rank", safeRank)
                addProperty("name", name)
            })
        }
        reader.endArray()
        return result
    }
    private fun JsonObject.text() = SiteText(str("title"), str("body"))
    private fun rows(json: String) = JsonParser.parseString(json).asJsonArray.map { it.asJsonObject }
    private fun JsonObject.active() = str("is_active") in setOf("1", "true")

    internal fun products(categories: String, plans: String): SiteCatalog {
        val groups = rows(categories).filter { it.active() }.associate {
            it.str("id").toInt() to it.str("name").also { name -> require(name.isNotEmpty()) }
        }
        val categoryBadges = rows(categories).filter { it.active() }.mapNotNull {
            it.str("id").toIntOrNull()?.let { id -> id to it.str("badge").take(48) }
        }.filter { it.second.isNotBlank() }.toMap()
        // The plans endpoint also returns products from hidden categories.
        val items = rows(plans).filter { it.active() && it.str("category_id").toInt() in groups }.map {
            val volume = it.str("volume_gb").toBigDecimal()
            require(volume.signum() >= 0 && volume.scale() in 0..6 && volume.precision() <= 16)
            SitePlan(it.str("id").toInt(), it.str("category_id").toInt(), it.str("name"),
                it.str("price").toLong(), volume.stripTrailingZeros().toPlainString(),
                it.str("duration_days").toInt(), it.str("users_count").toInt(),
                it.str("in_stock") in setOf("1", "true"), it.str("description").take(240),
                it.str("original_price").toLongOrNull()?.takeIf { price -> price > 0 },
                it.str("discount_title").take(48))
        }
        require(items.all { it.category in groups && it.price >= 0 && it.name.isNotBlank() &&
            it.days >= 0 && it.devices >= 0 } && items.distinctBy { it.id }.size == items.size)
        return SiteCatalog(categories = groups, categoryBadges = categoryBadges, plans = items)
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
                if (key in setOf("top_users_month", "top_users_year", "top_users_popular")) {
                    fields.add(key, publicLeaders(reader))
                } else if (key in setOf("accordion", "hero_mode", "hero_slides", "carousel", "quick_sections", "blog", "stories", "temp_notices")) {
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
        val sections = fields.getAsJsonArray("quick_sections")?.toList().orEmpty().mapNotNull { element ->
            val section = element.asJsonObject
            if (!section.active()) return@mapNotNull null
            val entries = section.getAsJsonArray("items")?.toList().orEmpty().mapNotNull { row ->
                val item = row.asJsonObject
                if (!item.active()) return@mapNotNull null
                val id = item.str("id").take(80)
                val title = item.str("title").take(80)
                if (id.isBlank() || title.isBlank()) return@mapNotNull null
                val href = item.str("href").take(240).takeIf { it.startsWith("/") && !it.startsWith("//") }.orEmpty()
                val iframe = item.str("iframe_url").take(240)
                    .takeIf { it == "https://uptime.baranix.ir/status/all" }.orEmpty()
                SiteQuickAccess(id, title, item.str("subtitle").take(100), item.str("icon").take(64),
                    item.str("action").take(24), href, iframe,
                    item.str("span").toIntOrNull()?.coerceIn(1, 4) ?: 1, item.str("badge").take(32),
                    item.str("color").takeIf { it.matches(Regex("#[0-9a-fA-F]{6}")) }.orEmpty())
            }
            val id = section.str("id").take(80)
            val title = section.str("title").take(80)
            if (id.isBlank() || title.isBlank() || entries.isEmpty()) null
            else SiteQuickSection(id, title, section.str("columns").toIntOrNull()?.coerceIn(2, 4) ?: 3, entries)
        }
        val articles = fields.getAsJsonArray("blog")?.toList().orEmpty().mapNotNull { row ->
            val article = row.asJsonObject
            val title = article.str("title").take(120)
            val link = article.str("link").take(240)
            if (article.active() && title.isNotBlank() && link.startsWith("/") && !link.startsWith("//"))
                SiteArticle(title, link) else null
        }
        val stories = fields.getAsJsonArray("stories")?.toList().orEmpty().mapNotNull { row ->
            val story = row.asJsonObject
            val id = story.str("id").take(48)
            val title = story.str("title").take(120)
            val media = story.str("video_url").takeIf { storyPath(it, video = true) }?.let { ORIGIN + it }
            val cover = story.str("cover_url").takeIf { storyPath(it, video = false) }?.let { ORIGIN + it }
            if (!story.active() || id.isBlank() || title.isBlank()) null
            else SiteStory(id, title, story.str("body").take(600), story.str("type").take(24), media, cover)
        }
        val homeNotices = fields.get("temp_notices")?.let { element ->
            val rows = if (element.isJsonArray) element.asJsonArray.toList() else listOf(element)
            rows.mapNotNull { row ->
                runCatching { row.asJsonObject }.getOrNull()?.takeIf { it.active() }?.text()
                    ?.takeIf { it.title.isNotBlank() || it.body.isNotBlank() }
            }
        }.orEmpty()
        val leaderboards = listOf("month", "year", "popular").mapNotNull { period ->
            val rows = fields.getAsJsonArray("top_users_$period")?.toList().orEmpty().take(10)
            val entries = rows.mapNotNull { element ->
                val person = element.asJsonObject
                val rank = person.get("rank")?.takeIf { it.isJsonPrimitive }?.asInt ?: return@mapNotNull null
                val name = person.str("name").take(60)
                if (rank !in 1..100 || name.isBlank()) null else PublicLeader(rank, name)
            }.distinctBy { it.rank }
            if (entries.isEmpty()) null else PublicLeaderboard(period, entries)
        }
        return SiteCatalog(banners = banners, help = fields.getAsJsonArray("accordion")
            ?.toList().orEmpty().map { it.asJsonObject.text() }, quickSections = sections, articles = articles,
            leaderboards = leaderboards, stories = stories, homeNotices = homeNotices)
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
            quickSections = content?.quickSections.orEmpty(), articles = content?.articles.orEmpty(),
            stories = content?.stories.orEmpty(), homeNotices = content?.homeNotices.orEmpty(),
            help = content?.help.orEmpty() + guide.await().orEmpty(),
            incomplete = content == null || notices.await() == null || guide.await() == null ||
                path == null || images.any { it.bytes == null })
    }

    private fun storyPath(path: String, video: Boolean): Boolean {
        val extension = if (video) "(mp4|mov|webm)" else "(png|webp|jpe?g)"
        return Regex("/uploads/stories/[A-Za-z0-9_-]+\\.$extension", RegexOption.IGNORE_CASE).matches(path)
    }
}
