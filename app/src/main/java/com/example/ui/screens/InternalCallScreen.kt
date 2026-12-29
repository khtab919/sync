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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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

/** Accepted by the server, with permission and a ticket, is necessary before
 * mounting the media page. A later terminal status must revoke mount eligibility. */
internal fun callMediaPageEligible(status:String,mode:String,permissionGranted:Boolean,ticketReady:Boolean,error:Boolean):Boolean =
    callMayRequestMedia(status,mode)&&permissionGranted&&ticketReady&&!error

/** Grant only a request from the same mounted, active, visible and trusted
 * call page. This does not interrupt an already-established audio session. */
internal fun callCaptureRequestAllowed(active:Boolean,resumed:Boolean,currentView:Boolean,url:String,origin:String,baseUrl:String,callId:String):Boolean =
    currentView&&resumed&&callSpeakerRouteAllowed(active,true,url,baseUrl,callId)&&trustedCallOrigin(origin,baseUrl)

@Composable
internal fun InternalCallScreen(api: LayaliApi, baseUrl: String, callId: String, myId:Int, finish: () -> Unit) {
    val transportTheme=if(MaterialTheme.colorScheme.background.luminance()<.25f)"dark"else"light"
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember(lifecycle){mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))}
    var resumed by remember(lifecycle){mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
    var call by remember(callId) { mutableStateOf(JSONObject()) }
    var bootstrap by remember(callId) { mutableStateOf<JSONObject?>(null) }
    var permissionGranted by remember(callId) { mutableStateOf(false) }
    var permissionRequested by remember(callId) { mutableStateOf(false) }
    var error by remember(callId) { mutableStateOf("") }
    var attempt by remember(callId){mutableIntStateOf(0)}
    var webView by remember(callId) { mutableStateOf<WebView?>(null) }
    var trustedPageReady by remember(callId){mutableStateOf(false)}
    var exitDialog by remember(callId){mutableStateOf(false)}
    var finished by remember(callId){mutableStateOf(false)}
    val currentFinish by rememberUpdatedState(finish)
    val releasedViews=remember(callId){java.util.Collections.newSetFromMap(java.util.IdentityHashMap<WebView,Boolean>())}
    fun finishOnce(){if(!finished){finished=true;exitDialog=false;currentFinish()}}
    fun releaseView(view:WebView,rendererGone:Boolean=false){
        if(!releasedViews.add(view))return
        if(webView===view){webView=null;trustedPageReady=false}
        runCatching{view.removeJavascriptInterface("LayaliCall")}
        if(!rendererGone){
            runCatching{view.stopLoading()}
            runCatching{view.loadUrl("about:blank")}
        }
        runCatching{view.destroy()}
    }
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
    fun requestExit(){if(terminal)finishOnce()else if(!finished)exitDialog=true}
    BackHandler { requestExit() }
    if(exitDialog)NativeCallExitDialog(onCancel={exitDialog=false},onConfirm={finishOnce()})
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
    LaunchedEffect(mediaAllowed,resumed,attempt) {
        if(!mediaAllowed||!resumed||permissionRequested||error.isNotBlank()||finished)return@LaunchedEffect
        permissionRequested=true
        val needed=if(call.optString("mode")=="video")arrayOf(Manifest.permission.RECORD_AUDIO,Manifest.permission.CAMERA)else arrayOf(Manifest.permission.RECORD_AUDIO)
        if(needed.all{ContextCompat.checkSelfPermission(context,it)==PackageManager.PERMISSION_GRANTED})permissionGranted=true
        else permissions.launch(needed)
    }
    LaunchedEffect(mediaAllowed,permissionGranted,resumed,attempt) {
        if(!mediaAllowed||!permissionGranted||!resumed||bootstrap!=null||error.isNotBlank()||finished)return@LaunchedEffect
        try{bootstrap=api.request("/api/calls/$callId/ticket","POST",JSONObject())}
        catch(e:CancellationException){throw e}
        catch(_:Exception){error="تعذّر تجهيز الاتصال. أعد المحاولة أو ارجع إلى المحادثة."}
    }
    val mediaActive=callMediaPageEligible(status,call.optString("mode"),permissionGranted,bootstrap!=null,error.isNotBlank())&&!finished
    val currentRouteAllowed by rememberUpdatedState(mediaActive&&foreground)
    val currentCaptureAllowed by rememberUpdatedState(mediaActive&&resumed)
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
            if(event==Lifecycle.Event.ON_PAUSE)resumed=false
            if(event==Lifecycle.Event.ON_RESUME)resumed=true
            if(event==Lifecycle.Event.ON_STOP){foreground=false;resumed=false;webView?.evaluateJavascript("window.setNativeBackground?.(true)",null)}
            if(event==Lifecycle.Event.ON_START){
                foreground=true;webView?.evaluateJavascript("window.setNativeBackground?.(false)",null)
                webView?.let{current->android.os.Handler(android.os.Looper.getMainLooper()).post{reportSpeaker(current,true)}}
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    DisposableEffect(callId) { onDispose { webView?.let{releaseView(it)} } }
    LaunchedEffect(error){if(error.isNotBlank())webView?.let{releaseView(it)}}
    Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background,contentColor=MaterialTheme.colorScheme.onBackground) { Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        val room = bootstrap
        if(mediaActive && room != null) {
            AndroidView(modifier = Modifier.weight(1f).fillMaxWidth(), factory = { viewContext ->
                WebView(viewContext).apply {
                    webView = this
                    trustedPageReady=false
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
                            if(webView===this@apply&&trustedCallOrigin(this@apply.url.orEmpty(),baseUrl) &&
                                Uri.parse(this@apply.url).path=="/api/calls/$callId/room") finishOnce()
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
                        override fun onPageStarted(view:WebView?,url:String?,favicon:android.graphics.Bitmap?){
                            if(view!=null&&webView===view)trustedPageReady=false
                        }
                        override fun onPageFinished(view:WebView?,url:String?) {
                            if(view!=null&&webView===view&&trustedCallOrigin(url.orEmpty(),baseUrl)&&
                                Uri.parse(url.orEmpty()).path=="/api/calls/$callId/room"){
                                trustedPageReady=true
                                view.evaluateJavascript("window.setNativeBackground?.(${!foreground})",null)
                                reportSpeaker(view,true)
                            }
                        }
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val uri = request?.url ?: return true
                            return !trustedCallOrigin(uri.toString(), baseUrl) || uri.path != "/api/calls/$callId/room"
                        }
                        override fun onRenderProcessGone(view:WebView?,detail:RenderProcessGoneDetail?):Boolean{
                            val wasCurrent=webView===view
                            view?.let{releaseView(it,rendererGone=true)}
                            if(wasCurrent)error="توقّف محرك المكالمة. ارجع وابدأ مكالمة جديدة."
                            return true
                        }
                        override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, sslError: android.net.http.SslError?) { handler?.cancel(); if(webView===view)error = "شهادة أمان الخادم غير صالحة. لم يُفتح الاتصال." }
                        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, failure: WebResourceError?) { if(webView===view&&request?.isForMainFrame == true) error = "تعذّر تحميل شاشة الاتصال. تحقق من الإنترنت." }
                        override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, response: WebResourceResponse?) { if(webView===view&&request?.isForMainFrame == true) error = "انتهت صلاحية فتح المكالمة. أغلقها وأعد الاتصال." }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onPermissionRequest(request: PermissionRequest?) {
                            if(request == null) return
                            if(!callCaptureRequestAllowed(currentCaptureAllowed,resumed,webView===this@apply,
                                    this@apply.url.orEmpty(),request.origin.toString(),baseUrl,callId)){
                                request.deny();return
                            }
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
            },onReset=null,onRelease={releaseView(it)})
            // No WebView controls are assumed until the exact trusted room
            // page is ready; the visible native footer remains actionable.
            if(!trustedPageReady)CallLoadingFooter(onEnd={requestExit()})
        } else {
            val caller=if(call.has("own_caller"))call.optBoolean("own_caller")else call.optInt("caller_id")==myId
            val peer=if(caller)"callee" else "caller"
            CallWaitingCard(if(call.has(peer+"_id"))call.publicAccountName(peer+"_name") else "",call.optString(peer+"_avatar"),call.optInt(peer+"_frame"),
                call.optString("mode")=="video",status,!call.isNull("ringing_at"),error,
                error.isNotBlank()&&!terminal&&bootstrap==null&&api.token!=null,
                {error="";permissionRequested=false;attempt++},{requestExit()},
                publicId=publicAccountId(call.optString(peer+"_public_id")))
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

/** Presentation-only: native waiting states must never announce a connected
 * media session. The existing authorized WebView owns actual in-call mute,
 * camera, speaker, reconnection, and media state after bootstrap. */
/** Explicit native confirmation mirrors the existing trusted WebView end
 * confirmation for system Back and loading/error fallback actions. */
@Composable
internal fun NativeCallExitDialog(onCancel:()->Unit,onConfirm:()->Unit){
    AlertDialog(onDismissRequest=onCancel,
        title={Text(uiText(com.example.R.string.ui_call_end))},
        text={Text(uiText(com.example.R.string.ui_confirm_action))},
        confirmButton={TextButton(onConfirm,modifier=Modifier.heightIn(min=48.dp).testTag("native-call-end-confirm")){
            Text(uiText(com.example.R.string.ui_call_end),color=MaterialTheme.colorScheme.error)
        }},
        dismissButton={TextButton(onCancel,modifier=Modifier.heightIn(min=48.dp).testTag("native-call-end-cancel")){
            Text(uiText(com.example.R.string.ui_cancel))
        }})
}

@Composable
internal fun CallLoadingFooter(onEnd:()->Unit){
    Surface(Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.surface,tonalElevation=3.dp){
        Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp).testTag("call-loading-footer"),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)){
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(uiText(com.example.R.string.ui_call_preparing),Modifier.semantics{liveRegion=LiveRegionMode.Polite},
                style=MaterialTheme.typography.bodySmall,textAlign=TextAlign.Center)
            OutlinedButton(onEnd,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("call-loading-end"),
                colors=ButtonDefaults.outlinedButtonColors(contentColor=MaterialTheme.colorScheme.error)){
                Icon(Icons.Rounded.CallEnd,null,Modifier.size(20.dp));Spacer(Modifier.width(8.dp))
                Text(uiText(com.example.R.string.ui_call_end),textAlign=TextAlign.Center)
            }
        }
    }
}

