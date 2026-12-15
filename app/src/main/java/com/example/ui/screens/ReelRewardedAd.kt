package com.example.ui.screens

import android.app.Activity
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import java.util.UUID
import kotlin.coroutines.resume

@Composable
internal fun ReelRewardedAd(
    api: LayaliApi, accountId: Int, unit: String?, permitted: Boolean,
    modifier: Modifier = Modifier,
) {
    val activity = LocalContext.current.admobActivity() ?: return
    val scope = rememberCoroutineScope()
    val latestConsent by rememberUpdatedState(permitted)
    var busy by remember(accountId) { mutableStateOf(false) }
    var confirm by remember(accountId) { mutableStateOf(false) }
    var message by remember(accountId) { mutableStateOf("") }
    if (unit == null || accountId <= 0 || !permitted) return
    val sample = unit == ADMOB_TEST_REWARDED
    TextButton(onClick = { confirm = true }, enabled = !busy, modifier = modifier) {
        Text(if (busy) "جارٍ التحميل…" else if (sample) "إعلان تجريبي" else "شاهد إعلانًا واربح نقطة")
    }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("مشاهدة إعلان اختياري") },
        text = { Text(if (sample) "هذا اختبار فقط ولا يضيف نقاطًا."
            else "بعد إكمال الإعلان والتحقّق منه، تحصل على نقطة ترويجية بحسابك. لا يمكن سحبها أو تحويلها أو إهداؤها. يمكنك متابعة الريلز بدون المشاهدة.") },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("ليس الآن") } },
        confirmButton = {
            TextButton(onClick = {
                confirm = false
                if (busy) return@TextButton
                busy = true
                scope.launch {
                    try {
                        val ad = withTimeoutOrNull(15_000) { loadRewarded(activity, unit) }
                        if (ad == null || activity.isFinishing || activity.isDestroyed || !latestConsent) {
                            message = "الإعلان غير متاح الآن."
                            return@launch
                        }
                        val attempt = if (sample) null else api.request("/api/ads/rewarded/attempt", "POST", JSONObject())
                            .optString("attempt").let { UUID.fromString(it).toString() }
                        if (!latestConsent || activity.isFinishing || activity.isDestroyed) return@launch
                        if (attempt != null) ad.setServerSideVerificationOptions(
                            ServerSideVerificationOptions.Builder().setCustomData(attempt).build()
                        )
                        if (withTimeoutOrNull(180_000) { showRewarded(activity, ad) } != true) {
                            message = "ما اكتملت مشاهدة الإعلان."
                            return@launch
                        }
                        if (attempt == null) {
                            message = "تمت مشاهدة إعلان الاختبار. ما أُضيفت نقاط."
                            return@launch
                        }
                        repeat(5) { pass ->
                            if (pass > 0) delay(2_000)
                            if (api.request("/api/ads/rewarded/status?attempt=$attempt").optBoolean("confirmed")) {
                                message = "أُضيفت نقطة ترويجية إلى رصيدك."
                                return@launch
                            }
                        }
                        message = "المكافأة قيد التحقق. ما تحتاج تعيد مشاهدة الإعلان."
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        message = "تعذّر عرض الإعلان أو التحقق من المكافأة الآن."
                    } finally {
                        busy = false
                    }
                }
            }) { Text("شاهد الإعلان") }
        },
    )
    if (message.isNotEmpty()) AlertDialog(
        onDismissRequest = { message = "" },
        title = { Text("إعلان الريلز") }, text = { Text(message) },
        confirmButton = { TextButton(onClick = { message = "" }) { Text("تم") } },
    )
}

private suspend fun loadRewarded(activity: Activity, unit: String): RewardedAd? =
    suspendCancellableCoroutine { continuation ->
        MobileAds.initialize(activity.applicationContext) {
            activity.runOnUiThread {
                if (!continuation.isActive || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                RewardedAd.load(activity, unit, AdRequest.Builder().build(), object : RewardedAdLoadCallback() {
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

private suspend fun showRewarded(activity: Activity, ad: RewardedAd): Boolean =
    suspendCancellableCoroutine { continuation ->
        var completed = false
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                ad.fullScreenContentCallback = null
                if (continuation.isActive) continuation.resume(completed)
            }
            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                ad.fullScreenContentCallback = null
                if (continuation.isActive) continuation.resume(false)
            }
        }
        if (activity.isFinishing || activity.isDestroyed) continuation.resume(false)
        else ad.show(activity) { completed = true }
    }
