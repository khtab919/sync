package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.AudioDeviceInfo
import android.os.Build
import android.net.Uri
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.api.LayaliApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.net.URLEncoder

internal fun trustedCallOrigin(origin: String, baseUrl: String): Boolean = runCatching {
    val actual = Uri.parse(origin); val base = Uri.parse(baseUrl)
    actual.scheme == "https" && actual.host == base.host && (if(actual.port == -1) 443 else actual.port) == (if(base.port == -1) 443 else base.port) && actual.userInfo == null
}.getOrDefault(false)

internal fun callSpeakerRouteAllowed(active:Boolean,foreground:Boolean,url:String,baseUrl:String,callId:String):Boolean =
    active&&foreground&&trustedCallOrigin(url,baseUrl)&&Uri.parse(url).path=="/api/calls/$callId/room"

@Composable
internal fun InternalCallScreen(api: LayaliApi, baseUrl: String, callId: String, myId:Int, finish: () -> Unit) {
    val transportTheme=if(MaterialTheme.colorScheme.background.luminance()<.25f)"dark"else"light"
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember(lifecycle){mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))}
    var call by remember(callId) { mutableStateOf(JSONObject()) }
    var bootstrap by remember(callId) { mutableStateOf<JSONObject?>(null) }
    var permissionGranted by remember(callId) { mutableStateOf(false) }
    var permissionRequested by remember(callId) { mutableStateOf(false) }
    var error by remember(callId) { mutableStateOf("") }
    var attempt by remember(callId){mutableIntStateOf(0)}
    var webView by remember { mutableStateOf<WebView?>(null) }
    var speaker by remember { mutableStateOf(false) }
    var speakerRequestSerial by remember(callId){mutableIntStateOf(0)}
    val status=call.optString("status")
    val terminal=status in setOf("rejected","missed","ended")
    val mediaAllowed=callMayRequestMedia(status,call.optString("mode"))
    val audio = remember { context.getSystemService(android.content.Context.AUDIO_SERVICE) as AudioManager }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        permissionGranted = result[Manifest.permission.RECORD_AUDIO] == true && (call.optString("mode") != "video" || result[Manifest.permission.CAMERA] == true)
        if(!permissionGranted) error = "يلزم السماح بالميكروفون، وبالكاميرا لمكالمة الفيديو."
    }
    BackHandler { finish() }
    // Native status polling ends when the one-use WebView media ticket is issued.
    LaunchedEffect(callId,attempt,bootstrap!=null) {
        if(bootstrap!=null)return@LaunchedEffect
        var failures=0
        while(true){
            try{
                call=api.request("/api/calls/$callId")
                failures=0
                if(call.optString("status") in setOf("rejected","missed","ended"))break
            }catch(e:CancellationException){throw e}
            catch(_:Exception){
                if(api.token==null||++failures>=2){error="تعذّر التحقق من حالة المكالمة. تحقق من الاتصال.";break}
            }
            delay(1800)
        }
    }
    LaunchedEffect(mediaAllowed,foreground,attempt) {
        if(!mediaAllowed||!foreground||permissionRequested||error.isNotBlank())return@LaunchedEffect
        permissionRequested=true
        val needed=if(call.optString("mode")=="video")arrayOf(Manifest.permission.RECORD_AUDIO,Manifest.permission.CAMERA)else arrayOf(Manifest.permission.RECORD_AUDIO)
        if(needed.all{ContextCompat.checkSelfPermission(context,it)==PackageManager.PERMISSION_GRANTED})permissionGranted=true
        else permissions.launch(needed)
    }
    LaunchedEffect(mediaAllowed,permissionGranted,foreground,attempt) {
        if(!mediaAllowed||!permissionGranted||!foreground||bootstrap!=null||error.isNotBlank())return@LaunchedEffect
        try{bootstrap=api.request("/api/calls/$callId/ticket","POST",JSONObject())}
        catch(e:CancellationException){throw e}
        catch(_:Exception){error="تعذّر تجهيز الاتصال. أعد المحاولة أو ارجع إلى المحادثة."}
    }
    val mediaActive=permissionGranted&&bootstrap!=null&&error.isBlank()
    val currentRouteAllowed by rememberUpdatedState(mediaActive&&mediaAllowed&&foreground)
    fun reportSpeaker(current:WebView,success:Boolean,desired:Boolean?=null){
        if(webView!==current||!callSpeakerRouteAllowed(currentRouteAllowed,foreground,current.url.orEmpty(),baseUrl,callId))return
        speaker=callSpeakerActive(audio)
        current.evaluateJavascript("window.updateSpeaker?.($speaker,${success&&(desired==null||speaker==desired)})",null)
    }
    // Android 12+ route selection is asynchronous and Bluetooth/headset changes
    // may occur independently of the button. Report actual device readback.
    DisposableEffect(audio,mediaActive,webView){
        val current=webView
        if(Build.VERSION.SDK_INT>=31&&mediaActive&&current!=null){
            val listener=AudioManager.OnCommunicationDeviceChangedListener { reportSpeaker(current,true) }
            val installed=runCatching{audio.addOnCommunicationDeviceChangedListener(ContextCompat.getMainExecutor(context),listener)}.isSuccess
            onDispose{if(installed)runCatching{audio.removeOnCommunicationDeviceChangedListener(listener)}}
        }else onDispose{}
    }
    @Suppress("DEPRECATION")
    DisposableEffect(audio,mediaActive) {
        val oldMode=audio.mode
        val oldSpeaker=audio.isSpeakerphoneOn
        val oldDevice=if(Build.VERSION.SDK_INT>=31)audio.communicationDevice else null
        if(mediaActive){
            runCatching{audio.mode=AudioManager.MODE_IN_COMMUNICATION}
            speaker=callSpeakerActive(audio)
        }
        onDispose{if(mediaActive)runCatching{
            if(Build.VERSION.SDK_INT>=31){audio.clearCommunicationDevice();if(oldDevice!=null)audio.setCommunicationDevice(oldDevice)}
            else audio.isSpeakerphoneOn=oldSpeaker
            audio.mode=oldMode
        }}
    }
    LaunchedEffect(foreground,mediaActive,webView){
        if(foreground&&mediaActive)webView?.let{reportSpeaker(it,true)}
    }
    DisposableEffect(mediaActive) {
        if(mediaActive)runCatching{com.example.notifications.MediaSessionService.start(context,true)}.onFailure{error="تعذّر تشغيل خدمة الصوت في الخلفية."}
        onDispose { if(mediaActive)com.example.notifications.MediaSessionService.stop(context) }
    }
    DisposableEffect(lifecycle, webView) {
        val observer = LifecycleEventObserver { _, event ->
            if(event==Lifecycle.Event.ON_STOP){foreground=false;webView?.evaluateJavascript("window.setNativeBackground?.(true)",null)}
            if(event==Lifecycle.Event.ON_START){
                foreground=true;webView?.evaluateJavascript("window.setNativeBackground?.(false)",null)
                webView?.let{current->android.os.Handler(android.os.Looper.getMainLooper()).post{reportSpeaker(current,true)}}
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    DisposableEffect(Unit) { onDispose { webView?.stopLoading(); webView?.loadUrl("about:blank"); webView?.destroy(); webView = null } }
    LaunchedEffect(error){if(error.isNotBlank()){webView?.stopLoading();webView?.loadUrl("about:blank");webView?.destroy();webView=null}}
    Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background,contentColor=MaterialTheme.colorScheme.onBackground) { Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        val room = bootstrap
        if(mediaActive && room != null) {
            AndroidView(modifier = Modifier.weight(1f).fillMaxWidth(), factory = { viewContext ->
                WebView(viewContext).apply {
                    webView = this
                    setBackgroundColor(android.graphics.Color.rgb(16,24,32))
                    addJavascriptInterface(object {
                        @JavascriptInterface fun toggleSpeaker() {
                            val handler=android.os.Handler(android.os.Looper.getMainLooper())
                            handler.post{
                                val current=this@apply
                                if(webView===current&&callSpeakerRouteAllowed(currentRouteAllowed,foreground,current.url.orEmpty(),baseUrl,callId)){
                                    val serial=++speakerRequestSerial
                                    val desired=!callSpeakerActive(audio)
                                    val ok=changeCallSpeaker(audio,desired)
                                    if(!ok||callSpeakerActive(audio)==desired)reportSpeaker(current,ok,desired)
                                    else handler.postDelayed({if(serial==speakerRequestSerial)reportSpeaker(current,true,desired)},500L)
                                }
                            }
                        }
                        @JavascriptInterface fun endCall() { android.os.Handler(android.os.Looper.getMainLooper()).post {
                            if(trustedCallOrigin(this@apply.url.orEmpty(),baseUrl) && Uri.parse(this@apply.url).path=="/api/calls/$callId/room") finish()
                        } }
                    },"LayaliCall")
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.domStorageEnabled = true
                    settings.cacheMode = WebSettings.LOAD_NO_CACHE
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.mediaPlaybackRequiresUserGesture = false
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view:WebView?,url:String?) {
                            if(trustedCallOrigin(url.orEmpty(),baseUrl)&&Uri.parse(url.orEmpty()).path=="/api/calls/$callId/room"){
                                view?.evaluateJavascript("window.setNativeBackground?.(${!foreground})",null)
                                if(view!=null)reportSpeaker(view,true)
                            }
                        }
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val uri = request?.url ?: return true
                            return !trustedCallOrigin(uri.toString(), baseUrl) || uri.path != "/api/calls/$callId/room"
                        }
                        override fun onRenderProcessGone(view:WebView?,detail:RenderProcessGoneDetail?):Boolean{
                            webView=null;view?.destroy();error="توقّف محرك المكالمة. ارجع وابدأ مكالمة جديدة.";return true
                        }
                        override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, sslError: android.net.http.SslError?) { handler?.cancel(); error = "شهادة أمان الخادم غير صالحة. لم يُفتح الاتصال." }
                        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, failure: WebResourceError?) { if(request?.isForMainFrame == true) error = "تعذّر تحميل شاشة الاتصال. تحقق من الإنترنت." }
                        override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, response: WebResourceResponse?) { if(request?.isForMainFrame == true) error = "انتهت صلاحية فتح المكالمة. أغلقها وأعد الاتصال." }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onPermissionRequest(request: PermissionRequest?) {
                            if(request == null) return
                            if(!trustedCallOrigin(request.origin.toString(), baseUrl)||Uri.parse(this@apply.url.orEmpty()).path!="/api/calls/$callId/room") { request.deny(); return }
                            val allowed = request.resources.filter { resource ->
                                (resource == PermissionRequest.RESOURCE_AUDIO_CAPTURE && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) ||
                                    (resource == PermissionRequest.RESOURCE_VIDEO_CAPTURE && call.optString("mode") == "video" && ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
                            }
                            // Only grant known audio/video captures permitted by Android and this call mode.
                            if(allowed.isNotEmpty()) request.grant(allowed.toTypedArray()) else request.deny()
                        }
                    }
                    val roomUrl = room.getString("url")
                    if(trustedCallOrigin(roomUrl, baseUrl) && Uri.parse(roomUrl).path == "/api/calls/$callId/room") postUrl(roomUrl, ("theme="+transportTheme+"&ticket="+URLEncoder.encode(room.getString("ticket"), "UTF-8")).toByteArray())
                    else error = "رفض فتح عنوان اتصال غير تابع للخادم."
                }
            })
        } else {
            val caller=if(call.has("own_caller"))call.optBoolean("own_caller")else call.optInt("caller_id")==myId
            val peer=if(caller)"callee" else "caller"
            CallWaitingCard(call.optString(peer+"_name"),call.optString(peer+"_avatar"),call.optInt(peer+"_frame"),
                call.optString("mode")=="video",status,!call.isNull("ringing_at"),error,
                error.isNotBlank()&&!terminal&&bootstrap==null&&api.token!=null,
                {error="";permissionRequested=false;attempt++},finish)
        }
    } }
}

