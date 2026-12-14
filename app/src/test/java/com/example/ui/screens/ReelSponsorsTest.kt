package com.example.ui.screens

import org.junit.Assert.*
import org.junit.Test

class ReelSponsorsTest {
    private val a = ReelSponsor("a", "A", "", null, null)
    private val b = ReelSponsor("b", "B", "", null, null)

    @Test fun campaignsInterleaveWithoutChangingOrganicOrderOrAppendingAnAd() {
        val slots = reelFeedSlots(13, listOf(a, b), 6)
        assertEquals((0..12).toList(), slots.filterIsInstance<ReelFeedSlot.Organic>().map { it.index })
        assertEquals(ReelFeedSlot.Sponsored(6, a), slots[6])
        assertEquals(ReelFeedSlot.Sponsored(12, b), slots[13])
        assertEquals(ReelFeedSlot.Organic(12), slots.last())
    }

    @Test fun emptyCampaignsAreOrganicAndPagingDoesNotShiftEarlierAds() {
        assertTrue(reelFeedSlots(12, emptyList(), 6).all { it is ReelFeedSlot.Organic })
        assertEquals(reelFeedSlots(11, listOf(a), 6), reelFeedSlots(20, listOf(a), 6).take(12))
        assertTrue(reelFeedSlots(6, listOf(a), 6).none { it is ReelFeedSlot.Sponsored })
        assertEquals(4, reelFeedSlots(8, listOf(a), 0).indexOfFirst { it is ReelFeedSlot.Sponsored })
    }

    @Test fun linksRequireHttpsWithHostAndNoEmbeddedCredentials() {
        assertEquals("https://example.com/p", secureSponsorUrl("https://example.com/p"))
        listOf("http://example.com", "//example.com", "javascript:alert(1)", "https://x@example.com", "https:///file")
            .forEach { assertNull(secureSponsorUrl(it)) }
    }
}
