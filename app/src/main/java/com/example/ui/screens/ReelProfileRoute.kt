package com.example.ui.screens

import org.json.JSONObject

/** API identifiers are positive integral PKs, not public IDs or lossy coercions. */
internal fun JSONObject.positiveServerId(field: String): Int? {
    val value = when (val raw = opt(field)) {
        is Int -> raw
        is Long -> raw.takeIf { it in 1L..Int.MAX_VALUE.toLong() }?.toInt()
        is String -> raw.takeIf { it.matches(Regex("[1-9][0-9]{0,9}")) }?.toIntOrNull()
        else -> null
    }
    return value?.takeIf { it > 0 }
}

internal fun validReelRows(rows: List<JSONObject>): List<JSONObject> =
    rows.filter { it.positiveServerId("id") != null }.distinctBy { it.positiveServerId("id") }

internal data class ReelProfileReturn(
    val accountId: Int,
    val rows: List<JSONObject>,
    val cursor: String,
    val reelId: Int,
    val positionMs: Long,
    val sponsored: Boolean,
    val saved: Boolean
)

/** A grant refresh is authoritative only for this exact, unlocked row. New
 * URLs must be first-party media; an unchanged legacy HTTPS URL is allowed
 * only after the same authorization check. Never accept a different host. */
internal fun freshReelPlaybackUrl(
    response: JSONObject, reelId: Int, origin: String, previousUrl: String
): String? {
    val items = response.optJSONArray("items") ?: return null
    if (items.length() != 1) return null
    val item = items.optJSONObject(0) ?: return null
    if (item.positiveServerId("id") != reelId || item.opt("locked") != false) return null
    val value = item.opt("video_url") as? String ?: return null
    return try {
        val uri = java.net.URI(value)
        val base = java.net.URI(origin)
        if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null || uri.fragment != null) null
        else if (value == previousUrl) value
        else if (uri.host.equals(base.host, true) &&
            (if (uri.port == -1) 443 else uri.port) == (if (base.port == -1) 443 else base.port) &&
            Regex("/api/media/[0-9a-fA-F-]{36}").matches(uri.path.orEmpty())) value
        else null
    } catch (_: Exception) { null }
}