internal fun callMayRequestMedia(status:String,mode:String)=status=="accepted"&&mode in setOf("audio","video")
internal fun callStateLabel(status:String,ringing:Boolean)=when(status){
    "ringing"->if(ringing)"يرنّ لدى الطرف الآخر" else "جارٍ إرسال الاتصال"
    "accepted"->"جارٍ تجهيز الاتصال"
    "rejected"->"تم رفض المكالمة"
    "missed"->"لم يتم الرد"
    "ended"->"انتهت المكالمة"
    else->"جارٍ التحقق من الاتصال"
}
@Suppress("DEPRECATION")
private fun callSpeakerActive(audio:AudioManager):Boolean=runCatching{
    if(Build.VERSION.SDK_INT>=31)audio.communicationDevice?.type==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER else audio.isSpeakerphoneOn
}.getOrDefault(false)
@Suppress("DEPRECATION")
private fun changeCallSpeaker(audio:AudioManager,enabled:Boolean):Boolean=runCatching{
    if(Build.VERSION.SDK_INT>=31){
        if(enabled){
            val device=audio.availableCommunicationDevices.firstOrNull{it.type==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER}
            device!=null&&audio.setCommunicationDevice(device)
        }else{audio.clearCommunicationDevice();true}
    }else{audio.isSpeakerphoneOn=enabled;audio.isSpeakerphoneOn==enabled}
}.getOrDefault(false)

