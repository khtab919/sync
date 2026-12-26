package com.example.ui.screens

import org.json.JSONObject

private val generatedAccountName = Regex("@?member_[0-9a-f]{16}", RegexOption.IGNORE_CASE)
private val publicIdPattern = Regex("[1-9][0-9]{4}")

internal fun publicAccountId(value: String): String = value.takeIf { publicIdPattern.matches(it) }.orEmpty()

internal fun publicAccountName(name: String, publicId: String = ""): String {
    val cleaned = name.trim()
    if (cleaned.isNotEmpty() && cleaned != "null" && !cleaned.startsWith("@") &&
        !generatedAccountName.containsMatchIn(cleaned)) return cleaned
    val id = publicAccountId(publicId)
    return if (id.isNotEmpty()) "ID: $id" else "مستخدم Relaxia"
}

internal fun JSONObject.publicAccountName(field: String = "display_name"): String {
    val idKey = when (field) {
        "owner_name" -> "owner_public_id"
        "caller_name" -> "caller_public_id"
        "callee_name" -> "callee_public_id"
        "sender_name" -> "sender_public_id"
        "recipient_name" -> "recipient_public_id"
        "buyer_name" -> "buyer_public_id"
        else -> "public_id"
    }
    return publicAccountName(optString(field), optString(idKey))
}
