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
