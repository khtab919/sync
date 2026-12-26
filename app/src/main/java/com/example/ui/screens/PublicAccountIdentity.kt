package com.example.ui.screens

import org.json.JSONObject

private val generatedAccountName = Regex("@?member_[0-9a-f]{16}", RegexOption.IGNORE_CASE)
private val publicIdPattern = Regex("[1-9][0-9]{4}")

internal fun publicAccountId(value: String): String = value.takeIf { publicIdPattern.matches(it) }.orEmpty()

// Only normalize Arabic/Eastern Arabic decimal digits in a user-entered ID.
// Names, arbitrary strings, login handles and server-provided identifiers are unchanged.
internal fun normalizeTypedPublicId(input: String): String = publicAccountId(input.trim().map { ch ->
    when(ch) {
        in '٠'..'٩' -> '0' + (ch - '٠')
        in '۰'..'۹' -> '0' + (ch - '۰')
        else -> ch
    }
}.joinToString(""))

internal fun publicAccountSearchTerm(input: String): String =
    input.trim().let { normalizeTypedPublicId(it).ifBlank { it } }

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

// Explicit wire marker avoids ambiguity with legacy handles; an old server will
// reject an invite-only room rather than invite a different account.
internal fun publicInviteIdentifiers(input: String): List<String> {
    val values = input.split(',', '،').map { it.trim() }.filter { it.isNotEmpty() }
    require(values.size <= 100) { "invalid_invitations" }
    val ids = values.map { value ->
        val ascii = value.map { it.digitToIntOrNull()?.toString() ?: it.toString() }.joinToString("")
        require(publicAccountId(ascii).isNotEmpty()) { "unknown_invited_user" }
        "public:$ascii"
    }
    return ids.distinct()
}