@Composable
internal fun CallWaitingCard(name:String,avatar:String,frame:Int,video:Boolean,status:String,ringing:Boolean,error:String,canRetry:Boolean,onRetry:()->Unit,onEnd:()->Unit){
    val colors=MaterialTheme.colorScheme
    val terminal=status in setOf("rejected","missed","ended")
    Box(Modifier.fillMaxSize().safeDrawingPadding(),contentAlignment=Alignment.Center){
        Column(Modifier.widthIn(max=440.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(18.dp)){
            Text(if(video)"مكالمة فيديو خاصة" else "مكالمة صوتية خاصة",style=MaterialTheme.typography.labelLarge)
            Surface(Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.large,color=colors.surface,shadowElevation=com.example.ui.theme.RelaxiaLayout.cardElevation){
                Column(Modifier.padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)){
                    if(name.isNotBlank()){
                        ReferenceAvatar(name,frame,104,avatar)
                        Text(name,style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
                    }
                    Text(callStateLabel(status,ringing),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center)
                    Text(error.ifBlank{if(status=="ringing")"لا يُشغّل الميكروفون أو الكاميرا حتى قبول المكالمة." else if(terminal)"يمكنك العودة إلى المحادثة." else "ننتظر التحقق من الوسائط."},
                        color=if(error.isNotBlank())colors.error else colors.onSurfaceVariant,textAlign=TextAlign.Center)
                    if(canRetry)Button(onRetry,Modifier.fillMaxWidth().heightIn(min=52.dp)){Text("إعادة المحاولة")}
                    Button(onEnd,Modifier.fillMaxWidth().heightIn(min=52.dp),colors=ButtonDefaults.buttonColors(containerColor=if(terminal)colors.primary else colors.error,contentColor=if(terminal)colors.onPrimary else colors.onError)){
                        Text(if(terminal)"العودة إلى المحادثة" else "إنهاء المكالمة")
                    }
                }
            }
        }
    }
}