@Composable
internal fun CallWaitingCard(name:String,avatar:String,frame:Int,video:Boolean,status:String,ringing:Boolean,error:String,canRetry:Boolean,onRetry:()->Unit,onEnd:()->Unit,publicId:String=""){
    val colors=MaterialTheme.colorScheme
    val terminal=status in setOf("rejected","missed","ended")
    Column(Modifier.fillMaxSize().safeDrawingPadding()){
        Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center){
            Column(Modifier.widthIn(max=440.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)){
                CallTypeBadge(video,false)
                Surface(Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.extraLarge,color=colors.surface,
                    shadowElevation=com.example.ui.theme.RelaxiaLayout.cardElevation){
                    Column(Modifier.padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
                        CallPeerIdentity(name,avatar,frame,publicId)
                        CallStateBadge(if(error.isNotBlank()&&!terminal)"تعذّر الاتصال"else callStateLabel(status,ringing),terminal,error.isNotBlank())
                        if(!terminal&&error.isBlank()){
                            LinearProgressIndicator(Modifier.fillMaxWidth(.38f).height(3.dp),color=colors.primary,trackColor=colors.surfaceVariant)
                        }
                        if(error.isNotBlank()) ReferenceStatusBanner(error,true)
                        else Text(localizedAppNotice(when{
                            status=="ringing"->"لا يُشغّل الميكروفون أو الكاميرا حتى قبول المكالمة."
                            terminal->"يمكنك العودة إلى المحادثة."
                            status=="accepted"->"تم قبول الطلب. جارٍ تجهيز الوسائط؛ الاتصال لم يتأكد بعد."
                            else->"ننتظر التحقق من حالة المكالمة."
                        }),color=colors.onSurfaceVariant,textAlign=TextAlign.Center,style=MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        // Long identity/status or an error can scroll independently; the
        // decline/end and retry actions must never scroll out of view.
        Surface(Modifier.fillMaxWidth(),color=colors.surface,tonalElevation=3.dp){
            Column(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=10.dp).testTag("call-waiting-actions"),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
                if(canRetry)OutlinedButton(onRetry,Modifier.widthIn(max=440.dp).fillMaxWidth().heightIn(min=52.dp).testTag("call-waiting-retry"),shape=MaterialTheme.shapes.medium){
                    Text(uiText(com.example.R.string.ui_retry),textAlign=TextAlign.Center)
                }
                Button(onEnd,Modifier.widthIn(max=440.dp).fillMaxWidth().heightIn(min=54.dp).testTag("call-waiting-end"),shape=MaterialTheme.shapes.medium,
                    colors=ButtonDefaults.buttonColors(containerColor=if(terminal)colors.primary else colors.error,contentColor=if(terminal)colors.onPrimary else colors.onError)){
                    if(!terminal){Icon(Icons.Rounded.CallEnd,null,Modifier.size(22.dp));Spacer(Modifier.width(10.dp))}
                    Text(if(terminal)uiText(com.example.R.string.ui_call_back_chat) else uiText(com.example.R.string.ui_call_end),textAlign=TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun CallTypeBadge(video:Boolean,incoming:Boolean){
    val colors=MaterialTheme.colorScheme
    Surface(shape=CircleShape,color=colors.primaryContainer,contentColor=colors.onPrimaryContainer){
        Row(Modifier.padding(horizontal=14.dp,vertical=9.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
            Icon(if(video)Icons.Rounded.Videocam else Icons.Rounded.Call,null,Modifier.size(18.dp))
            Text(if(video)(if(incoming)uiText(com.example.R.string.ui_incoming_video)else uiText(com.example.R.string.ui_private_video_call))else(if(incoming)uiText(com.example.R.string.ui_incoming_audio)else uiText(com.example.R.string.ui_private_voice_call)),style=MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun CallPeerIdentity(name:String,avatar:String,frame:Int,publicId:String){
    val colors=MaterialTheme.colorScheme
    if(name.isNotBlank()){
        val genuineId=publicAccountId(publicId)
        val displayName=publicAccountName(name,genuineId)
        ReferenceAvatar(displayName,frame,92,avatar)
        Text(displayName,style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
        if(genuineId.isNotBlank()&&displayName!="ID: $genuineId")Text("ID: $genuineId",style=MaterialTheme.typography.labelMedium,color=colors.onSurfaceVariant)
    } else Surface(Modifier.size(88.dp),shape=CircleShape,color=colors.surfaceVariant,contentColor=colors.onSurfaceVariant){
        Box(contentAlignment=Alignment.Center){Icon(Icons.Rounded.Call,null,Modifier.size(38.dp))}
    }
}

@Composable
private fun CallStateBadge(label:String,terminal:Boolean,error:Boolean){
    val colors=MaterialTheme.colorScheme
    val background=if(error)colors.errorContainer else if(terminal)colors.surfaceVariant else colors.primaryContainer
    val foreground=if(error)colors.onErrorContainer else if(terminal)colors.onSurfaceVariant else colors.onPrimaryContainer
    Surface(color=background,contentColor=foreground,shape=MaterialTheme.shapes.medium){
        Text(localizedAppNotice(label),Modifier.padding(horizontal=14.dp,vertical=9.dp).semantics{liveRegion=LiveRegionMode.Polite},
            style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center)
    }
}

/** Confirm the same real account/call/action; never optimistically open a media session. */
internal fun incomingCallAcknowledged(result:JSONObject,id:String,account:Int,action:String):Boolean =
    account>0 && id.isNotBlank() && result.optString("id")==id && result.optInt("callee_id")==account &&
        action in setOf("accept","reject") && result.optString("status")== (if(action=="accept")"accepted"else"rejected")

/** No camera preview, media controls or optimistic accept on an unanswered call. */
@Composable
internal fun IncomingCallPresentation(incoming:JSONObject,busy:Boolean,onAccept:()->Unit,onReject:()->Unit,error:String=""){
    Dialog(onDismissRequest={},properties=DialogProperties(dismissOnBackPress=false,dismissOnClickOutside=false,usePlatformDefaultWidth=false)){
        IncomingCallPanel(incoming,busy,onAccept,onReject,error)
    }
}

@Composable
internal fun IncomingCallPanel(incoming:JSONObject,busy:Boolean,onAccept:()->Unit,onReject:()->Unit,error:String=""){
    val colors=MaterialTheme.colorScheme
    Surface(Modifier.widthIn(max=440.dp).fillMaxWidth().padding(horizontal=16.dp,vertical=12.dp).testTag("incoming-call-panel"),
        shape=MaterialTheme.shapes.extraLarge,color=colors.surface,contentColor=colors.onSurface,shadowElevation=6.dp){
        Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
            CallTypeBadge(incoming.optString("mode")=="video",true)
            CallPeerIdentity(incoming.publicAccountName("caller_name"),incoming.optString("caller_avatar"),
                incoming.optInt("caller_frame"),incoming.optString("caller_public_id"))
            CallStateBadge(if(busy)"جارٍ التحقق من الطلب"else"ينتظر ردّك",false,false)
            if(error.isNotBlank())ReferenceStatusBanner(error,true)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                Icon(Icons.Rounded.Lock,null,Modifier.size(18.dp),tint=colors.onSurfaceVariant)
                Text(uiText(com.example.R.string.ui_media_permissions),style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant,textAlign=TextAlign.Center)
            }
            BoxWithConstraints(Modifier.fillMaxWidth()){
                val stacked=maxWidth<250.dp||LocalDensity.current.fontScale>=1.4f
                if(stacked)Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                    IncomingAcceptButton(busy,Modifier.fillMaxWidth(),onAccept)
                    IncomingRejectButton(busy,Modifier.fillMaxWidth(),onReject)
                }else Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    IncomingAcceptButton(busy,Modifier.weight(1f),onAccept)
                    IncomingRejectButton(busy,Modifier.weight(1f),onReject)
                }
            }
        }
    }
}

@Composable
private fun IncomingAcceptButton(busy:Boolean,modifier:Modifier,onAccept:()->Unit){
    Button(onAccept,modifier.heightIn(min=54.dp),enabled=!busy,shape=MaterialTheme.shapes.medium,
        contentPadding=PaddingValues(horizontal=10.dp,vertical=8.dp)){
        Icon(Icons.Rounded.Call,null,Modifier.size(20.dp)); Spacer(Modifier.width(7.dp)); Text(uiText(com.example.R.string.ui_accept),textAlign=TextAlign.Center)
    }
}
@Composable
private fun IncomingRejectButton(busy:Boolean,modifier:Modifier,onReject:()->Unit){
    OutlinedButton(onReject,modifier.heightIn(min=54.dp),enabled=!busy,shape=MaterialTheme.shapes.medium,
        colors=ButtonDefaults.outlinedButtonColors(contentColor=MaterialTheme.colorScheme.error),contentPadding=PaddingValues(horizontal=10.dp,vertical=8.dp)){
        Icon(Icons.Rounded.CallEnd,null,Modifier.size(20.dp)); Spacer(Modifier.width(7.dp)); Text(uiText(com.example.R.string.ui_reject),textAlign=TextAlign.Center)
    }
}
