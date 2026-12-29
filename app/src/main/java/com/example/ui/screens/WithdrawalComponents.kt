package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.math.BigDecimal

// Mirrors the existing backend integer amount validation. No fee or exchange rate is inferred.
// A new server capability is authoritative. Missing field alone means legacy
// server; malformed explicit values never grant eligibility.
internal fun walletWithdrawalEligible(wallet:JSONObject, legacyPublishingAllowed:Boolean):Boolean =
    if(wallet.has("withdrawal_eligible"))wallet.opt("withdrawal_eligible") == true else legacyPublishingAllowed

internal fun walletWithdrawableCoins(wallet:JSONObject):Long? = when(val raw=wallet.opt("withdrawable_coins")) {
    is Int -> raw.toLong().takeIf { it>=0L }
    is Long -> raw.takeIf { it>=0L }
    else -> null
}

internal const val MAX_WITHDRAWAL_CENTS = 1_000_000
internal fun withdrawalUsdt(cents: Long): String = BigDecimal.valueOf(cents, 2).toPlainString() + " USDT"
internal fun withdrawalAmountCents(value: String): Int? {
    val normalized = value.trim().map { c ->
        when {
            c == '٫' -> '.'
            c.isDigit() -> ('0'.code + Character.digit(c, 10)).toChar()
            else -> c
        }
    }.joinToString("")
    if (normalized.length > 32 || !normalized.matches(Regex("[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+"))) return null
    return runCatching {
        normalized.toBigDecimal().multiply(BigDecimal(100)).intValueExact()
            .takeIf { it in 1..MAX_WITHDRAWAL_CENTS }
    }.getOrNull()
}

internal fun withdrawalNetworkLabel(network: String) = when (network) {
    "usdttrc20" -> "Tron · TRC20"
    "usdtbsc" -> "BNB · BEP20"
    else -> "شبكة غير محددة"
}

internal fun withdrawalAddressValid(network: String, destination: String) = when (network) {
    "usdttrc20" -> destination.matches(Regex("T[1-9A-HJ-NP-Za-km-z]{33}"))
    "usdtbsc" -> destination.matches(Regex("0x[a-fA-F0-9]{40}"))
    else -> false
}

internal fun withdrawalStatusLabel(status: String) = when (status) {
    "pending" -> "قيد مراجعة الإدارة"
    "approved" -> "وافقت الإدارة · بانتظار التحويل"
    "dispatching" -> "جارٍ تجهيز التحويل"
    "dispatch_review", "verification_required", "provider_review" -> "بانتظار تحقق مزود التحويل"
    "processing" -> "التحويل قيد التنفيذ"
    "paid" -> "اكتمل السحب"
    "rejected" -> "مرفوض · فُكّ الحجز"
    else -> "حالة تحتاج تحديثًا"
}

internal data class WithdrawalDraft(val cents: Int, val network: String, val address: String)

