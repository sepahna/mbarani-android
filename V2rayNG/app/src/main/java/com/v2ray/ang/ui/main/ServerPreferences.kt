package com.v2ray.ang.ui.main

import com.v2ray.ang.R
import com.v2ray.ang.handler.MmkvManager

enum class ListDensity(val label: Int) {
    Normal(R.string.list_normal), Compact(R.string.list_compact), Ultra(R.string.list_ultra)
}

internal data class ServerPreferences(
    val density: ListDensity = ListDensity.Normal,
    val stars: Set<String> = emptySet(),
    val pins: Set<String> = emptySet()
) {
    fun toggle(id: String, pin: Boolean): ServerPreferences {
        val current = if (pin) pins else stars
        val updated = if (id in current) current - id else current + id
        return if (pin) copy(pins = updated) else copy(stars = updated)
    }

    fun <T> ordered(items: List<T>, id: (T) -> String): List<T> {
        if (pins.isEmpty()) return items
        val (first, rest) = items.partition { id(it) in pins }
        return first + rest
    }

    fun save(previous: ServerPreferences) {
        if (density != previous.density) MmkvManager.encodeSettings(MODE, density.ordinal)
        if (stars != previous.stars) MmkvManager.encodeSettings(STARS, stars.toMutableSet())
        if (pins != previous.pins) MmkvManager.encodeSettings(PINS, pins.toMutableSet())
    }

    companion object {
        private const val MODE = "barani_list_density"
        private const val STARS = "barani_server_stars"
        private const val PINS = "barani_server_pins"
        fun load() = ServerPreferences(
            ListDensity.entries.getOrNull(MmkvManager.decodeSettingsInt(MODE, 0)) ?: ListDensity.Normal,
            MmkvManager.decodeSettingsStringSet(STARS).orEmpty().toSet(),
            MmkvManager.decodeSettingsStringSet(PINS).orEmpty().toSet()
        )
    }
}
