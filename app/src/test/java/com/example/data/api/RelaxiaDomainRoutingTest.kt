package com.example.data.api

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RelaxiaDomainRoutingTest {
    @Test fun gateOffNeverProbesAndRetainsLegacy() = runBlocking {
        for (configured in listOf(RelaxiaLegacyApiOrigin, RelaxiaBrandedApiOrigin)) {
            assertEquals(RelaxiaLegacyApiOrigin, selectRelaxiaApiOrigin(configured, false) {
                fail("Unverified alias must never be probed")
                true
            })
        }
    }

    @Test fun gateOnUsesExactlyOneStartupProbeAndPrefersBrandedAlias() = runBlocking {
        var probes = 0
        assertEquals(RelaxiaBrandedApiOrigin, selectRelaxiaApiOrigin(RelaxiaLegacyApiOrigin, true) {
            probes++
            true
        })
        assertEquals(1, probes)
    }

    @Test fun unavailableDomainFallsBackBeforeAuthenticatedUi() = runBlocking {
        assertEquals(RelaxiaLegacyApiOrigin, selectRelaxiaApiOrigin(RelaxiaLegacyApiOrigin, true) { false })
        assertEquals(RelaxiaLegacyApiOrigin, selectRelaxiaApiOrigin(RelaxiaBrandedApiOrigin, true) {
            throw java.net.UnknownHostException("Synthetic DNS failure")
        })
    }

    @Test fun fixtureOriginsAndSimilarDomainsAreNeverRewrittenOrProbed() = runBlocking {
        for (origin in listOf("", "https://qa.invalid", "https://api.relaxiaapp.com.evil.invalid",
            "https://api.relaxiaapp.com:444", "https://www.relaxiaapp.com")) {
            assertEquals(origin, selectRelaxiaApiOrigin(origin, true) {
                fail("Only exact production aliases may be probed")
                true
            })
        }
    }

    @Test fun cancellationIsNotAnOriginFailure() {
        try {
            runBlocking {
                selectRelaxiaApiOrigin(RelaxiaLegacyApiOrigin, true) { throw CancellationException("fixture") }
            }
            fail("Cancellation must propagate")
        } catch (_: CancellationException) { }
    }

    @Test fun productionStorageAliasRetainsExistingScopeButOtherOriginsStayIsolated() {
        assertEquals(RelaxiaLegacyApiOrigin, relaxiaStorageScope(RelaxiaBrandedApiOrigin))
        assertEquals(RelaxiaLegacyApiOrigin, relaxiaStorageScope(RelaxiaLegacyApiOrigin))
        assertEquals("https://qa.invalid", relaxiaStorageScope("https://qa.invalid"))
        assertEquals("https://api.relaxiaapp.com:444", relaxiaStorageScope("https://api.relaxiaapp.com:444"))
    }

    @Test fun websiteGateIsIndependentAndHasNoServerFallback() {
        assertEquals("relaxia.space", relaxiaWebsiteHost(false))
        assertEquals("relaxiaapp.com", relaxiaWebsiteHost(true))
    }
}
