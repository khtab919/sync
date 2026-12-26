package com.example.ui.screens

import org.json.JSONArray
import org.json.JSONObject

/** The list and unread counter are one server snapshot. Never guess an empty inbox. */
internal data class NotificationPage(val items:List<JSONObject>,val unread:Int,val cursor:String)

internal fun strictNonnegativeCount(value:Any?):Int? {
    val count=when(value){is Int->value.toLong();is Long->value;else->return null}
    return if(count in 0L..Int.MAX_VALUE.toLong())count.toInt() else null
}

internal fun JSONObject.notificationRowId():Long? {
    val id=when(val raw=opt("id")){is Int->raw.toLong();is Long->raw;else->return null}
    return id.takeIf{it>0L}
}

internal fun notificationPage(response:JSONObject):NotificationPage? {
    val unread=response.notificationUnreadCount() ?: return null
    val array=response.optJSONArray("items") ?: return null
    if(array.length()>100)return null
    val result=mutableListOf<JSONObject>()
    val ids=mutableSetOf<Long>()
    for(i in 0 until array.length()) {
        val row=array.optJSONObject(i) ?: return null
        val id=row.notificationRowId() ?: return null
        if(!ids.add(id) || !row.has("read_at") ||
            (!row.isNull("read_at") && (row.opt("read_at") !is String || row.optString("read_at").isBlank())) ||
            listOf("kind","title","body","reference","created_at").any{row.opt(it) !is String})return null
        result.add(row)
    }
    val cursor=when(val raw=response.opt("next_cursor")){
        null,JSONObject.NULL -> ""
        is String -> raw.takeIf{it.isEmpty() || it.matches(Regex("[1-9][0-9]{0,18}")) && it.toLongOrNull()!=null} ?: return null
        else -> return null
    }
    return NotificationPage(result,unread,cursor)
}

internal fun notificationTimestampLabel(row:JSONObject):String = runCatching {
    val instant=java.time.OffsetDateTime.parse(row.optString("created_at")).toInstant()
    java.time.format.DateTimeFormatter.ofPattern("d MMM · HH:mm",java.util.Locale("ar"))
        .withZone(java.time.ZoneId.systemDefault()).format(instant)
}.getOrDefault("")

/** Captured once per navigation entry; retries reuse the exact same payload. */
internal data class NotificationOpeningReadPlan(
    val payload: JSONObject?,
    val count: Int,
    val warning: String? = null
)

internal fun notificationOpeningReadPlan(response: JSONObject): NotificationOpeningReadPlan {
    val malformed=NotificationOpeningReadPlan(null,0,"تعذّر الحصول على حالة الإشعارات. افتح القائمة مجددًا.")
    val page=notificationPage(response) ?: return malformed
    val state = response.opt("read_snapshot_state")
    if (response.has("read_snapshot_state") || response.has("read_snapshot_token")) {
        if (state == "too_many") return NotificationOpeningReadPlan(null, 0,
            "الإشعارات كثيرة جدًا للتعليم دفعة واحدة. يمكنك تعليمها من القائمة.")
        val token = response.opt("read_snapshot_token") as? String ?: return malformed
        val count = strictNonnegativeCount(response.opt("read_snapshot_count")) ?: return malformed
        if (state != "ready" || token.isBlank() || token.length > 250000 || count !in 0..10000)return malformed
        return NotificationOpeningReadPlan(
            if (count == 0) null else JSONObject().put("read_snapshot_token", token), count)
    }
    // Older servers only support explicit IDs. Mark precisely the displayed unread
    // membership, never fabricate all-read or silently include later alerts.
    val ids=page.items.filter{it.isNull("read_at")}.mapNotNull{it.notificationRowId()}
    val count = ids.size
    val warning = if (page.unread > count)
        "يدعم الخادم تعليم الإشعارات المعروضة فقط. ستبقى الإشعارات الأقدم غير مقروءة." else null
    return NotificationOpeningReadPlan(if (count > 0) JSONObject().put("ids", JSONArray().apply {
        ids.forEach { put(it) }
    }) else null, count, warning)
}

internal fun notificationReadAcknowledged(response: JSONObject, requestedCount: Int): Boolean {
    if (requestedCount !in 0..10000 || !response.has("read")) return false
    val count = strictNonnegativeCount(response.opt("read")) ?: return false
    return count <= requestedCount
}

internal fun JSONObject.notificationUnreadCount(): Int? = strictNonnegativeCount(opt("unread"))
