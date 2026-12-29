package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import com.example.R

/** Real account, notification and route state; home launchers are provided by the main scaffold. */
@Composable
internal fun RoyalHomeHeader(
    profile:JSONObject, unread:Int, onNotices:()->Unit, onExplore:()->Unit, onProfile:()->Unit,
    onBroadcast:()->Unit, onCreate:()->Unit, onWallet:()->Unit, onSaved:()->Unit,
    onRefresh:()->Unit, onSupport:()->Unit,
    following:Boolean=false, onFollowing:(Boolean)->Unit={}
) {
    val colors=MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    Surface(color=RelaxiaBrandNavy,contentColor=RelaxiaBrandWhite) {
        Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            CompositionLocalProvider(LocalLayoutDirection provides relaxiaLayoutDirection(LocalRelaxiaLanguage.current)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide=maxWidth>=390.dp
            val scale=LocalDensity.current.fontScale
            val roomy=wide&&scale<=1.2f
            val controlSize=48.dp
            Row(Modifier.fillMaxWidth().heightIn(min=50.dp).padding(horizontal=4.dp).testTag("royal-home-header"),
                verticalAlignment=Alignment.CenterVertically) {
                BadgedBox(badge={if(unread>0) Badge{Text(if(unread>99)"99+" else unread.toString())}}){
                    IconButton(onClick=onNotices,modifier=Modifier.size(controlSize)){
                        Icon(Icons.Rounded.Notifications,uiText(R.string.ui_notifications),tint=RelaxiaBrandWhite)
                    }
                }
                Box {
                    IconButton(onClick={menu=true},modifier=Modifier.size(controlSize)){
                        Icon(Icons.Rounded.MoreVert,uiText(R.string.ui_browsing_options),tint=RelaxiaBrandWhite)
                    }
                    DropdownMenu(menu,{menu=false}) {
                        DropdownMenuItem(text={Text(uiText(if(following)R.string.brand_home_for_you else R.string.brand_home_following))},onClick={menu=false;onFollowing(!following)})
                        DropdownMenuItem(text={Text(uiText(R.string.ui_start_live))},leadingIcon={Icon(Icons.Rounded.Sensors,null)},onClick={menu=false;onBroadcast()})
                        DropdownMenuItem(text={Text(uiText(R.string.ui_create))},onClick={menu=false;onCreate()})
                        DropdownMenuItem(text={Text(uiText(R.string.ui_wallet_balance_title))},onClick={menu=false;onWallet()})
                        DropdownMenuItem(text={Text(uiText(R.string.ui_saved))},onClick={menu=false;onSaved()})
                        DropdownMenuItem(text={Text(uiText(R.string.ui_refresh_content))},onClick={menu=false;onRefresh()})
                        DropdownMenuItem(text={Text(uiText(R.string.ui_support_help))},onClick={menu=false;onSupport()})
                    }
                }
                Box(Modifier.weight(1f).testTag("relaxia-home-brand")) {
                    val showWordmark=scale<=1.2f && maxWidth>=360.dp
                    RelaxiaBrandLockup(onNavy=true,markSize=if(roomy)26.dp else 22.dp,
                        wordSize=if(roomy)15.sp else 13.sp,showWordmark=showWordmark)
                }
                Surface(onClick=onExplore,shape=RoundedCornerShape(20.dp),color=RelaxiaBrandWhite,contentColor=RelaxiaBrandNavy,
                    modifier=Modifier.widthIn(min=56.dp,max=92.dp).heightIn(min=48.dp)){
                    Row(Modifier.padding(horizontal=5.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(2.dp)){
                        Text(uiText(R.string.brand_home_explore),fontSize=if(roomy)13.sp else 11.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis,color=RelaxiaBrandNavy)
                    }
                }
                Spacer(Modifier.width(3.dp))
                val myAccount=uiText(R.string.ui_my_account)
                val name=profile.publicAccountName().ifBlank{myAccount}
                Row(Modifier.width(if(roomy)96.dp else 78.dp).heightIn(min=48.dp).clickable(onClick=onProfile).semantics{contentDescription="$myAccount: $name"}.padding(start=4.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                    Text(name,Modifier.weight(1f),fontSize=11.sp,fontWeight=FontWeight.SemiBold,color=RelaxiaBrandWhite,maxLines=1,overflow=TextOverflow.Ellipsis)
                    ReferenceAvatar(name,profile.optInt("selected_frame"),30,profile.optString("avatar_url"))
                }
            }
            }
            }
            HorizontalDivider(color=RelaxiaBrandWhite.copy(alpha=.20f))
        }
    }
}

/** Until the backend advertises a safe derivative explicitly, paid reel previews are not loaded
 * by the Home grid (legacy custom paid covers may be originals). All reels remain reachable by ID
 * in their existing admission/paywall route; free previews are safe server-issued public content. */
internal fun homeCoveredReels(rows:List<JSONObject>):List<JSONObject> = rows.filter {
    !it.optBoolean("owner_only") && it.positiveServerId("id") != null &&
        it.optString("preview_url").startsWith("https://") &&
        ((!it.optBoolean("locked") && it.optInt("price_cents",-1)==0) ||
            it.optBoolean("preview_safe"))
}.distinctBy { it.optInt("id") }

@Composable
internal fun ServerHomeReelCovers(
    rows:List<JSONObject>, onOpenReel:(Int)->Unit, onOpenAll:()->Unit,
    following:Boolean=false,
    loading:Boolean=false, unavailable:Boolean=false,
    image:@Composable (String,Modifier)->Unit={url,modifier->ReferenceImage(url,modifier)}
) {
    val covered=homeCoveredReels(rows).take(3)
    Column(Modifier.fillMaxWidth().padding(horizontal=10.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min=44.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(if(following) "ريلز أتابعها" else "ريلز مقترحة",Modifier.weight(1f),
                style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,
                maxLines=2,overflow=TextOverflow.Ellipsis)
            HomeReelBrowse(onOpenAll)
        }
        if(covered.isEmpty()) {
            val label=when {
                loading -> "جارٍ تحميل الريلز…"
                unavailable -> "تعذّر تحميل الريلز"
                rows.isEmpty() -> "لا توجد ريلز مقترحة الآن"
                else -> "معاينات الريلز غير متاحة الآن"
            }
            Text(label,Modifier.fillMaxWidth().padding(start=4.dp,bottom=6.dp),
                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines=2,overflow=TextOverflow.Ellipsis)
        } else BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cardWidth=(maxWidth-8.dp)/3
            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                covered.forEach { clip ->
                    val id=clip.getInt("id")
                    val label=clip.optString("caption").ifBlank { clip.publicAccountName("owner_name") }
                    Box(Modifier.width(cardWidth).aspectRatio(1f).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .testTag("home-reel-cover-$id").clickable { onOpenReel(id) }
                        .semantics { contentDescription=label }) {
                        image(clip.optString("preview_url"),Modifier.matchParentSize())
                        Icon(if(clip.optBoolean("locked")) Icons.Rounded.Lock else Icons.Rounded.PlayArrow,
                            if(clip.optBoolean("locked"))"ريلز مدفوع" else "تشغيل",
                            Modifier.align(Alignment.Center).size(32.dp).background(Color(0x990F2342),CircleShape),tint=Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeReelBrowse(onOpenAll:()->Unit){
    TextButton(onClick=onOpenAll,modifier=Modifier.heightIn(min=48.dp).semantics{contentDescription="عرض الكل"},
        contentPadding=PaddingValues(horizontal=6.dp)){
        Text("عرض الكل",fontSize=12.sp,maxLines=1,fontWeight=FontWeight.SemiBold)
    }
}
