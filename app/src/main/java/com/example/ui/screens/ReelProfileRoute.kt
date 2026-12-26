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

/** Only the server's explicit eligible service may be offered from a reel. */
internal fun reelBookingOffer(row: JSONObject, viewerId: Int): JSONObject? {
    val ownerId = row.positiveServerId("owner_id") ?: return null
    if (viewerId <= 0 || ownerId == viewerId || row.opt("locked") != false ||
        row.optBoolean("owner_only") || row.optInt("price_cents", -1) != 0) return null
    val offer = row.optJSONObject("booking_service") ?: return null
    return offer.takeIf {
        it.positiveServerId("id") != null && it.optString("title").isNotBlank() &&
            it.optString("category") in setOf("خدمة", "جلسة")
    }
}

internal fun exactReelBookingDetail(response: JSONObject, reelId: Int, serviceId: Int, ownerId: Int, viewerId: Int): JSONObject? {
    val items = response.optJSONArray("items") ?: return null
    if (items.length() != 1) return null
    val row = items.optJSONObject(0) ?: return null
    if (row.positiveServerId("id") != reelId || row.positiveServerId("owner_id") != ownerId) return null
    val detail = reelBookingOffer(row, viewerId) ?: return null
    return detail.takeIf {
        it.positiveServerId("id") == serviceId && it.positiveServerId("source_reel_id") == reelId &&
            it.positiveServerId("owner_id") == ownerId && it.optLong("price_cents", -1L) > 0 &&
            it.optInt("duration_minutes", 0) in 1..1440
    }
}
