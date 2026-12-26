package com.example.ui.screens

import com.example.nativepoc.NativeLinkPhase
import java.net.URI
import java.util.UUID
import org.json.JSONObject

/** Developer-provided allowlist for an isolated, FREE synthetic staging room.
 * Not constructible from production navigation, deep links, or remote flags. */
internal data class NativeStageQaPolicy(
    val origin: String, val mediaUrl: String, val roomId: String,
    val actorId: Int, val hostId: Int, val syntheticIds: Set<Int>
) {
    init {
        val url=URI(origin); val media=URI(mediaUrl)
        require(url.scheme=="https" && !url.host.isNullOrBlank() && url.rawPath.isNullOrEmpty() &&
            url.userInfo==null && url.rawQuery==null && url.fragment==null)
        require(url.host.lowercase() !in setOf("relaxia.space","www.relaxia.space","relaxia-mobile-production.up.railway.app","relaxiaapp.com","www.relaxiaapp.com","api.relaxiaapp.com"))
        require(media.scheme=="wss" && !media.host.isNullOrBlank() &&
            media.userInfo==null && media.rawQuery==null && media.fragment==null)
        require(UUID.fromString(roomId).toString()==roomId && actorId>0 && hostId>0 &&
                actorId in syntheticIds && hostId in syntheticIds && syntheticIds.all { it>0 })
    }
}

/** Only canonical server metadata becomes UI state; never infer participant from list position. */
internal data class NativeQaProjection(
    val host: NativeStageIdentity, val title: String, val status: String, val mode: NativeStageMode,
    val viewerCount: Int?, val comments: List<NativeStageComment>, val seats: List<NativeQaSeat>,
    val hostSid: String, val opponentSid: String?, val battle: NativeStageBattle?, val chatEnabled: Boolean,
    val giftCatalog:List<NativeStageGift> = emptyList(),val confirmedGiftChat:List<NativeStageGiftAnnouncement> = emptyList()
)
internal data class NativeQaSeat(val seat: NativeStageSeat, val sdkIdentity: String?)
private fun JSONObject.intOrNull(key: String): Int? =
    (opt(key) as? Number)?.toLong()?.takeIf { it in 0..Int.MAX_VALUE.toLong() }?.toInt()
private fun JSONObject.items(key: String): List<JSONObject> = optJSONArray(key)?.let { array ->
    (0 until minOf(array.length(),100)).mapNotNull(array::optJSONObject)
} ?: emptyList()
private fun JSONObject.identity(policy: NativeStageQaPolicy): NativeStageIdentity? {
    val id=intOrNull("user_id")?.takeIf { it in policy.syntheticIds } ?: return null
    val name=optString("name").trim().take(80).takeIf(String::isNotBlank) ?: return null
    // No external avatar fetch in isolated QA: fixture only synthetic names/frames.
    return NativeStageIdentity(id,name,"",intOrNull("selected_frame")?:0,intOrNull("level"),opt("identity_verified")==true)
}
private fun JSONObject.longPositive(key:String):Long? =
    (opt(key) as? Number)?.let{n->if(n is Int||n is Long)n.toLong().takeIf{it>0}else null}
