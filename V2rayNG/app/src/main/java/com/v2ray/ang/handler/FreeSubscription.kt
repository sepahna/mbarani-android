package com.v2ray.ang.handler

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.SubscriptionUpdateResult
import com.v2ray.ang.dto.entities.SubscriptionItem
import java.util.Base64

/**
 * The built-in «رایگان» group. Its address is fixed; the site response is the whole list.
 * A successful empty feed clears the group. An error response does not.
 */
object FreeSubscription {
    const val REMARKS = "رایگان"

    enum class ConfigCheck {
        /** The feed contained at least one config, so the list should replace the empty state. */
        Arrived,

        /** The feed was read and it still has no config. */
        NothingNew,

        /** The feed could not be read. */
        Failed,
    }

    /**
     * A manual check of the free feed. An explicit empty list is "nothing new"; a parsed
     * config is ready to show; anything else is a failed refresh.
     */
    fun interpretCheck(result: SubscriptionUpdateResult): ConfigCheck = when {
        result.configCount > 0 -> ConfigCheck.Arrived
        result.successCount > 0 && result.failureCount == 0 -> ConfigCheck.NothingNew
        else -> ConfigCheck.Failed
    }

    fun isFree(id: String?): Boolean = id == AppConfig.FREE_SUBSCRIPTION_ID

    /**
     * Free-group configs stay on this device. They are omitted from sharing, clipboard export,
     * and any guid that is either tagged with the free subscription or listed in that group.
     */
    fun blocksExport(subscriptionId: String?, listedInFreeGroup: Boolean = false): Boolean =
        isFree(subscriptionId) || listedInFreeGroup

    fun exportableGuids(
        guids: List<String>,
        freeGroupGuids: Set<String>,
        subscriptionIdOf: (String) -> String?,
    ): List<String> = guids.filterNot { guid ->
        blocksExport(subscriptionIdOf(guid), guid in freeGroupGuids)
    }

    /** Locks the fields the user must not change. Other fields, such as last update, stay. */
    fun pin(item: SubscriptionItem) {
        item.remarks = REMARKS
        item.url = AppConfig.FREE_SUBSCRIPTION_URL
        item.enabled = false
        item.autoUpdate = false
        item.updateInterval = AppConfig.SUBSCRIPTION_MIN_INTERVAL_MINUTES
        item.allowInsecureUrl = false
    }

    /**
     * True only for a deliberate empty list: a blank body, or base64 that decodes to blank.
     * Invalid text is not empty, so an error page cannot wipe the saved configs.
     */
    fun isExplicitlyEmptyFeed(body: String): Boolean {
        val compact = body.trim().replace("\\s".toRegex(), "")
        if (compact.isEmpty()) return true
        return try {
            String(Base64.getDecoder().decode(compact), Charsets.UTF_8).isBlank()
        } catch (_: IllegalArgumentException) {
            false
        }
    }
}
