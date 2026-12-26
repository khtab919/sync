package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

/** Real account, notification and route state; no fixed broadcast FAB in the home feed. */
@Composable
internal fun RoyalHomeHeader(
    profile:JSONObject, unread:Int, onNotices:()->Unit, onExplore:()->Unit, onProfile:()->Unit,
    onBroadcast:()->Unit, onCreate:()->Unit, onWallet:()->Unit, onSaved:()->Unit,
    onRefresh:()->Unit, onSupport:()->Unit
) {
    val colors=MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    Surface(color=colors.background) {
        Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide=maxWidth>=390.dp
            val tiny=maxWidth<350.dp
            val controlSize=if(wide)46.dp else if(tiny)36.dp else 42.dp
            Row(Modifier.fillMaxWidth().heightIn(min=54.dp).padding(horizontal=4.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Box {
                    IconButton(onClick={menu=true},modifier=Modifier.size(controlSize)){
                        Icon(Icons.Rounded.MoreVert,"خيارات التصفح",tint=colors.primary)
                    }
                    DropdownMenu(menu,{menu=false}) {
                        DropdownMenuItem(text={Text("ابدأ بث")},leadingIcon={Icon(Icons.Rounded.Sensors,null)},onClick={menu=false;onBroadcast()})
                        DropdownMenuItem(text={Text("إنشاء محتوى")},onClick={menu=false;onCreate()})
                        DropdownMenuItem(text={Text("المحفظة والرصيد")},onClick={menu=false;onWallet()})
                        DropdownMenuItem(text={Text("المحفوظات")},onClick={menu=false;onSaved()})
                        DropdownMenuItem(text={Text("تحديث المحتوى")},onClick={menu=false;onRefresh()})
                        DropdownMenuItem(text={Text("الدعم والمساعدة")},onClick={menu=false;onSupport()})
                    }
                }
                BadgedBox(badge={if(unread>0) Badge{Text(if(unread>99)"99+" else unread.toString())}}){
                    IconButton(onClick=onNotices,modifier=Modifier.size(controlSize)){
                        Icon(Icons.Rounded.Notifications,"الإشعارات",tint=colors.primary)
                    }
                }
                Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.widthIn(min=78.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    val ink=colors.primary
                    Canvas(Modifier.size(if(wide)30.dp else 23.dp,if(wide)21.dp else 15.dp)) {
                        drawPath(Path().apply {
                            moveTo(0f,0f);lineTo(size.width*.25f,size.height*.40f)
                            lineTo(size.width*.50f,0f);lineTo(size.width*.75f,size.height*.40f)
                            lineTo(size.width,0f);lineTo(size.width*.85f,size.height*.77f)
                            lineTo(size.width*.15f,size.height*.77f);close()
                        },ink)
                        drawRect(ink,topLeft=androidx.compose.ui.geometry.Offset(size.width*.15f,size.height*.86f),
                            size=androidx.compose.ui.geometry.Size(size.width*.70f,size.height*.14f))
                    }
                    Text("Relaxia",fontSize=if(wide)22.sp else 17.sp,fontWeight=FontWeight.ExtraBold,color=colors.onBackground,maxLines=1)
                }
                Spacer(Modifier.weight(1f))
                Surface(onClick=onExplore,shape=RoundedCornerShape(20.dp),color=colors.primaryContainer,
                    modifier=Modifier.widthIn(min=54.dp).heightIn(min=30.dp)){
                    Row(Modifier.padding(horizontal=5.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(2.dp)){
                        Text("استكشف",fontSize=if(wide)13.sp else 11.sp,fontWeight=FontWeight.Bold,maxLines=1,color=colors.onPrimaryContainer)
                        Icon(Icons.Rounded.Explore,null,Modifier.size(if(wide)17.dp else 14.dp),tint=colors.primary)
                    }
                }
                Spacer(Modifier.width(4.dp))
                Spacer(Modifier.height(30.dp).width(1.dp).background(colors.outlineVariant))
                val name=profile.publicAccountName().ifBlank{"حسابي"}
                Row(Modifier.width(if(wide)96.dp else 78.dp).heightIn(min=48.dp).clickable(onClick=onProfile).semantics{contentDescription="حسابي: $name"}.padding(start=4.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                    Icon(Icons.Rounded.ExpandMore,null,Modifier.size(12.dp))
                    Text(name,Modifier.weight(1f),fontSize=11.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    ReferenceAvatar(name,profile.optInt("selected_frame"),30,profile.optString("avatar_url"))
                }
            }
            }
            }
            HorizontalDivider(color=colors.outlineVariant)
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
    following:Boolean=false, onFollowing:(Boolean)->Unit={}, onCreator:(Int)->Unit={},
    loading:Boolean=false, unavailable:Boolean=false,
    image:@Composable (String,Modifier)->Unit={url,modifier->ReferenceImage(url,modifier)}
) {
    val covered=homeCoveredReels(rows)
    Column(Modifier.fillMaxWidth().padding(horizontal=12.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            Row(Modifier.weight(1f).heightIn(min=48.dp).clickable(onClick=onOpenAll)
                .semantics { contentDescription="عرض الكل" },verticalAlignment=Alignment.CenterVertically) {
                Icon(Icons.Rounded.PlayCircleOutline,null,Modifier.size(24.dp),tint=MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(4.dp))
                Text("ريلز مقترحة",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            FilterChip(!following,{onFollowing(false)},label={Text("لك",fontSize=11.sp)})
            FilterChip(following,{onFollowing(true)},label={Text("أتابعهم",fontSize=11.sp)})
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
        }
        if(covered.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cardWidth=(maxWidth-18.dp)/4
            LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                items(covered,key={it.optInt("id")}){clip->
                    val id=clip.getInt("id")
                    val label=clip.optString("caption").ifBlank { clip.publicAccountName("owner_name") }
                    var menu by remember(id){mutableStateOf(false)}
                    Box(Modifier.width(cardWidth).aspectRatio(3f/4f).clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)) {
                        Box(Modifier.matchParentSize().clickable { onOpenReel(id) }.semantics { contentDescription=label }){
                            image(clip.optString("preview_url"),Modifier.matchParentSize())
                            Icon(if(clip.optBoolean("locked")) Icons.Rounded.Lock else Icons.Rounded.PlayArrow,
                                if(clip.optBoolean("locked"))"ريلز مدفوع" else "تشغيل",
                                Modifier.align(Alignment.Center).size(28.dp).background(Color(0x77000000),CircleShape),tint=Color.White)
                            if(clip.has("view_count") && clip.optLong("view_count",-1)>=0) Row(Modifier.align(Alignment.BottomEnd).padding(4.dp)
                                .background(Color(0xA0101D37),RoundedCornerShape(6.dp)).padding(3.dp),
                                verticalAlignment=Alignment.CenterVertically) {
                                Icon(if(clip.optBoolean("locked")) Icons.Rounded.Lock else Icons.Rounded.PlayArrow,
                                    if(clip.optBoolean("locked"))"ريلز مدفوع" else "تشغيل",Modifier.size(17.dp),tint=Color.White)
                                Text(clip.optLong("view_count").toString(),fontSize=10.sp,color=Color.White,maxLines=1)
                            }
                        }
                        Box(Modifier.align(Alignment.TopStart)) {
                            IconButton(onClick={menu=true},modifier=Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.MoreVert,"خيارات الريلز",Modifier.size(20.dp)
                                    .background(Color(0xA0101D37),CircleShape),tint=Color.White)
                            }
                            DropdownMenu(menu,{menu=false}) {
                                DropdownMenuItem(text={Text("فتح الريلز")},onClick={menu=false;onOpenReel(id)})
                                clip.positiveServerId("owner_id")?.let { owner->
                                    DropdownMenuItem(text={Text("عرض الحساب")},onClick={menu=false;onCreator(owner)})
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