private fun nativeQaAsset(raw:String,policy:NativeStageQaPolicy,exactPath:String?=null):String = runCatching{
    if(raw.isBlank()||raw.contains("..")||raw.contains("%2e",true)||raw.contains("\\"))return@runCatching ""
    val base=URI(policy.origin);val uri=base.resolve(URI(raw))
    if(uri.scheme!="https"||!uri.host.equals(base.host,true)||uri.port!=base.port||
        uri.userInfo!=null||uri.rawQuery!=null||uri.rawFragment!=null||uri.normalize()!=uri)return@runCatching ""
    val path=uri.path.orEmpty()
    if(exactPath!=null&&path!=exactPath)return@runCatching ""
    if(exactPath==null&&!path.startsWith("/media/")&&!path.startsWith("/static/"))return@runCatching ""
    uri.toASCIIString()
}.getOrDefault("")
internal fun nativeQaGiftCatalog(body:JSONObject,policy:NativeStageQaPolicy):List<NativeStageGift>{
    val roomAllows=body.opt("gifts_enabled")==true
    return body.items("gift_catalog").mapNotNull{row->
        val code=row.optString("code").takeIf{it.matches(Regex("gift_[a-z0-9_]{1,27}"))}?:return@mapNotNull null
        val title=row.optString("name").trim().take(80).takeIf(String::isNotBlank)?:return@mapNotNull null
        val price=row.longPositive("price_cents")?.takeIf{it<=1_000_000}?:return@mapNotNull null
        // Only the currently returned server-approved public catalog; no client price invention.
        val category=when(row.optString("category")){"luxury","depth"->"فاخرة";"heart","love"->"حب";"burst","firework","celebration"->"احتفال";else->"أخرى"}
        NativeStageGift(code,title,price,nativeQaAsset(row.optString("icon_url"),policy,"/static/core/gifts/icons/$code.webp"),
            available=roomAllows,category=category,
            animationUrl=nativeQaAsset(row.optString("animation_url"),policy,"/static/core/gifts/animations/$code.webp"))
    }.distinctBy{it.id}.take(100)
}
internal fun nativeQaConfirmedGiftChat(body:JSONObject,policy:NativeStageQaPolicy,catalog:List<NativeStageGift>):List<NativeStageGiftAnnouncement>{
    // Never infer confirmation from legacy gift_events or local command responses.
    return body.items("confirmed_gift_chat").mapNotNull{row->
        if(row.opt("settled")!=true)return@mapNotNull null
        val id=row.longPositive("id")?.toString()?:return@mapNotNull null
        val sender=row.intOrNull("sender_id")?.takeIf{it in policy.syntheticIds}?:return@mapNotNull null
        val recipient=row.intOrNull("recipient_id")?.takeIf{it in policy.syntheticIds&&it!=sender}?:return@mapNotNull null
        val canonical=row.optJSONObject("sender_identity")?:return@mapNotNull null
        val face=canonical.identity(policy)?.takeIf{it.accountId==sender}?:return@mapNotNull null
        val code=row.optString("code").takeIf{it.matches(Regex("[a-z0-9_]{1,32}"))}?:return@mapNotNull null
        val name=row.optString("name").trim().take(80).takeIf(String::isNotBlank)?:return@mapNotNull null
        val count=row.longPositive("combo_count")?.takeIf{it<=99}?.toInt()?:return@mapNotNull null
        val time=row.longPositive("created_at_ms")?:return@mapNotNull null
        NativeStageGiftAnnouncement(id,face.copy(avatarUrl=nativeQaAsset(canonical.optString("avatar_url"),policy)),
            recipient,code,name,count,time,catalog.firstOrNull{it.id==code}?.previewUrl.orEmpty())
    }.distinctBy{it.eventId}.takeLast(40)
}
internal fun decodeNativeStageQa(body: JSONObject, policy: NativeStageQaPolicy): NativeQaProjection {
    require(body.optString("id")==policy.roomId && body.intOrNull("owner_id")==policy.hostId &&
            body.opt("owner")== (policy.actorId==policy.hostId) &&
            body.opt("admitted")==true && body.opt("private")==false &&
            body.opt("password_protected")==false && body.opt("invite_only")==false &&
            body.intOrNull("price_cents")==0 && body.optString("payment_status")=="free")
    val status=body.optString("status")
    require(status in setOf("starting","active","reconnecting"))
    val mode=body.optString("mode")
    require(mode in setOf("audio","video"))
    require(body.optString("current_role") == if(policy.actorId==policy.hostId) "host" else "viewer")
    val hostSid="host-${policy.hostId}"
    val allSpeakers=body.items("speakers")
    val identities=allSpeakers.map { it.identity(policy) ?: error("non_fixture_speaker") }
    require(identities.map { it.accountId }.distinct().size == identities.size)
    val hostIndex=allSpeakers.indexOfFirst { it.optString("identity")==hostSid && it.opt("owner")==true }
    require(hostIndex>=0 && identities[hostIndex].accountId==policy.hostId)
    val host=identities[hostIndex]
    val settings=body.optJSONObject("room_settings") ?: error("room_settings_required")
    val lockArray=settings.optJSONArray("locked_seat_numbers")
    val locked=if(lockArray==null) emptySet() else (0 until lockArray.length()).map { lockArray.optInt(it,-1) }.toSet()
    val guests=allSpeakers.mapIndexedNotNull { i, row ->
        if(i==hostIndex) null else {
            val seat=row.intOrNull("seat_number")?.takeIf { it in 1..8 } ?: error("seat_missing")
            val sid=row.optString("identity").takeIf { it.matches(Regex("[1-9][0-9]{0,18}")) } ?: error("seat_identity_missing")
            NativeQaSeat(NativeStageSeat(seat,identities[i],microphoneMuted=row.opt("forced_mic_mute")==true,locked=seat in locked),sid)
        }
    }
    require(guests.map { it.seat.index }.distinct().size==guests.size &&
            guests.map { it.sdkIdentity }.distinct().size==guests.size)
    val seats=listOf(NativeQaSeat(NativeStageSeat(0,host,host=true),hostSid))+
        (1 until (body.intOrNull("max_speakers")?:1).coerceIn(1,9)).map { seat ->
            guests.firstOrNull { it.seat.index==seat } ?: NativeQaSeat(NativeStageSeat(seat,null,locked=seat in locked),null)
        }
    val comments=body.items("comments").takeLast(40).map { row ->
        val person=row.identity(policy)?:error("non_fixture_comment")
        val id=row.optString("id").takeIf { it.matches(Regex("[1-9][0-9]{0,18}")) } ?: error("comment_id")
        NativeStageComment(id,person,row.optString("text").take(300),row.longPositive("created_at_ms"))
    }.distinctBy { it.id }
    // A PK display requires a canonical same-room opponent identity and ledger
    // scores. No local countdown inferred from device time; no PK command here.
    val pk=body.optJSONObject("pk")?.takeIf { mode=="video" && it.opt("active")==true }
    val teams=pk?.optJSONArray("teams")
    val opponent=if(teams?.length()==2 && teams.optJSONArray(0)?.length()==1 &&
        teams.optJSONArray(0)?.optInt(0)==policy.hostId && teams.optJSONArray(1)?.length()==1)
        guests.singleOrNull { it.seat.identity?.accountId==teams.optJSONArray(1)?.optInt(0) } else null
    val scores=pk?.optJSONArray("scores")
    val battle=opponent?.let { NativeStageBattle(it.seat.identity,
        (scores?.opt(0) as? Number)?.toLong()?.takeIf { n->n>=0 },
        (scores?.opt(1) as? Number)?.toLong()?.takeIf { n->n>=0 },null) }
    val catalog=nativeQaGiftCatalog(body,policy)
    return NativeQaProjection(host,body.optString("title").take(120),status,
        if(mode=="audio") NativeStageMode.Voice else if(battle!=null) NativeStageMode.Battle else NativeStageMode.Video,
        body.intOrNull("viewers"),comments,seats,hostSid,opponent?.sdkIdentity,battle,
        settings.opt("chat_enabled")==true,catalog,nativeQaConfirmedGiftChat(body,policy,catalog))
}
internal fun nativeQaLink(status:String?,phase:NativeLinkPhase):NativeStageLink = when(phase) {
    NativeLinkPhase.Closed,NativeLinkPhase.Failed -> NativeStageLink.Offline
    NativeLinkPhase.Reconnecting -> NativeStageLink.Reconnecting
    NativeLinkPhase.SignalingConnected -> when(status) {
        "active" -> NativeStageLink.Active
        "reconnecting" -> NativeStageLink.Reconnecting
        else -> NativeStageLink.Connecting
    }
    else -> NativeStageLink.Connecting
}
