package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceError
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebSettings
import android.webkit.RenderProcessGoneDetail
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ima.ImaAdsLoader
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import org.json.JSONObject

internal const val EXO_HOME_ZONE = 6154398
internal const val EXO_REELS_ZONE = 6154400
internal const val EXO_VAST_TAG = "https://s.magsrv.com/v1/vast.php?idzone=6154400&ex-av=2"
internal const val EXO_CONSENT_VERSION = "exoclick-2026-12-29-v1"
internal data class ExoClickPolicy(val enabled: Boolean = false, val every: Int = 6, val minimum: Int = 20,
    val cooldownMs: Long = 120000, val eligible: Boolean = false, val consent: Boolean? = null)
internal fun exoPolicy(json: JSONObject?): ExoClickPolicy {
    if (json?.optString("provider") != "exoclick" || json.opt("age_verified") != false ||
        json.optString("age_status") != "not_verified" || json.optString("policy_version") != EXO_CONSENT_VERSION) return ExoClickPolicy()
    val eligible=json.opt("eligible")==true
    val consent=json.opt("consent") as? Boolean
    val enabled=eligible && consent==true && json.opt("enabled")==true &&
        json.optInt("home_zone")==EXO_HOME_ZONE && json.optInt("reels_zone")==EXO_REELS_ZONE
    return ExoClickPolicy(enabled, json.optInt("reels_every",6).coerceIn(6,30),
        json.optInt("reels_minimum",20).coerceAtLeast(20),
        json.optLong("reels_cooldown_seconds",120).coerceIn(120,3600)*1000, eligible, consent)
}
internal class ExoClickSession {
    private val attempted = mutableSetOf<Int>()
    private var last = Long.MIN_VALUE
    var homeAttempted = false
        private set
    fun takeHome(): Boolean { if (homeAttempted) return false; homeAttempted=true; return true }
    fun takeReel(id: Int, now: Long, cooldownMs: Long): Boolean {
        if(id <= 0 || id in attempted || (last != Long.MIN_VALUE && now-last < cooldownMs)) return false
        attempted.add(id); last=now; return true
    }
}
internal fun exoEligibleReel(row: JSONObject): Boolean = row.positiveServerId("id") != null &&
    row.opt("locked") == false && !row.optBoolean("owner_only") && row.optInt("price_cents",-1) == 0 &&
    secureSponsorUrl(row.optString("video_url")) != null

// Documented ExoClick TCF transport. Actual network requests are gated independently
// until the provider's native/VAST acceptance is proven on a device.
// https://docs.exoclick.com/exoclick-docs/iab-tcf
// https://docs.exoclick.com/api/ad-placement-api/ad-plac-request
internal const val EXO_NATIVE_PLACEMENT_ENDPOINT = "https://s.magsrv.com/v1/api.php"
internal fun exoNativePlacementPayload(tcString: String?, userAgent: String): JSONObject? {
    val tc=tcString ?: return null
    if(tc.length !in 10..16000 || !tc.matches(Regex("[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)+"))) return null
    if(userAgent.isBlank() || userAgent.length>512 || userAgent.any{it=='\r'||it=='\n'}) return null
    return JSONObject().put("user",JSONObject()
        .put("ua",userAgent)
        .put("window_orientation","portrait")
        .put("gdpr",JSONObject().put("gdpr",1).put("consent",tc)))
        .put("zones",org.json.JSONArray().put(JSONObject()
            .put("id",EXO_HOME_ZONE)
            .put("block_ad_types","101")
            .put("custom_targeting",JSONObject().put("ex_av",2))))
}
internal fun exoVastConsentCandidate(tcString:String?): String? {
    val tc=tcString ?: return null
    if(tc.length !in 10..16000 || !tc.matches(Regex("[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)+"))) return null
    return EXO_VAST_TAG+"&gdpr=1&gdpr_consent="+tc
}

// Official ExoClick SFW signal. This container contains no application session,
// account ID, contact info or content URLs. No ad can load in fixture tests.
internal fun exoHomeHtml() = """<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"><meta name="referrer" content="no-referrer"></head>
<body style="margin:0;padding:0;overflow:hidden"><script async src="https://a.magsrv.com/ad-provider.js"></script>
<ins class="eas6a97888e20" data-zoneid="6154398" data-ex_av="2" data-block-ad-types="101"></ins>
<script>(AdProvider=window.AdProvider||[]).push({"serve":{}});</script></body></html>"""

