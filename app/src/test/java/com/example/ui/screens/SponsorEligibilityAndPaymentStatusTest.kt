package com.example.ui.screens

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Parser/financial presentation only, no network, ad impression or payment calls. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class SponsorEligibilityAndPaymentStatusTest {
    private val origin="https://fixture.invalid"
    private fun card()=JSONObject().put("id","synthetic").put("title","Test fixture")
        .put("approved",true).put("image_url","$origin/creative").put("landing_url","$origin/details")
    private fun placement()=JSONObject().put("enabled",true).put("approved",true)
        .put("provider","first_party").put("every",1).put("cards",JSONArray().put(card()))

    @Test fun noExplicitApprovalNoCampaignAndNoThirdParty(){
        assertTrue(approvedFirstPartyPlacement(null,origin).campaigns.isEmpty())
        assertTrue(approvedFirstPartyPlacement(placement().put("enabled",false),origin).campaigns.isEmpty())
        assertTrue(approvedFirstPartyPlacement(placement().put("approved",false),origin).campaigns.isEmpty())
        assertTrue(approvedFirstPartyPlacement(placement().put("enabled","true"),origin).campaigns.isEmpty())
        for(provider in listOf("exoclick","admob","","unknown")){
            assertTrue(approvedFirstPartyPlacement(placement().put("provider",provider),origin).campaigns.isEmpty())
        }
        assertTrue(approvedFirstPartyPlacement(placement().put("cards",JSONArray().put(card().put("approved",false))),origin).campaigns.isEmpty())
    }

    @Test fun firstPartyOnlyAndNoCredentialOrNonStandardPortOrEmptyCreative(){
        val result=approvedFirstPartyPlacement(placement(),origin)
        assertEquals(1,result.campaigns.size);assertEquals(6,result.interval)
        assertEquals("$origin/creative",result.campaigns.single().image)
        assertEquals("$origin/details",result.campaigns.single().landing)
        for(url in listOf("https://other.invalid/a","https://user@fixture.invalid/a",
            "https://fixture.invalid:444/a","http://fixture.invalid/a","https:///bad")){
            val invalid=card().put("image_url",url).put("landing_url",url)
            assertTrue(approvedFirstPartyPlacement(
                placement().put("cards",JSONArray().put(invalid)),origin).campaigns.isEmpty())
        }
    }

    @Test fun creditedDoesNotOverrideFinancialReview(){
        val confirmed=JSONObject().put("credited",true).put("status","paid")
        assertTrue(gatewayCreditConfirmed(confirmed))
        for(status in listOf("review_required","refunded","disputed","provider_review","dispatch_review")){
            val review=JSONObject().put("credited",true).put("status",status)
            assertTrue(gatewayReviewNeeded(review));assertFalse(gatewayCreditConfirmed(review))
        }
        assertFalse(gatewayCreditConfirmed(JSONObject(confirmed.toString()).put("review_required",true)))
        assertFalse(gatewayCreditConfirmed(JSONObject().put("credited",false)))
        assertFalse(gatewayCreditConfirmed(JSONObject().put("credited","true")))
    }
}
