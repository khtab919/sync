package com.example.ui.screens

import org.json.JSONObject

/** Search only the authorized, loaded conversation summaries and visible public identity. */
internal fun conversationMatches(row: JSONObject, query: String): Boolean {
    val term = query.trim()
    if(term.isEmpty()) return true
    val name = row.publicAccountName()
    val digits = term.map { ch -> ch.digitToIntOrNull()?.toString() ?: ch.toString() }.joinToString("")
    val publicId = publicAccountId(row.optString("public_id"))
    return name.contains(term, ignoreCase = true) ||
        (publicId.isNotBlank() && publicId.contains(digits))
}

/** Match the exact server-confirmed conversation peer, not its public account number. */
internal fun confirmedConversationPeer(row:JSONObject?, peerId:Int, viewerId:Int): Int? =
    row?.positiveServerId("id")?.takeIf { it==peerId && it!=viewerId && viewerId>0 }
