package com.example.nativepoc

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.MainThread
import androidx.core.content.ContextCompat
import com.example.data.api.LayaliApi
import io.livekit.android.ConnectOptions
import io.livekit.android.LiveKit
import io.livekit.android.RoomOptions
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.Room
import io.livekit.android.room.participant.Participant
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoTrack
import io.livekit.android.util.LoggingLevel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

internal enum class NativeLinkPhase { Idle, Connecting, SignalingConnected, Reconnecting, Closed, Failed }

/** Use the Django identity snapshot for display names, frames and all public IDs. */
internal data class NativeVideoSlot(
    val participantIdentity:String,val sid:String,val local:Boolean,val track:VideoTrack
)
internal data class NativeLiveMediaState(
    val phase:NativeLinkPhase=NativeLinkPhase.Idle,val quality:String?=null,
    val microphoneOn:Boolean=false,val cameraOn:Boolean=false,val canMic:Boolean=false,val canCamera:Boolean=false,
    val speakerMuted:Boolean=false,val audioSubscriptionCount:Int=0,
    val videoSlots:List<NativeVideoSlot> = emptyList(),
    val speakerIds:Set<String> = emptySet(),val requiresFreshAdmission:Boolean=false,
    val error:String?=null
)

/**
 * One foreground QA session, one SDK Room. No host auto-publish, room creation,
 * financial action, screen capture, or WebView replacement. Only a successful
 * admission from the existing authenticated flow may be passed to start().
 * Once a ticket has been attempted, retry via the existing fresh-admission flow.
 */
@MainThread
internal class NativeLiveTransport(context:Context) {
    private val appContext=context.applicationContext
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val controls=Mutex()
    private val mutable=MutableStateFlow(NativeLiveMediaState())
    val state:StateFlow<NativeLiveMediaState> = mutable.asStateFlow()
    private var room:Room?=null
    private var initialSources:Set<String> = emptySet()
    private var currentSources:Set<String> = emptySet()
    private var reconnectDeadline:Job?=null
    private var mode="audio"
    private var disposed=false
    private var snapshotListener:((JSONObject?)->Unit)?=null
    private val renderers=mutableMapOf<TextureViewRenderer,VideoTrack>()

