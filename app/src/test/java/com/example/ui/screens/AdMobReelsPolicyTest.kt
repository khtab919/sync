package com.example.ui.screens

import org.junit.Assert.*
import org.junit.Test

class AdMobReelsPolicyTest {
    @Test fun disabledOrWrongPublisherDoesNotRequestAnAd() {
        assertNull(confirmedAdUnit(false, ADMOB_NATIVE_UNIT, ADMOB_NATIVE_UNIT, ADMOB_TEST_NATIVE, false, false, true))
        assertNull(confirmedAdUnit(true, "ca-app-pub-5215736620038750/7885630699", ADMOB_NATIVE_UNIT, ADMOB_TEST_NATIVE, false, false, true))
        assertNull(confirmedAdUnit(true, ADMOB_NATIVE_UNIT, ADMOB_NATIVE_UNIT, ADMOB_TEST_NATIVE, false, false, false))
        assertEquals(ADMOB_NATIVE_UNIT, confirmedAdUnit(true, ADMOB_NATIVE_UNIT, ADMOB_NATIVE_UNIT, ADMOB_TEST_NATIVE, false, false, true))
    }
    @Test fun debugRequestsOnlySampleAdsOnNonProductionBackends() {
        assertEquals(ADMOB_TEST_REWARDED, confirmedAdUnit(true, ADMOB_REWARDED_UNIT, ADMOB_REWARDED_UNIT, ADMOB_TEST_REWARDED, true, true, false))
        assertNull(confirmedAdUnit(true, ADMOB_REWARDED_UNIT, ADMOB_REWARDED_UNIT, ADMOB_TEST_REWARDED, true, true, true))
        assertNull(confirmedAdUnit(true, ADMOB_TEST_REWARDED, ADMOB_REWARDED_UNIT, ADMOB_TEST_REWARDED, true, false, false))
        assertNull(confirmedAdUnit(true, ADMOB_TEST_REWARDED, ADMOB_REWARDED_UNIT, ADMOB_TEST_REWARDED, false, true, true))
    }
    @Test fun placementNeedsSixReelsAnotherReelAndReadyAd() {
        assertNull(nearbyReelAdBoundary(3, 12, 0))
        assertEquals(6, nearbyReelAdBoundary(4, 7, 0))
        assertEquals(6, nearbyReelAdBoundary(5, 7, 0))
        assertNull(nearbyReelAdBoundary(5, 6, 0))
        assertNull(nearbyReelAdBoundary(5, 7, 6))
        assertEquals(12, nearbyReelAdBoundary(10, 13, 6))
        assertTrue(reelFeedSlots(8, emptyList(), 6).none { it is ReelFeedSlot.AdMob })
        val slots = reelFeedSlots(8, emptyList(), 6, nativeAfter = 6)
        assertEquals(ReelFeedSlot.AdMob(6), slots[6])
        assertEquals(ReelFeedSlot.Organic(6), slots[7])
        assertTrue(reelFeedSlots(6, emptyList(), 6, nativeAfter = 6).none { it is ReelFeedSlot.AdMob })
    }
}
