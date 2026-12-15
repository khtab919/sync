package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.BuildConfig
import com.example.R
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.nativead.MediaView
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdOptions
import com.google.android.gms.ads.nativead.NativeAdView
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.URI
import kotlin.coroutines.resume

private val productionHosts = setOf(
    "relaxia-mobile-production.up.railway.app", "relaxia-api-production.up.railway.app"
)

internal fun selectedAdUnit(config: JSONObject?, real: String, test: String): String? {
    val host = runCatching { URI(BuildConfig.LAYALI_API_URL).host?.lowercase() }.getOrNull() ?: return null
    return confirmedAdUnit(
        config?.optBoolean("enabled") == true, config?.optString("ad_unit_id").orEmpty(),
        real, test, BuildConfig.DEBUG, BuildConfig.RELAXIA_ADMOB_QA, host in productionHosts
    )
}

internal tailrec fun Context.admobActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> if (baseContext == this) null else baseContext.admobActivity()
    else -> null
}

internal class ReelAdConsent {
    var permitted by mutableStateOf(false)
    var needsOptions by mutableStateOf(false)
    var prompting by mutableStateOf(false)
    var started = false
        private set
    var ready by mutableStateOf(false)

    fun update(activity: Activity) {
        if (started) return
        started = true
        val info = UserMessagingPlatform.getConsentInformation(activity)
        info.requestConsentInfoUpdate(activity, ConsentRequestParameters.Builder().build(), {
            if (!activity.isFinishing && !activity.isDestroyed) {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { error ->
                    needsOptions = info.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
                    permitted = error == null && info.canRequestAds()
                    ready = true
                }
            }
        }, {
            permitted = false
            ready = true
        })
    }

    fun edit(activity: Activity) {
        if (prompting || activity.isFinishing || activity.isDestroyed) return
        val info = UserMessagingPlatform.getConsentInformation(activity)
        prompting = true
        permitted = false
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { error ->
            needsOptions = info.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
            permitted = error == null && info.canRequestAds()
            prompting = false
        }
    }
}

@Composable
internal fun rememberReelAdConsent(requested: Boolean): ReelAdConsent {
    val activity = LocalContext.current.admobActivity()
    val consent = remember(activity) { ReelAdConsent() }
    LaunchedEffect(activity, requested) {
        if (requested && !consent.ready && activity != null) consent.update(activity)
    }
    return consent
}

@Composable
internal fun ReelAdPrivacy(consent: ReelAdConsent, modifier: Modifier = Modifier) {
    val activity = LocalContext.current.admobActivity() ?: return
    if (consent.needsOptions) {
        TextButton(onClick = { consent.edit(activity) }, enabled = !consent.prompting, modifier = modifier) {
            Text("خصوصية الإعلانات")
        }
    }
}

internal class ReelNativeAdState {
    var ad by mutableStateOf<NativeAd?>(null)
        private set
    var after by mutableIntStateOf(0)
        private set
    var lastAttempted by mutableIntStateOf(0)
    var privacyGeneration by mutableIntStateOf(0)
    
    fun show(ad: NativeAd, after: Int) {
        this.ad?.destroy()
        this.after = after
        this.ad = ad
    }
    fun clear() {
        ad?.destroy()
        ad = null
    }
}

@Composable
internal fun rememberReelNativeState(unit: String?, accountId: Int): ReelNativeAdState {
    val state = remember(unit, accountId) { ReelNativeAdState() }
    DisposableEffect(state) { onDispose { state.clear() } }
    return state
}

@Composable
internal fun MaintainReelNativeAd(
    state: ReelNativeAdState,
    unit: String?,
    organicIndex: Int,
    count: Int,
    permitted: Boolean,
    foreground: Boolean,
) {
    val activity = LocalContext.current.admobActivity()
    val latestIndex by rememberUpdatedState(organicIndex)
    val latestCount by rememberUpdatedState(count)
    val latestAllowed by rememberUpdatedState(permitted)
    val effective = permitted && foreground && unit != null && activity != null
    val boundary = nearbyReelAdBoundary(organicIndex, count, state.lastAttempted)
    LaunchedEffect(permitted) {
        if (!permitted) {
            state.clear()
            state.privacyGeneration++
        }
    }
    LaunchedEffect(organicIndex, count, state.ad) {
        if (state.ad != null && (organicIndex > state.after || state.after >= count)) state.clear()
    }
    // The active effect is not keyed to the lastAttempted state that it updates.
    val latestBoundary by rememberUpdatedState(boundary)
    val window = if (organicIndex >= 0) (organicIndex + 2) / 6 else -1
    LaunchedEffect(window, effective, state.ad != null, state.privacyGeneration, count >= window * 6 + 1) {
        val target = latestBoundary ?: return@LaunchedEffect
        if (!effective || state.ad != null || unit == null || activity == null) return@LaunchedEffect
        state.lastAttempted = target
        val loaded = withTimeoutOrNull(9_000) { loadReelNative(activity, unit) } ?: return@LaunchedEffect
        if (latestAllowed && !activity.isFinishing && !activity.isDestroyed &&
            latestIndex in (target - 3) until target && target < latestCount
        ) state.show(loaded, target) else loaded.destroy()
    }
}

private suspend fun loadReelNative(activity: Activity, unit: String): NativeAd? =
    suspendCancellableCoroutine { continuation ->
        MobileAds.initialize(activity.applicationContext) {
            activity.runOnUiThread {
                if (!continuation.isActive || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                AdLoader.Builder(activity, unit)
                    .forNativeAd { if (continuation.isActive) continuation.resume(it) else it.destroy() }
                    .withNativeAdOptions(NativeAdOptions.Builder()
                        .setAdChoicesPlacement(NativeAdOptions.ADCHOICES_TOP_RIGHT).build())
                    .withAdListener(object : AdListener() {
                        override fun onAdFailedToLoad(error: LoadAdError) {
                            if (continuation.isActive) continuation.resume(null)
                        }
                    }).build().loadAd(AdRequest.Builder().build())
            }
        }
    }

@Composable
internal fun ReelNativeAdPage(ad: NativeAd) {
    Box(Modifier.fillMaxSize().padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
        key(ad) {
            AndroidView(
                factory = { context ->
                    val view = LayoutInflater.from(context).inflate(R.layout.reel_native_ad, null) as NativeAdView
                    view.headlineView = view.findViewById<TextView>(R.id.reel_ad_headline).apply { text = ad.headline }
                    view.bodyView = view.findViewById<TextView>(R.id.reel_ad_body).apply {
                        text = ad.body
                        visibility = if (ad.body.isNullOrBlank()) View.GONE else View.VISIBLE
                    }
                    view.callToActionView = view.findViewById<Button>(R.id.reel_ad_cta).apply {
                        text = ad.callToAction
                        visibility = if (ad.callToAction.isNullOrBlank()) View.GONE else View.VISIBLE
                    }
                    view.mediaView = view.findViewById<MediaView>(R.id.reel_ad_media).apply {
                        ad.mediaContent?.let { setMediaContent(it) }
                    }
                    view.setNativeAd(ad)
                    view
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