@Composable
internal fun WithdrawalForm(
    withdrawable: Long?, balanceReady: Boolean, eligible: Boolean,
    amount: String, onAmountChange: (String) -> Unit,
    network: String, onNetworkChange: (String) -> Unit,
    address: String, onAddressChange: (String) -> Unit,
    busy: Boolean, retryBalance: () -> Unit,
    onSubmit: (WithdrawalDraft) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val maxCents = withdrawable?.coerceAtMost(MAX_WITHDRAWAL_CENTS.toLong())
    val parsed = withdrawalAmountCents(amount)
    val validAmount = parsed != null && maxCents != null && parsed.toLong() <= maxCents
    val validAddress = withdrawalAddressValid(network, address)
    val ready = !busy && balanceReady && eligible && validAmount && validAddress
    val draft = if (parsed != null && validAddress) WithdrawalDraft(parsed, network, address) else null
    var review by remember { mutableStateOf<WithdrawalDraft?>(null) }

    ReferenceCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.AccountBalanceWallet, null, tint = colors.primary, modifier = Modifier.size(28.dp))
                Column(Modifier.weight(1f)) {
                    Text(uiText(com.example.R.string.ui_withdraw_earnings), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text("USDT", style = MaterialTheme.typography.labelMedium, color = colors.primary)
                }
            }
            Surface(shape = MaterialTheme.shapes.medium, color = colors.primaryContainer) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(uiText(com.example.R.string.ui_withdrawable_earnings), style = MaterialTheme.typography.labelLarge)
                    Text(withdrawable?.let { java.text.NumberFormat.getIntegerInstance(java.util.Locale.US).format(it)+" كوين" } ?: "غير متاح الآن",
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                        color = colors.onPrimaryContainer,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    if (withdrawable != null) Text("ما يعادل ${withdrawalUsdt(withdrawable)}",
                        style = MaterialTheme.typography.bodyMedium, color = colors.onPrimaryContainer)
                    Text(uiText(com.example.R.string.ui_withdraw_rules),
                        style = MaterialTheme.typography.bodySmall, color = colors.onPrimaryContainer)
                }
            }
            if (!balanceReady) {
                Text(uiText(com.example.R.string.ui_withdraw_balance_refresh), color = colors.onSurfaceVariant)
                TextButton(onClick = retryBalance, enabled = !busy) { Text(uiText(com.example.R.string.ui_balance_update)) }
            } else if (!eligible) {
                Text(uiText(com.example.R.string.ui_withdraw_disabled), color = colors.onSurfaceVariant)
            }
            Text(uiText(com.example.R.string.ui_transfer_network), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            BoxWithConstraints(Modifier.fillMaxWidth()){
                val inline=maxWidth>=244.dp&&LocalDensity.current.fontScale<1.25f
                if(inline) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)){
                    listOf("usdttrc20","usdtbsc").forEach{id->
                        FilterChip(selected=network==id,onClick={if(id!=network)onNetworkChange(id)},
                            enabled=!busy,label={Text(withdrawalNetworkLabel(id),maxLines=1)},modifier=Modifier.weight(1f))
                    }
                }else Column(verticalArrangement=Arrangement.spacedBy(2.dp)){
                    listOf("usdttrc20","usdtbsc").forEach{id->
                        FilterChip(selected=network==id,onClick={if(id!=network)onNetworkChange(id)},
                            enabled=!busy,label={Text(withdrawalNetworkLabel(id))},modifier=Modifier.fillMaxWidth())
                    }
                }
            }
            Text(uiText(com.example.R.string.ui_transfer_amount), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = amount, onValueChange = onAmountChange, enabled = !busy,
                modifier = Modifier.fillMaxWidth(), label = { Text(uiText(com.example.R.string.ui_amount_usdt)) }, singleLine = true,
                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                isError = amount.isNotBlank() && !validAmount,
                supportingText = {
                    Text(when {
                        maxCents == null -> "الحد المتاح يظهر بعد تحديث الرصيد."
                        maxCents < 1 -> "لا توجد أرباح متاحة للسحب حاليًا."
                        amount.isNotBlank() && !validAmount -> "أدخل مبلغًا بين 0.01 و${withdrawalUsdt(maxCents)}."
                        else -> "الحد الأدنى 0.01 USDT · الحد المتاح ${withdrawalUsdt(maxCents)}."
                    })
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                shape = MaterialTheme.shapes.small
            )
            Text(uiText(com.example.R.string.ui_transfer_wallet), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = address, onValueChange = onAddressChange, enabled = !busy,
                modifier = Modifier.fillMaxWidth(), label = { Text(uiText(com.example.R.string.ui_recipient_address)) },
                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                isError = address.isNotBlank() && !validAddress, maxLines = 3,
                supportingText = {
                    Text(if (address.isNotBlank() && !validAddress) uiText(com.example.R.string.ui_withdraw_address_error)
                    else if (network == "usdttrc20") "عنوان Tron يبدأ بالحرف T."
                    else "عنوان BNB يبدأ بـ 0x.")
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                shape = MaterialTheme.shapes.small
            )
            Surface(shape = MaterialTheme.shapes.medium, color = colors.surfaceContainerLow) {
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Info, null, tint = colors.primary, modifier = Modifier.size(20.dp))
                    Text(uiText(com.example.R.string.ui_withdraw_explain),
                        Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            Button(
                onClick = { review = draft }, enabled = ready,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = MaterialTheme.shapes.medium
            ) { Text(if (busy) uiText(com.example.R.string.ui_withdraw_submitting) else "مراجعة طلب السحب") }
        }
    }

    review?.let { snapshot ->
        AlertDialog(
            onDismissRequest = { review = null },
            title = { Text(uiText(com.example.R.string.ui_withdraw_confirm)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(withdrawalUsdt(snapshot.cents.toLong()), style = MaterialTheme.typography.titleLarge)
                    Text(withdrawalNetworkLabel(snapshot.network), fontWeight = FontWeight.SemiBold)
                    Text(uiText(com.example.R.string.ui_recipient_address), style = MaterialTheme.typography.labelLarge)
                    Text(snapshot.address, style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr))
                    Text(uiText(com.example.R.string.ui_withdraw_confirm_explain),
                        style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    review = null
                    if (ready && draft == snapshot) onSubmit(snapshot)
                }, enabled = ready && draft == snapshot) { Text(uiText(com.example.R.string.ui_confirm_send_request)) }
            },
            dismissButton = { TextButton(onClick = { review = null }) { Text(uiText(com.example.R.string.ui_edit)) } }
        )
    }
}

@Composable
internal fun WithdrawalHistoryCard(row: JSONObject) {
    val status = row.optString("status")
    val colors = MaterialTheme.colorScheme
    val container = when (status) {
        "paid" -> colors.primaryContainer
        "rejected" -> colors.errorContainer
        else -> colors.surfaceContainerLow
    }
    val foreground = when (status) {
        "paid" -> colors.onPrimaryContainer
        "rejected" -> colors.onErrorContainer
        else -> colors.onSurface
    }
    ReferenceCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val cents = row.optLong("amount_cents", -1)
            Text(if (cents >= 0) withdrawalUsdt(cents) else uiText(com.example.R.string.ui_amount_unavailable),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(withdrawalNetworkLabel(row.optString("network")), style = MaterialTheme.typography.bodySmall)
            Surface(shape = MaterialTheme.shapes.medium, color = container) {
                Text(localizedAppNotice(withdrawalStatusLabel(status)), Modifier.padding(horizontal=10.dp,vertical=7.dp), color = foreground,
                    style = MaterialTheme.typography.labelLarge,fontWeight=FontWeight.SemiBold)
            }
            val address = row.optString("destination").takeUnless { it == "null" }.orEmpty()
            if (address.isNotBlank()) Text(address, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr))
            val reference = row.optString("payout_reference").takeUnless { it == "null" }.orEmpty()
            if (reference.isNotBlank()) {
                Text(uiText(com.example.R.string.ui_transfer_reference), style = MaterialTheme.typography.labelMedium)
                Text(reference, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr))
            }
        }
    }
}
