package com.example.nativepoc

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class NativeLiveProtocolTest {
    private val room="fdac3ff1-33a2-4c5f-93cf-78ecf11a7943"
    private val origin="https://api.qa.invalid"
    private val media="wss://sfu.qa.invalid/livekit"
    private val token="synthetic-test-participant-token-no-real-secret"

    private fun config(owner:Boolean=true,mode:String="video",canPublish:Boolean=true)=JSONObject()
        .put("transport","native").put("id",room).put("owner",owner).put("mode",mode).put("user_id",10)
        .put("url",media).put("token",token).put("can_publish",canPublish)
        .put("publish_sources",JSONArray(listOf("microphone","camera","screen_share_audio","screen_share")))

    @Test fun strictTicketAndMediaOriginBeforeCredentialTransfer(){
        assertTrue(trustedNativeTicketUrl(origin,room,origin+nativeRoomPath(room)))
        assertFalse(trustedNativeTicketUrl(origin,room,"https://elsewhere.invalid"+nativeRoomPath(room)))
        assertFalse(trustedNativeTicketUrl(origin,room,origin+nativeRoomPath(room)+"?redirect=1"))
        assertFalse(trustedNativeTicketUrl(origin,room,"http://api.qa.invalid"+nativeRoomPath(room)))
        assertTrue(trustedNativeMediaUrl(media,media))
        assertFalse(trustedNativeMediaUrl(media,"ws://sfu.qa.invalid/livekit"))
        assertFalse(trustedNativeMediaUrl(media,"wss://other.invalid/livekit"))
        assertFalse(trustedNativeMediaUrl(media,"wss://sfu.qa.invalid/other"))
        assertFalse(trustedNativeMediaUrl(media,"wss://x@sfu.qa.invalid/livekit"))
    }

    @Test fun grantIsExactScopedAndRedacted(){
        val grant=decodeNativeGrant(config(),room,true,"video",10,media)
        assertEquals(setOf("microphone","camera"),grant.sources)
        assertFalse(grant.toString().contains(token))
        assertEquals(token,grant.takeToken())
        assertTrue(runCatching{grant.takeToken()}.isFailure)
        assertTrue(runCatching{decodeNativeGrant(config(),room,false,"video",10,media)}.isFailure)
        assertTrue(runCatching{decodeNativeGrant(config(),room,true,"video",11,media)}.isFailure)
        assertTrue(runCatching{decodeNativeGrant(config().put("url","wss://other.invalid"),room,true,"video",10,media)}.isFailure)
    }

    @Test fun viewersAndAudioRoomsCannotAcquireUnapprovedPublication(){
        val viewer=decodeNativeGrant(config(false,"audio",false),room,false,"audio",10,media)
        assertTrue(viewer.sources.isEmpty())
        val host=decodeNativeGrant(config(true,"audio",true),room,true,"audio",10,media)
        assertEquals(setOf("microphone"),host.sources)
        assertTrue(nativePublishSources(JSONObject().put("publish_sources",JSONArray(listOf("microphone")))).isEmpty())
    }
}
