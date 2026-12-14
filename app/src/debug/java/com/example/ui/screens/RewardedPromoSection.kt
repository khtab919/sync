package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.api.LayaliApi
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.gms.ads.rewarded.ServerSideVerificationOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.URI
import java.util.UUID
import kotlin.coroutines.resume

private const val testRewardedUnit = "ca-app-pub-3940256099942544/5224354917"

@Composable
internal fun RewardedPromoSection(api: LayaliApi, accountId: Int) {
    // Only an explicit QA build against a non-production backend may request sample ads.
    if (!BuildConfig.RELAXIA_REWARDED_QA || accountId <= 0 ||
        runCatching { URI(BuildConfig.LAYALI_API_URL).host }.getOrNull()
            ?.lowercase()?.let { !it.startsWith("relaxia-mobile-production") && !it.startsWith("relaxia-api-production") } != true
    ) return
    val activity = LocalContext.current.activity() ?: return
    val scope = rememberCoroutineScope()
    var amount by remember(accountId) { mutableIntStateOf(0) }
    var balance by remember(accountId) { mutableIntStateOf(-1) }
    var busy by remember(accountId) { mutableStateOf(false) }
    var confirm by remember(accountId) { mutableStateOf(false) }
    var message by remember(accountId) { mutableStateOf("") }

    suspend fun readBalance(): Int = api.request("/api/ads/rewarded/status").optInt("promo_coins", -1)

    LaunchedEffect(api, accountId) {
        try {
            val config = api.request("/api/ads/placements").optJSONObject("rewarded") ?: return@LaunchedEffect
            if (!config.optBoolean("enabled") || config.optString("item") != "promo_coins" ||
                config.optString("ad_unit_id") != testRewardedUnit || config.optInt("amount") !in 1..1000
            ) return@LaunchedEffect
            balance = readBalance()
            if (balance >= 0) amount = config.optInt("amount")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            amount = 0
        }
    }

    if (amount <= 0) return
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("كوينز إعلانية · اختبار")
            Text("رصيدك الإعلاني: $balance. لا تُسحب ولا تُهدى.")
            Button(enabled = !busy, onClick = { confirm = true }) {
                Text("شاهد إعلانًا تجريبيًا مقابل $amount كوينز إعلانية")
            }
            if (message.isNotEmpty()) Text(message)
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("مشاهدة إعلان اختياري") },
        text = { Text("أكمل الإعلان لتحصل بعد التحقق على $amount كوينز إعلانية. لا يمكن سحبها أو إهداؤها. يمكنك المتابعة بدون المشاهدة.") },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("ليس الآن") } },
        confirmButton = {
            TextButton(onClick = {
                confirm = false
                if (busy) return@TextButton
                busy = true
                message = ""
                scope.launch {
                    try {
                        val before = readBalance()
                        if (before < 0) error("invalid balance")
                        balance = before
                        val ad = withTimeoutOrNull(18_000) { loadSampleReward(activity) }
                        if (ad == null || activity.isFinishing || activity.isDestroyed) {
                            message = "الإعلان غير متاح الآن. حاول لاحقًا."
                            return@launch
                        }
                        val attempt = api.request("/api/ads/rewarded/attempt", "POST", JSONObject())
                            .optString("attempt").let { UUID.fromString(it).toString() }
                        ad.setServerSideVerificationOptions(ServerSideVerificationOptions.Builder().setCustomData(attempt).build())
                        val dismissed = withTimeoutOrNull(180_000) { showSampleReward(activity, ad) } ?: false
                        if (!dismissed) {
                            message = "تعذّر عرض الإعلان."
                            return@launch
                        }
                        message = "جارٍ التحقق من الرصيد."
                        repeat(5) { pass ->
                            if (pass > 0) delay(2_000)
                            val current = readBalance()
                            if (current >= 0) balance = current
                            if (balance > before) {
                                message = "تم تحديث رصيد الكوينز الإعلانية."
                                return@launch
                            }
                        }
                        message = "لم يؤكد الخادم مكافأة بعد."
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        message = "تعذّر التحقق من المكافأة."
                    } finally {
                        busy = false
                    }
                }
            }) { Text("شاهد الإعلان") }
        },
    )
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> if (baseContext == this) null else baseContext.activity()
    else -> null
}

private suspend fun loadSampleReward(activity: Activity): RewardedAd? =
    suspendCancellableCoroutine { continuation ->
        MobileAds.initialize(activity.applicationContext) {
            activity.runOnUiThread {
                if (!continuation.isActive) return@runOnUiThread
                RewardedAd.load(activity, testRewardedUnit, AdRequest.Builder().build(), object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(ad: RewardedAd) {
                        if (continuation.isActive) continuation.resume(ad)
                    }
                    override fun onAdFailedToLoad(error: LoadAdError) {
                        if (continuation.isActive) continuation.resume(null)
                    }
                })
            }
        }
    }

private suspend fun showSampleReward(activity: Activity, ad: RewardedAd): Boolean =
    suspendCancellableCoroutine { continuation ->
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                if (continuation.isActive) continuation.resume(true)
            }
            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                if (continuation.isActive) continuation.resume(false)
            }
        }
        if (activity.isFinishing || activity.isDestroyed) continuation.resume(false)
        else ad.show(activity) { /* Only verified server callbacks may award anything. */ }
    }
