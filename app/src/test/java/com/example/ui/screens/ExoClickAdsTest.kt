package com.example.ui.screens

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class ExoClickAdsTest {
    private fun allowed()=JSONObject().put("enabled",true).put("provider","exoclick")
        .put("age_verified",false).put("age_status","not_verified").put("eligible",true).put("consent",true).put("policy_version",EXO_CONSENT_VERSION)
        .put("home_zone",6154398).put("reels_zone",6154400)
    @Test fun flagsAndAgeFailClosed(){
        assertFalse(exoPolicy(null).enabled)
        assertFalse(exoPolicy(allowed().put("enabled",false)).enabled)
        assertFalse(exoPolicy(allowed().put("home_zone",1)).enabled)
        assertFalse(exoPolicy(allowed().put("age_verified",true)).enabled)
        assertTrue(exoPolicy(allowed()).enabled)
        assertFalse(exoPolicy(allowed().put("consent",false)).enabled)
        assertFalse(exoPolicy(allowed().put("consent",JSONObject.NULL)).enabled)
        assertFalse(exoPolicy(allowed().put("policy_version","old")).enabled)
        assertFalse(exoPolicy(allowed().put("eligible",false)).enabled)
        assertTrue(exoPolicy(allowed().put("enabled",false).put("consent",JSONObject.NULL)).eligible)
        assertEquals(6,exoPolicy(allowed().put("reels_every",1)).every)
        assertEquals(20,exoPolicy(allowed().put("reels_minimum",1)).minimum)
        assertEquals(120000L,exoPolicy(allowed().put("reels_cooldown_seconds",1)).cooldownMs)
    }
    @Test fun honestSignalsAndSessionCaps(){
        assertTrue(exoHomeHtml().contains("data-ex_av=\"2\""))
        assertTrue(exoHomeHtml().contains("data-block-ad-types=\"101\""))
        assertTrue(EXO_VAST_TAG.endsWith("ex-av=2"))
        val session=ExoClickSession()
        assertTrue(session.takeHome());assertFalse(session.takeHome())
        assertTrue(session.takeReel(1,1,120000))
        assertFalse(session.takeReel(1,120001,120000))
        assertFalse(session.takeReel(2,119999,120000))
        assertTrue(session.takeReel(2,120001,120000))
    }
    @Test fun documentedConsentTransportNoAccountIdentifiers(){
        val sample="CsampleBase64.Asegment" // synthetic, never sent to an ad server
        val payload=exoNativePlacementPayload(sample,"Relaxia-Test/1.0")!!
        val user=payload.getJSONObject("user")
        val gdpr=user.getJSONObject("gdpr")
        assertEquals(1,gdpr.getInt("gdpr"))
        assertEquals(sample,gdpr.getString("consent"))
        assertFalse(user.has("id"))
        assertFalse(user.has("ip"))
        assertFalse(user.has("el"))
        assertFalse(user.has("referer"))
        val zone=payload.getJSONArray("zones").getJSONObject(0)
        assertEquals(EXO_HOME_ZONE,zone.getInt("id"))
        assertEquals("101",zone.getString("block_ad_types"))
        assertEquals(2,zone.getJSONObject("custom_targeting").getInt("ex_av"))
        assertEquals("https://s.magsrv.com/v1/api.php",EXO_NATIVE_PLACEMENT_ENDPOINT)
        assertEquals(EXO_VAST_TAG+"&gdpr=1&gdpr_consent="+sample,exoVastConsentCandidate(sample))
        assertNull(exoNativePlacementPayload(null,"Relaxia-Test/1.0"))
        assertNull(exoNativePlacementPayload("bad-token","Relaxia-Test/1.0"))
        assertNull(exoNativePlacementPayload(sample,""))
        assertNull(exoVastConsentCandidate(null))
        assertNull(exoVastConsentCandidate("CsampleBase64.Asegment&gdpr=0"))
        assertFalse(EXO_CMP_TRANSPORT_VERIFIED)
    }
    @Test fun nativeResponseOnlySingleSafeImageAndVendorLinks(){
        fun item()=JSONObject().put("image","https://cdn.afcdn.net/library/test.jpg")
            .put("url","https://s.magsrv.com/click.php?test=fixture")
            .put("impression","https://s.magsrv.com/cimp.php?test=fixture")
            .put("title","Fixture").put("description","Offline test").put("brand","Sample")
        fun response(ad:JSONObject,zone:Int=EXO_HOME_ZONE,count:Int=1)=JSONObject().put("zones",
            org.json.JSONArray().put(JSONObject().put("idzone",zone).put("type","native_ad")
                .put("data",JSONObject().put("ad_items",org.json.JSONArray().apply{repeat(count){put(ad)}}))))
        val ad=exoNativeCreative(response(item()))!!
        assertEquals("Fixture",ad.title)
        assertEquals("Sample",ad.brand)
        assertNull(exoNativeCreative(null))
        assertNull(exoNativeCreative(response(item(),zone=1)))
        assertNull(exoNativeCreative(response(item(),count=0)))
        assertNull(exoNativeCreative(response(item(),count=2)))
        assertNull(exoNativeCreative(response(item().put("iframe_url","https://example.test"))))
        assertNull(exoNativeCreative(response(item().put("impression","https://magsrv.com.evil.test/cimp.php"))))
        assertNull(exoNativeCreative(response(item().put("image","http://cdn.afcdn.net/library/test.jpg"))))
        assertNull(exoNativeCreative(response(item().put("brand",""))))
    }
    @Test fun organicOrderAndFreeContentOnly(){
        val s=reelFeedSlots(20,emptyList(),6,setOf(6,12,18))
        assertEquals((0..19).toList(),s.filterIsInstance<ReelFeedSlot.Organic>().map{it.index})
        assertEquals(listOf(6,12,18),s.filterIsInstance<ReelFeedSlot.ExoClick>().map{it.after})
        val reel=JSONObject().put("id",1).put("locked",false).put("price_cents",0).put("video_url","https://example.test/p.mp4")
        assertTrue(exoEligibleReel(reel))
        assertFalse(exoEligibleReel(reel.put("price_cents",10)))
        assertFalse(exoEligibleReel(reel.put("price_cents",0).put("owner_only",true)))
    }
}
