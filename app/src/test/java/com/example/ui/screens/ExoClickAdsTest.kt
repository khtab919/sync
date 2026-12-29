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
