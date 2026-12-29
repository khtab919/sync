package com.example.ui.screens

import java.net.URI
import org.json.JSONObject

internal data class ReelSponsor(
    val id: String,
    val title: String,
    val description: String,
    val image: String?,
    val landing: String?,
)

internal sealed interface ReelFeedSlot {
    data class Organic(val index: Int) : ReelFeedSlot
    data class Sponsored(val after: Int, val campaign: ReelSponsor) : ReelFeedSlot
    data class ExoClick(val after:Int) : ReelFeedSlot
}

internal fun secureSponsorUrl(raw: String): String? =
    runCatching { URI(raw) }.getOrNull()
        ?.takeIf { it.scheme.equals("https", ignoreCase = true) && it.host != null && it.userInfo == null && it.port in listOf(-1,443) }
        ?.toASCIIString()

internal data class SponsorPlacement(val interval:Int=6,val campaigns:List<ReelSponsor> = emptyList())

/** Dormant first-party contract only. No third-party SDK, real ad requests or
 * rewards are added here. A placement must be explicitly enabled and reviewed.
 * Creative and click URLs stay on the exact authenticated app origin. */
internal fun approvedFirstPartyPlacement(placement:JSONObject?,origin:String):SponsorPlacement {
    if(placement==null || placement.opt("enabled") != true || placement.opt("approved") != true ||
        placement.optString("provider") != "first_party")return SponsorPlacement()
    val base=secureSponsorUrl(origin)?.let{URI(it)}?:return SponsorPlacement()
    fun sameOrigin(raw:String):String?{
        val safe=secureSponsorUrl(raw)?:return null
        val url=URI(safe)
        return safe.takeIf{url.host.equals(base.host,true)&&
            (if(url.port==-1)443 else url.port)==(if(base.port==-1)443 else base.port)}
    }
    val cards=placement.optJSONArray("cards")?:return SponsorPlacement()
    val campaigns=buildList{
        for(i in 0 until cards.length().coerceAtMost(20)){
            val card=cards.optJSONObject(i)?:continue
            if(card.opt("approved") != true)continue
            val id=card.optString("id").trim().take(80)
            val title=card.optString("title").trim().take(100)
            if(id.isBlank()||title.isBlank())continue
            val image=sameOrigin(card.optString("image_url"))
            val landing=sameOrigin(card.optString("landing_url"))
            if(image==null&&landing==null)continue
            add(ReelSponsor(id,title,card.optString("description").take(420),image,landing))
        }
    }.distinctBy{it.id}
    return SponsorPlacement(placement.optInt("every",6).coerceIn(6,30),campaigns)
}

internal fun reelFeedSlots(count: Int, campaigns: List<ReelSponsor>, interval: Int, exoAfter: Set<Int> = emptySet()): List<ReelFeedSlot> =
    buildList {
        val spacing = interval.coerceAtLeast(4)
        for (index in 0 until count) {
            add(ReelFeedSlot.Organic(index))
            val position = index + 1
            if(position in exoAfter && position < count) add(ReelFeedSlot.ExoClick(position))
            else if (campaigns.isNotEmpty() && position < count && position % spacing == 0) {
                add(ReelFeedSlot.Sponsored(position, campaigns[(position / spacing - 1) % campaigns.size]))
            }
        }
    }
