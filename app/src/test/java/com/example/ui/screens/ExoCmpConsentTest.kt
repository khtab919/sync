package com.example.ui.screens

import org.junit.Assert.*
import org.junit.Test

class ExoCmpConsentTest {
    private val bits="0".repeat(996)+"1"
    private val purpose="1011001001"
    private val tc="CsampleBase64.Asegment"
    private fun check(ready:Boolean=true, showing:Boolean=false, jurisdiction:Int=1, token:String=tc,
        disclosed:String=bits, vendors:String=bits, purposes:String=purpose)=
        exoCmpAllowsPersonalized(ready,showing,jurisdiction,token,disclosed,vendors,purposes)
    @Test fun acceptsOnlyCompleteSnapshot() { assertTrue(check()) }
    @Test fun noConsentNoAds() {
        assertFalse(check(ready=false))
        assertFalse(check(showing=true))
        assertFalse(check(jurisdiction=-1))
        assertFalse(check(jurisdiction=0))
        assertFalse(check(token=""))
        assertFalse(check(token="not a consent string"))
        assertFalse(check(token="CsampleBase64"))
        assertFalse(check(disclosed=""))
        assertFalse(check(vendors="0".repeat(997)))
        assertFalse(check(purposes="1000000000"))
    }
    @Test fun transportCannotRequestRealAdsInReview() { assertFalse(EXO_CMP_TRANSPORT_VERIFIED) }
}
