package com.example.ui.screens

import com.example.nativepoc.NativeLinkPhase
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NativeStageQaContractTest {
    private val policy=NativeStageQaPolicy("https://qa.example.invalid","wss://media.example.invalid",
        "01234567-89ab-cdef-0123-456789abcdef",10,10,setOf(10,11))
    private fun fixture()=JSONObject("""{
      "id":"01234567-89ab-cdef-0123-456789abcdef","owner_id":10,"owner":true,
      "admitted":true,"private":false,"password_protected":false,"invite_only":false,
      "price_cents":0,"payment_status":"free","status":"starting","mode":"audio",
      "current_role":"host","title":"Fixture","max_speakers":3,
      "room_settings":{"chat_enabled":true,"locked_seat_numbers":[2]},
      "speakers":[{"user_id":10,"name":"Host fixture","identity":"host-10","owner":true,"selected_frame":110},
                  {"user_id":11,"name":"Guest fixture","identity":"100","owner":false,"seat_number":1}],
      "comments":[{"id":42,"user_id":11,"name":"Guest fixture","text":"Synthetic"}]
    }""")
    @Test fun canonicalSeatAndNoInventedViewerCount(){
        val view=decodeNativeStageQa(fixture(),policy)
        assertEquals("host-10",view.hostSid)
        assertEquals(110,view.host.selectedFrame)
        assertEquals(null,view.viewerCount)
        assertEquals("100",view.seats[1].sdkIdentity)
        assertTrue(view.seats[2].seat.locked)
        assertEquals(42.toString(),view.comments.single().id)
    }
    @Test fun rejectsPaidAndNonFixtureRooms(){
        for(field in listOf("private","invite_only","password_protected")){
            assertTrue(runCatching { decodeNativeStageQa(fixture().put(field,true),policy) }.isFailure)
        }
        assertTrue(runCatching { decodeNativeStageQa(fixture().put("payment_status","settled"),policy) }.isFailure)
        assertTrue(runCatching { decodeNativeStageQa(fixture().put("owner_id",999),policy) }.isFailure)
        assertTrue(runCatching { decodeNativeStageQa(fixture().put("admitted",false),policy) }.isFailure)
        for (host in listOf("relaxia.space","relaxiaapp.com","www.relaxiaapp.com","api.relaxiaapp.com")) {
            assertTrue(runCatching { policy.copy(origin="https://$host") }.isFailure)
        }
    }
    @Test fun rejectsUnlistedSpeakerAndRole(){
        val payload=fixture();payload.getJSONArray("speakers").getJSONObject(1).put("user_id",999)
        assertTrue(runCatching { decodeNativeStageQa(payload,policy) }.isFailure)
        assertTrue(runCatching { decodeNativeStageQa(fixture().put("current_role","super_admin"),policy) }.isFailure)
    }
    @Test fun signalingIsNotProofOfLiveStatus(){
        assertEquals(NativeStageLink.Connecting,nativeQaLink("starting",NativeLinkPhase.SignalingConnected))
        assertEquals(NativeStageLink.Active,nativeQaLink("active",NativeLinkPhase.SignalingConnected))
        assertEquals(NativeStageLink.Offline,nativeQaLink("active",NativeLinkPhase.Failed))
    }

    @Test fun catalogAndSettledRowsUseOnlyServerMetadata(){
        val body=fixture().put("gifts_enabled",true)
        body.put("gift_catalog",org.json.JSONArray("""[
          {"code":"gift_heart","name":"قلب","price_cents":17,"icon_url":"/static/core/gifts/icons/gift_heart.webp","animation_url":"/static/core/gifts/animations/gift_heart.webp","category":"luxury"},
          {"code":"gift_star","name":"نجمة","price_cents":"99","icon_url":"https://evil.invalid/a.webp"},
          {"code":"demo_fake","name":"وهمي","price_cents":10}
        ]"""))
        body.put("confirmed_gift_chat",org.json.JSONArray("""[
          {"id":31,"settled":true,"sender_id":11,"recipient_id":10,"code":"gift_heart","name":"قلب","combo_count":2,"created_at_ms":1000,
           "sender_identity":{"user_id":11,"name":"Guest fixture","selected_frame":120,"avatar_url":"/media/fixture.webp"}},
          {"id":32,"settled":false,"sender_id":11,"recipient_id":10,"code":"gift_heart","name":"قلب","combo_count":1,"created_at_ms":2000,
           "sender_identity":{"user_id":11,"name":"Guest fixture"}}
        ]"""))
        val view=decodeNativeStageQa(body,policy)
        assertEquals(1,view.giftCatalog.size);assertEquals(17L,view.giftCatalog.single().coinPrice)
        assertEquals("https://qa.example.invalid/static/core/gifts/icons/gift_heart.webp",view.giftCatalog.single().previewUrl)
        assertEquals(1,view.confirmedGiftChat.size);val gift=view.confirmedGiftChat.single()
        assertEquals("31",gift.eventId);assertEquals(2,gift.quantity);assertEquals(120,gift.from.selectedFrame)
        assertEquals("https://qa.example.invalid/media/fixture.webp",gift.from.avatarUrl)
        assertFalse(gift.synthetic)
        assertTrue(decodeNativeStageQa(fixture().put("gift_events",body.getJSONArray("confirmed_gift_chat")),policy).confirmedGiftChat.isEmpty())
    }
}
