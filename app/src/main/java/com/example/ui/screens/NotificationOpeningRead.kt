package com.example.ui.screens

import org.json.JSONArray
import org.json.JSONObject

/** Captured once per navigation entry; retries reuse the exact same payload. */
internal data class NotificationOpeningReadPlan(
    val payload: JSONObject?,
    val count: Int,
    val warning: String? = null
)

internal fun notificationOpeningReadPlan(response: JSONObject): NotificationOpeningReadPlan {
    val state = response.optString("read_snapshot_state", "")
    if (response.has("read_snapshot_state") || response.has("read_snapshot_token")) {
        if (state == "too_many") return NotificationOpeningReadPlan(null, 0,
            "الإشعارات كثيرة جدًا للتعليم دفعة واحدة. يمكنك تعليمها من القائمة.")
        val token = response.optString("read_snapshot_token", "")
        val count = response.optInt("read_snapshot_count", -1)
        if (state != "ready" || token.isBlank() || token.length > 250000 || count !in 0..10000)
            return NotificationOpeningReadPlan(null, 0, "تعذّر الحصول على حالة الإشعارات. افتح القائمة مجددًا.")
        return NotificationOpeningReadPlan(
            if (count == 0) null else JSONObject().put("read_snapshot_token", token), count)
    }
    // Older servers only support explicit IDs. Mark the displayed unread
    // membership, never fabricate all-read or silently include later alerts.
    val ids = linkedSetOf<Long>()
    val items = response.optJSONArray("items") ?: JSONArray()
    for (i in 0 until items.length()) {
        val row = items.optJSONObject(i) ?: continue
        val id = row.optLong("id", -1L)
        if (id > 0 && row.has("read_at") && row.isNull("read_at") && ids.size < 100) ids.add(id)
    }
    val count = ids.size
    val warning = if ((response.notificationUnreadCount() ?: count) > count)
        "يدعم الخادم تعليم الإشعارات المعروضة فقط. ستبقى الإشعارات الأقدم غير مقروءة." else null
    return NotificationOpeningReadPlan(if (count > 0) JSONObject().put("ids", JSONArray().apply {
        ids.forEach { put(it) }
    }) else null, count, warning)
}

internal fun notificationReadAcknowledged(response: JSONObject, requestedCount: Int): Boolean {
    if (requestedCount !in 0..10000 || !response.has("read")) return false
    val raw = response.opt("read") as? Number ?: return false
    val count = raw.toLong()
    return count in 0L..requestedCount.toLong() && raw.toDouble() == count.toDouble()
}

internal fun JSONObject.notificationUnreadCount(): Int? {
    val raw = opt("unread") as? Number ?: return null
    val count = raw.toLong()
    return if (count in 0L..Int.MAX_VALUE.toLong() && raw.toDouble() == count.toDouble()) count.toInt() else null
}