    fun start(api:LayaliApi,roomId:String,admission:JSONObject,approvedMediaUrl:String,onSnapshot:(JSONObject?)->Unit={}):Job {
        check(!disposed&&mutable.value.phase==NativeLinkPhase.Idle)
        snapshotListener=onSnapshot
        mutable.value=NativeLiveMediaState(phase=NativeLinkPhase.Connecting)
        return scope.launch {
            try {
                val bearer=api.token ?: error("native_live_session_required")
                val owner=admission.opt("owner") as? Boolean ?: error("native_live_invalid_admission")
                val userId=admission.optInt("user_id")
                mode=admission.optString("mode")
                require(userId>0&&mode in setOf("audio","video"))
                val http=NativeLiveHttp(api.origin,bearer)
                val data=http.exchange(roomId,admission.optString("url"),admission.optString("ticket"))
                val grant=decodeNativeGrant(data,roomId,owner,mode,userId,approvedMediaUrl)
                data.remove("token")
                initialSources=grant.sources;currentSources=grant.sources
                // SDK diagnostics are deliberately disabled in this prototype.
                LiveKit.loggingLevel=LoggingLevel.OFF
                LiveKit.enableWebRTCLogging=false
                val sdkRoom=LiveKit.create(appContext,RoomOptions(adaptiveStream=true,dynacast=true))
                room=sdkRoom
                scope.launch(start=CoroutineStart.UNDISPATCHED){
                    sdkRoom.events.collect { event ->
                        if(disposed||room!==sdkRoom)return@collect
                        when(event){
                            is RoomEvent.Connected,is RoomEvent.Reconnected -> {
                                reconnectDeadline?.cancel()
                                mutable.value=mutable.value.copy(phase=NativeLinkPhase.SignalingConnected,error=null)
                            }
                            is RoomEvent.Reconnecting -> {
                                mutable.value=mutable.value.copy(phase=NativeLinkPhase.Reconnecting,quality=null)
                                reconnectDeadline?.cancel()
                                reconnectDeadline=scope.launch{
                                    delay(25_000)
                                    if(mutable.value.phase==NativeLinkPhase.Reconnecting)
                                        shutdown(NativeLinkPhase.Failed,"تعذّر استعادة اتصال الوسائط.")
                                }
                            }
                            is RoomEvent.Disconnected,is RoomEvent.FailedToConnect -> {
                                shutdown(NativeLinkPhase.Failed,"انتهى اتصال الوسائط. يلزم دخول جديد.")
                                return@collect
                            }
                            is RoomEvent.ParticipantPermissionsChanged -> {
                                if(event.participant===sdkRoom.localParticipant&&!publicationStillAllowed(sdkRoom)){
                                    shutdown(NativeLinkPhase.Failed,"تغيرت صلاحيات النشر.")
                                    return@collect
                                }
                            }
                            else -> Unit
                        }
                        snapshot(sdkRoom)
                    }
                }
                // Conservative: existing self-hosted gateway has used two peer
                // connections. Never capture audio/video automatically.
                withTimeout(18_000){
                    sdkRoom.connect(grant.mediaUrl,grant.takeToken(),
                        ConnectOptions(autoSubscribe=true,audio=false,video=false,singlePeerConnection=false))
                }
                if(disposed)return@launch
                mutable.value=mutable.value.copy(phase=NativeLinkPhase.SignalingConnected)
                snapshot(sdkRoom)
                // Session/role authority is Django's authenticated room events,
                // not untrusted peer metadata. Fail closed after lost authority.
                var failures=0
                while(isActive&&!disposed){
                    if(api.token!=bearer){shutdown(NativeLinkPhase.Failed,"انتهت جلسة الدخول.");break}
                    try {
                        val result=http.state(roomId)
                        if(result.optString("status") !in setOf("starting","active","reconnecting")||
                            result.opt("admitted")!=true||result.optString("payment_status")=="refunded"){
                            shutdown(NativeLinkPhase.Failed,"انتهت صلاحية الدخول إلى الغرفة.");break
                        }
                        val latest=nativePublishSources(result).let{if(mode=="audio")it-"camera" else it}
                        currentSources=initialSources intersect latest
                        failures=0
                        if(!publicationStillAllowed(sdkRoom)){
                            shutdown(NativeLinkPhase.Failed,"تغيرت صلاحيات النشر.");break
                        }
                        mutable.value=mutable.value.copy(requiresFreshAdmission=latest!=initialSources,error=null)
                        snapshotListener?.invoke(result)
                        snapshot(sdkRoom)
                    }catch(e:CancellationException){throw e}
                    catch(_:Exception){
                        currentSources=emptySet()
                        snapshotListener?.invoke(null)
                        // Active publication cannot continue without server authority;
                        // a read-only viewer gets one short reconnect/poll opportunity.
                        if(!publicationStillAllowed(sdkRoom)||++failures>=2){
                            shutdown(NativeLinkPhase.Failed,"تعذّر التحقق من صلاحية الغرفة.");break
                        }
                        snapshot(sdkRoom)
                    }
                    delay(4_000)
                }
            }catch(e:CancellationException){
                if(!disposed)shutdown(NativeLinkPhase.Failed,"ألغي الاتصال التجريبي أو انتهت مهلته.")
                throw e
            }catch(_:Exception){
                if(!disposed)shutdown(NativeLinkPhase.Failed,"تعذّر تجهيز الاتصال التجريبي. يلزم دخول جديد.")
            }
        }
    }

    private fun sdkAllows(room:Room,source:Track.Source):Boolean {
        val permissions=room.localParticipant.permissions?:return false
        return permissions.canPublish&&(permissions.canPublishSources.isEmpty()||source in permissions.canPublishSources)
    }

    private fun authorized(room:Room,source:String):Boolean {
        val sdkSource=if(source=="microphone")Track.Source.MICROPHONE else Track.Source.CAMERA
        return source in currentSources&&sdkAllows(room,sdkSource)&&(source!="camera"||mode=="video")
    }
    private fun hasPermission(permission:String)=
        ContextCompat.checkSelfPermission(appContext,permission)==PackageManager.PERMISSION_GRANTED

    private fun publicationStillAllowed(room:Room)=
        (!room.localParticipant.isMicrophoneEnabled||authorized(room,"microphone"))&&
        (!room.localParticipant.isCameraEnabled||authorized(room,"camera"))

