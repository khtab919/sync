package com.example.nativepoc

import java.net.URI
import java.util.UUID
import org.json.JSONObject

/** Compiled only for opt-in debug QA. No participant credential in toString/UI. */
internal class NativeLiveGrant(
    val roomId:String,val mediaUrl:String,private var token:String,
    val owner:Boolean,val mode:String,val userId:Int,val sources:Set<String>
) {
    fun takeToken():String {
        val value=token
        check(value.isNotBlank())
        token=""
        return value
    }
    override fun toString()="NativeLiveGrant(redacted)"
}

internal fun nativeRoomPath(roomId:String):String {
    require(UUID.fromString(roomId).toString()==roomId)
    return "/api/live/$roomId/room"
}

private fun effectivePort(uri:URI)=if(uri.port==-1)443 else uri.port

internal fun trustedNativeTicketUrl(apiOrigin:String,roomId:String,url:String):Boolean=runCatching{
    val base=URI(apiOrigin);val actual=URI(url)
    base.scheme=="https"&&actual.scheme=="https"&&base.host!=null&&base.host.equals(actual.host,true)&&
        base.userInfo==null&&base.rawQuery==null&&base.fragment==null&&
        effectivePort(base)==effectivePort(actual)&&actual.userInfo==null&&actual.rawQuery==null&&actual.fragment==null&&
        actual.rawPath==nativeRoomPath(roomId)
}.getOrDefault(false)

internal fun trustedNativeMediaUrl(approvedUrl:String,url:String):Boolean=runCatching{
    // Exact pre-reviewed staging WSS URL (including gateway path).
    val approved=URI(approvedUrl);val actual=URI(url)
    approved.scheme=="wss"&&actual.scheme=="wss"&&approved.host!=null&&approved.host.equals(actual.host,true)&&
        effectivePort(approved)==effectivePort(actual)&&approved.userInfo==null&&actual.userInfo==null&&
        approved.rawQuery==null&&actual.rawQuery==null&&approved.fragment==null&&actual.fragment==null&&
        approved.rawPath.orEmpty().trimEnd('/')==actual.rawPath.orEmpty().trimEnd('/')
}.getOrDefault(false)

internal fun nativePublishSources(body:JSONObject):Set<String> {
    if(body.opt("can_publish")!=true)return emptySet()
    val raw=body.optJSONArray("publish_sources")?:return emptySet()
    // No screen capture, screen audio or arbitrary data tracks in this POC.
    return (0 until raw.length()).mapNotNull { raw.opt(it) as? String }.filter { it in setOf("microphone","camera") }.toSet()
}

internal fun decodeNativeGrant(
    body:JSONObject,roomId:String,expectedOwner:Boolean,expectedMode:String,expectedUserId:Int,approvedMediaUrl:String
):NativeLiveGrant {
    val mode=body.optString("mode")
    require(body.optString("transport")=="native"&&body.optString("id")==roomId&&mode in setOf("audio","video")&&mode==expectedMode)
    require(body.opt("owner")==expectedOwner&&body.optInt("user_id")==expectedUserId&&expectedUserId>0)
    val media=body.optString("url")
    require(trustedNativeMediaUrl(approvedMediaUrl,media))
    val token=body.optString("token")
    require(token.length in 20..4096&&token.none { it.isWhitespace() })
    val sources=nativePublishSources(body).let { if(mode=="audio")it-"camera" else it }
    return NativeLiveGrant(roomId,media,token,expectedOwner,mode,expectedUserId,sources)
}
