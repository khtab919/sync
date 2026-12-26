package com.example.data.api

import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A closed, deployment-reviewed alias pair; never trust an arbitrary runtime URL. */
internal const val RelaxiaLegacyApiOrigin = "https://relaxia-mobile-production.up.railway.app"
internal const val RelaxiaBrandedApiOrigin = "https://api.relaxiaapp.com"
internal const val RelaxiaLegacyWebsiteHost = "relaxia.space"
internal const val RelaxiaBrandedWebsiteHost = "relaxiaapp.com"

/**
 * Choose exactly once before restoring a saved session. The release gate is set
 * only after DNS/TLS, same deployment and same-origin entry points are verified.
 * If the unauthenticated startup probe fails, use the original service.
 * Never replay an authenticated operation on another host.
 */
internal suspend fun selectRelaxiaApiOrigin(
    configuredOrigin: String,
    brandedDomainVerified: Boolean,
    probe: suspend () -> Boolean = ::probeBrandedRelaxiaApi
): String {
    if (configuredOrigin !in setOf(RelaxiaLegacyApiOrigin, RelaxiaBrandedApiOrigin)) return configuredOrigin
    if (!brandedDomainVerified) return RelaxiaLegacyApiOrigin
    val healthy = try {
        probe()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }
    return if (healthy) RelaxiaBrandedApiOrigin else RelaxiaLegacyApiOrigin
}

/**
 * Both verified production aliases are the same service and DB. Retain the
 * original encrypted-session, inbox, outbox and upload-idempotency namespaces.
 * This does not widen trusted WebView, media or request origins.
 */
internal fun relaxiaStorageScope(origin: String): String =
    if (origin == RelaxiaBrandedApiOrigin) RelaxiaLegacyApiOrigin else origin

internal fun relaxiaWebsiteHost(verified: Boolean): String =
    if (verified) RelaxiaBrandedWebsiteHost else RelaxiaLegacyWebsiteHost

private suspend fun probeBrandedRelaxiaApi(): Boolean = withContext(Dispatchers.IO) {
    val connection = URL("$RelaxiaBrandedApiOrigin/health/").openConnection() as HttpsURLConnection
    try {
        connection.requestMethod = "GET"
        connection.connectTimeout = 2500
        connection.readTimeout = 2500
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.setRequestProperty("Accept", "application/json")
        // Deliberately no session token, no credentials, no redirect following.
        if (connection.responseCode != 200) return@withContext false
        val health = readApiResponseJson(connection.inputStream, 200, 16 * 1024)
        health.optString("status") == "ok" &&
            health.optString("brand") == "Relaxia" &&
            health.optInt("registration_version") >= 6 &&
            health.optInt("calls_version") >= 2 &&
            health.optInt("live_version") >= 2 &&
            health.optInt("upload_version") >= 3
    } finally {
        connection.disconnect()
    }
}
