package com.v2ray.ang.ui.main

data class HomeBanner(
    val imageUrl: String,
    val linkUrl: String,
)

/** Flat JSON from the site: {"image":"https://...","link":"https://..."} */
internal fun parseHomeBanner(body: String): HomeBanner? {
    val image = jsonStringField(body, "image")?.trim().orEmpty()
    if (!image.startsWith("https://")) return null
    val link = jsonStringField(body, "link")?.trim().orEmpty()
    val safeLink = if (link.startsWith("https://") || link.startsWith("http://")) link else ""
    return HomeBanner(image, safeLink)
}

private fun jsonStringField(body: String, key: String): String? {
    val match = Regex(""""$key"\s*:\s*"((?:\\.|[^"\\])*)"""").find(body) ?: return null
    return match.groupValues[1]
        .replace("\\/", "/")
        .replace("\\\"", "\"")
        .replace("\\\\", "\\")
}