@Composable
internal fun ExoClickPrivacyChoice(consented: Boolean?, eligible:Boolean, busy:Boolean, error:Boolean, onChoice: (Boolean) -> Unit, onManage: () -> Unit = {}) {
    val uri=LocalUriHandler.current
    Surface(Modifier.fillMaxWidth().padding(horizontal=12.dp, vertical=4.dp), color=MaterialTheme.colorScheme.surfaceVariant, shape=MaterialTheme.shapes.medium) {
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text("إعلانات ExoClick الخارجية", style=MaterialTheme.typography.titleSmall)
            Text("قد يستخدم ExoClick وشركاؤه معلومات الجهاز والاتصال وعناوين الشبكة وتقنيات التخزين لعرض الإعلانات وقياسها وتخصيصها. لا نرسل اسم حسابك أو تاريخ ميلادك. الموافقة اختيارية ويمكنك تغييرها في الخصوصية.")
            TextButton({uri.openUri("https://www.exoclick.com/privacy-policy/")}) { Text("سياسة خصوصية ExoClick") }
            TextButton({uri.openUri("https://www.exoclick.com/cookies-policy/")}) { Text("ملفات التخزين وملفات تعريف الارتباط") }
            if(!eligible) Text("الإعلانات غير متاحة لحسابك حاليًا.")
            if (consented==true) Text("الاختيار: السماح")
            if (consented==false) Text("الاختيار: الرفض")
            if(error) Text("تعذّر حفظ الاختيار. الإعلانات متوقفة؛ أعد المحاولة.",color=MaterialTheme.colorScheme.error)
            Row {
                TextButton({onChoice(true)},enabled=!busy && eligible && consented!=true) { Text("السماح") }
                TextButton({onChoice(false)},enabled=!busy && (consented!=false || error)) { Text("رفض / سحب الموافقة") }
            }
            TextButton(onManage, enabled=eligible && !busy) { Text("إدارة تفضيلات الإعلانات") }
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}
@Composable
internal fun ExoClickHomeAd() {
    var failed by remember { mutableStateOf(false) }
    var web by remember { mutableStateOf<WebView?>(null) }
    LaunchedEffect(web) {
        val current=web ?: return@LaunchedEffect
        delay(10000)
        current.evaluateJavascript("Boolean(document.querySelector('ins iframe, ins img, ins a'))") { result ->
            if (web===current && result!="true") failed=true
        }
    }
    if (failed) return
    Column(Modifier.fillMaxWidth().padding(horizontal=12.dp)) {
        Text("إعلان ممول", style=MaterialTheme.typography.labelMedium)
        AndroidView(factory={ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled=true
                settings.domStorageEnabled=false
                settings.allowFileAccess=false
                settings.allowContentAccess=false
                settings.javaScriptCanOpenWindowsAutomatically=false
                settings.setSupportMultipleWindows(false)
                settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
                settings.cacheMode=WebSettings.LOAD_NO_CACHE
                CookieManager.getInstance().setAcceptThirdPartyCookies(this,false)
                webViewClient=object:WebViewClient(){
                    override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean {
                        if (!request.isForMainFrame) return request.url.scheme!="https"
                        val target=secureSponsorUrl(request.url.toString())
                        if(request.hasGesture() && target!=null) runCatching{
                            ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(target)).addCategory(Intent.CATEGORY_BROWSABLE))
                        }
                        return true
                    }
                    override fun onReceivedError(view:WebView,request:WebResourceRequest,error:WebResourceError){ if(request.isForMainFrame) failed=true }
                    override fun onRenderProcessGone(view:WebView,detail:RenderProcessGoneDetail):Boolean { failed=true; return true }
                }
                web=this
                loadDataWithBaseURL(null,exoHomeHtml(),"text/html","UTF-8",null)
            }
        },modifier=Modifier.fillMaxWidth().height(245.dp),onReset=null,onRelease={view-> if(web===view) web=null;runCatching{view.stopLoading();view.destroy()} },update={})
    }
}

// IMA reporting is handled by the SDK only; no artificial impressions, clicks,
// or watched counts. The next real reel is the content item, never a dummy.
@OptIn(markerClass = [UnstableApi::class])
@Composable
internal fun ExoClickReelAd(contentUrl: String, onEnd: ()->Unit) {
    val end by rememberUpdatedState(onEnd)
    var started by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    val finish = { if(!finished){finished=true;end()} }
    LaunchedEffect(Unit) { delay(10000); if(!started) finish() }
    LaunchedEffect(Unit) { delay(45000); finish() }
    if(finished) return
    val handles = remember { arrayOfNulls<Any>(2) }
    DisposableEffect(Unit) {
        onDispose {
            (handles[0] as? ExoPlayer)?.release()
            (handles[1] as? ImaAdsLoader)?.let { it.setPlayer(null);it.release() }
            handles.fill(null)
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory={ctx ->
            PlayerView(ctx).apply {
                useController=false
                val view=this
                val loader=ImaAdsLoader.Builder(ctx).build()
                val sourceFactory=DefaultMediaSourceFactory(ctx).setLocalAdInsertionComponents({loader},view)
                val exo=ExoPlayer.Builder(ctx).setMediaSourceFactory(sourceFactory).build()
                handles[0]=exo;handles[1]=loader
                loader.setPlayer(exo)
                player=exo
                exo.addListener(object:Player.Listener {
                    override fun onEvents(player:Player,events:Player.Events) {
                        if(player.isPlayingAd && player.playbackState==Player.STATE_READY) started=true
                        if(!player.isPlayingAd && player.playbackState==Player.STATE_READY) { exo.pause(); finish() }
                    }
                    override fun onPlayerError(error:PlaybackException) { finish() }
                })
                exo.setMediaItem(MediaItem.Builder().setUri(contentUrl)
                    .setAdsConfiguration(MediaItem.AdsConfiguration.Builder(Uri.parse(EXO_VAST_TAG)).build()).build())
                exo.volume=0f
                exo.prepare()
                exo.playWhenReady=true
            }
        },modifier=Modifier.fillMaxSize(),onReset=null,onRelease={it.player=null},update={})
        // Label outside the ad controls; vertical swipe is always available.
        Surface(Modifier.align(Alignment.TopEnd).padding(top=72.dp,end=16.dp),color=Color(0xDD101C30),shape=MaterialTheme.shapes.medium){
            Text("إعلان ممول",Modifier.padding(horizontal=12.dp,vertical=6.dp),color=Color.White)
        }
    }
}
