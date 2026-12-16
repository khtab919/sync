package com.example.ui.screens

import java.net.URI

internal data class ReelSponsor(
    val id: String,
    val title: String,
    val description: String,
    val image: String?,
    val landing: String?,
)

internal sealed interface ReelFeedSlot {
    data class Organic(val index: Int) : ReelFeedSlot
    data class AdMob(val after: Int) : ReelFeedSlot
    data class Sponsored(val after: Int, val campaign: ReelSponsor) : ReelFeedSlot
}

internal fun secureSponsorUrl(raw: String): String? =
    runCatching { URI(raw) }.getOrNull()
        ?.takeIf { it.scheme.equals("https", ignoreCase = true) && it.host != null && it.userInfo == null }
        ?.toASCIIString()

internal fun reelFeedSlots(count: Int, campaigns: List<ReelSponsor>, interval: Int, nativeAfter: Int? = null): List<ReelFeedSlot> =
    buildList {
        val spacing = interval.coerceAtLeast(4)
        for (index in 0 until count) {
            add(ReelFeedSlot.Organic(index))
            val position = index + 1
            if (position == nativeAfter && position < count) {
                add(ReelFeedSlot.AdMob(position))
            } else if (campaigns.isNotEmpty() && position < count && position % spacing == 0) {
                add(ReelFeedSlot.Sponsored(position, campaigns[(position / spacing - 1) % campaigns.size]))
            }
        }
    }