    private fun snapshot(room:Room) {
        if(disposed)return
        val linked=mutable.value.phase==NativeLinkPhase.SignalingConnected
        val people=listOf<Participant>(room.localParticipant)+room.remoteParticipants.values
        val slots=people.flatMap { participant ->
            participant.trackPublications.values.mapNotNull { pub ->
                val track=pub.track as? VideoTrack ?: return@mapNotNull null
                val identity=participant.identity?.value?:return@mapNotNull null
                if(pub.muted||pub.source!=Track.Source.CAMERA||
                    (participant!==room.localParticipant&&!pub.subscribed))null
                else NativeVideoSlot(identity,pub.sid,participant===room.localParticipant,track)
            }
        }
        val remoteAudio=room.remoteParticipants.values.sumOf { participant ->
            participant.trackPublications.values.count { pub ->
                pub.kind==Track.Kind.AUDIO&&pub.subscribed&&pub.track!=null&&!pub.muted
            }
        }
        mutable.value=mutable.value.copy(
            quality=room.localParticipant.connectionQuality.name.takeIf{linked&&it!="UNKNOWN"},
            canMic=linked&&authorized(room,"microphone")&&hasPermission(Manifest.permission.RECORD_AUDIO),
            canCamera=linked&&authorized(room,"camera")&&hasPermission(Manifest.permission.CAMERA),
            microphoneOn=room.localParticipant.isMicrophoneEnabled,cameraOn=room.localParticipant.isCameraEnabled,
            videoSlots=if(linked)slots else emptyList(),audioSubscriptionCount=if(linked)remoteAudio else 0,
            speakerIds=if(linked)room.activeSpeakers.mapNotNull{it.identity?.value}.toSet() else emptySet()
        )
    }

    /** A UI must call after real user action + Android permission. */
    fun microphone(enabled:Boolean)=setMedia("microphone",enabled)
    fun camera(enabled:Boolean)=setMedia("camera",enabled)
    private fun setMedia(source:String,enabled:Boolean):Job=scope.launch{
        controls.withLock{
            val active=room?:return@withLock
            if(disposed)return@withLock
            val allowed=if(source=="microphone")mutable.value.canMic else mutable.value.canCamera
            if(enabled&&!allowed)return@withLock
            try{
                val ok=withTimeout(8_000){
                    if(source=="microphone")active.localParticipant.setMicrophoneEnabled(enabled)
                    else active.localParticipant.setCameraEnabled(enabled)
                }
                if(!ok)mutable.value=mutable.value.copy(error="تعذّر تغيير حالة الوسائط.")
                if(!publicationStillAllowed(active)){shutdown(NativeLinkPhase.Failed,"تغيرت صلاحيات النشر.");return@withLock}
                snapshot(active)
            }catch(e:CancellationException){
                if(!disposed)shutdown(NativeLinkPhase.Failed,"انتهت مهلة تعديل الوسائط.")
                throw e
            }catch(_:Exception){mutable.value=mutable.value.copy(error="تعذّر تغيير حالة الوسائط.")}
        }
    }
    fun speakerMuted(muted:Boolean){
        val active=room?:return
        if(disposed)return
        runCatching{active.setSpeakerMute(muted)}
            .onSuccess{mutable.value=mutable.value.copy(speakerMuted=muted)}
            .onFailure{mutable.value=mutable.value.copy(error="تعذّر تغيير صوت الغرفة.")}
    }

    internal fun attach(renderer:TextureViewRenderer,slot:NativeVideoSlot){
        val active=room?:return
        if(disposed||slot !in mutable.value.videoSlots||renderers.containsKey(renderer))return
        try{
            active.initVideoRenderer(renderer)
            slot.track.addRenderer(renderer)
            renderers[renderer]=slot.track
        }catch(_:Exception){runCatching{renderer.release()}}
    }
    internal fun detach(renderer:TextureViewRenderer){
        val track=renderers.remove(renderer)?:return
        runCatching{track.removeRenderer(renderer)}
        runCatching{renderer.release()}
    }
    /** Close locally only. The existing explicit owner-end command stays separate. */
    fun close(){shutdown(NativeLinkPhase.Closed,null)}
    private fun shutdown(phase:NativeLinkPhase,error:String?){
        if(disposed)return
        disposed=true
        snapshotListener?.invoke(null); snapshotListener=null
        mutable.value=NativeLiveMediaState(phase=phase,requiresFreshAdmission=true,error=error)
        renderers.keys.toList().forEach(::detach)
        val active=room;room=null
        runCatching{active?.disconnect()}
        runCatching{active?.release()}
        scope.cancel()
    }
}
