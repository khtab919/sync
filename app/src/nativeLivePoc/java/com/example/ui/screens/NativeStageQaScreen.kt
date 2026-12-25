package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.api.LayaliApi
import com.example.nativepoc.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Explicitly invoked only by a future local QA harness. No manifest, activity,
 * public navigation, admission creation, room-end command, or payment. */
@Composable
internal fun NativeStageQaScreen(
    api: LayaliApi, policy: NativeStageQaPolicy, admission: JSONObject, onExit:()->Unit
) {
    require(BuildConfig.DEBUG && api.origin==policy.origin &&
        admission.optInt("user_id")==policy.actorId && admission.opt("owner")== (policy.actorId==policy.hostId))
    val bearer=remember(api,policy){api.token ?: error("qa_session_required")}
    val context=LocalContext.current
    val transport=remember(api,policy){NativeLiveTransport(context)}
    val http=remember(api,policy){NativeLiveHttp(policy.origin,bearer)}
    var room by remember(policy){mutableStateOf<NativeQaProjection?>(null)}
    var draft by remember(policy){mutableStateOf("")}
    var commentsVisible by remember(policy){mutableStateOf(true)}
    var sending by remember(policy){mutableStateOf(false)}
    var showGiftShelf by remember(policy){mutableStateOf(false)}
    var selectedGift by remember(policy){mutableStateOf<String?>(null)}
    var attempted by remember(policy){mutableStateOf(false)}
    var error by remember(policy){mutableStateOf<String?>(null)}
    val media by transport.state.collectAsState()
    val scope=rememberCoroutineScope()
    NativeLiveLifecycle(transport)
    // Explicit press before contacting isolated staging. Admission supplied
    // externally must be fresh; never acquire another ticket automatically.
    if(!attempted) {
        Column(Modifier.fillMaxSize().background(Color(0xFF0B1424)).padding(24.dp),verticalArrangement=Arrangement.Center,
            horizontalAlignment=Alignment.CenterHorizontally){
            Text("اختبار Relaxia Native · غرفة تجريبية مجانية",color=Color.White)
            Button(onClick={
                attempted=true
                scope.launch {
                    try {
                        check(api.token==bearer)
                        room=decodeNativeStageQa(http.state(policy.roomId),policy)
                        transport.start(api,policy.roomId,admission,policy.mediaUrl){snapshot->
                            room=snapshot?.let{ runCatching{ decodeNativeStageQa(it,policy) }.getOrNull() }
                            if(snapshot!=null&&room==null) {
                                error="أُغلق الاختبار: تغيّرت صلاحية أو هوية الغرفة"
                                transport.close()
                            }
                        }
                    } catch(e:CancellationException){throw e}
                    catch(_:Exception){error="تعذّر التحقق من غرفة الاختبار";transport.close()}
                }
            }) {Text("اتصال تجريبي")}
            TextButton(onClick=onExit){Text("خروج")}
        }
        return
    }
    val snapshot=room
    val linked=media.phase==NativeLinkPhase.SignalingConnected && snapshot!=null && api.token==bearer
    val canChat=linked && snapshot?.status=="active" && snapshot.chatEnabled
    val state=NativeStageUiState(
        mode=snapshot?.mode ?: NativeStageMode.Video,
        host=snapshot?.host ?: NativeStageIdentity(null,"غرفة اختبار"),
        roomTitle=snapshot?.title?:"اختبار معزول",
        link=nativeQaLink(snapshot?.status,media.phase),
        viewerCount=snapshot?.viewerCount,
        comments=snapshot?.comments.orEmpty(),
        seats=snapshot?.seats.orEmpty().map { it.seat.copy(speaking=it.sdkIdentity?.let { id -> id in media.speakerIds }==true) },
        battle=snapshot?.battle,draft=draft,commentsVisible=commentsVisible,sending=sending,
        microphoneMuted=if(linked&&(media.canMic||media.microphoneOn)) !media.microphoneOn else null,
        cameraEnabled=if(linked&&(media.canCamera||media.cameraOn)) media.cameraOn else null,
        error=error?:media.error,
        confirmedGiftChat=snapshot?.confirmedGiftChat.orEmpty(),
        giftTray=if(showGiftShelf&&linked) NativeStageGiftTrayState(snapshot?.giftCatalog.orEmpty(),selectedGift)
            else null
    )
    val actions=NativeStageActions(
        onExit={transport.close();onExit()},
        onDraft=if(canChat) ({v:String->draft=v.take(300)}) else null,
        onSend=if(canChat) ({
            val body=draft.trim()
            // Server still enforces admission, role, moderation, flood and limits.
            if(!sending&&body.isNotEmpty()&&api.token==bearer&&room?.chatEnabled==true&&
                media.phase==NativeLinkPhase.SignalingConnected){
                sending=true; error=null
                scope.launch {
                    try {
                        val response=http.comment(policy.roomId,body)
                        if(api.token==bearer) {
                            // Only the reviewed server response confirms comment.
                            decodeNativeStageQa(response,policy)
                            if(transport.state.value.phase==NativeLinkPhase.SignalingConnected && draft.trim()==body)draft=""
                        }
                    }catch(e:CancellationException){throw e}
                    catch(_:Exception){error="لم يتم تأكيد التعليق. لم يُعد إرساله تلقائياً."}
                    finally{sending=false}
                }
            }
        }) else null,
        onMicrophone=if(linked&&(media.canMic||media.microphoneOn)) ({transport.microphone(!media.microphoneOn);Unit}) else null,
        onCamera=if(linked&&(media.canCamera||media.cameraOn)) ({transport.camera(!media.cameraOn);Unit}) else null,
        onToggleComments={commentsVisible=!commentsVisible},
        onGifts=if(linked&&snapshot?.status=="active")({showGiftShelf=true})else null,
        onDismissGifts={showGiftShelf=false;selectedGift=null},
        onGiftSelection={id->selectedGift=id},onClearGiftSelection={selectedGift=null}
        // Intentionally NO review/send/recharge/end-broadcast capability in this isolated QA route.
    )
    Box(Modifier.fillMaxSize()){
        NativeStagePrototype(state,actions,media={feed,bounds->
            val identity=if(feed==NativeStageFeed.Host)snapshot?.hostSid else snapshot?.opponentSid
            val slot=if(linked&&identity!=null) media.videoSlots.singleOrNull { it.participantIdentity==identity } else null
            if(slot!=null) key(slot.participantIdentity,slot.sid){NativeLiveVideo(transport,slot,bounds)}
            else Box(bounds.background(Color(0xFF0B1424)),contentAlignment=Alignment.Center){
                Text("لا توجد صورة متاحة",color=Color(0xFFC9D7F0))
            }
        })
        Surface(Modifier.align(Alignment.CenterEnd).padding(8.dp),color=Color(0xD90B1424),shape=MaterialTheme.shapes.small){
            Text("QA · اختبار",Modifier.padding(5.dp),color=Color.White)
        }
    }
}
