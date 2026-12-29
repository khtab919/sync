package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import kotlin.math.max
import java.net.URI

/**
 * Standalone native design prototype. NOT a navigation route: no room admission, media start,
 * token access, API call or wallet mutation. Adapter supplies immutable state snapshots.
 */
internal enum class NativeStageMode { Video, Voice, Battle }
internal enum class NativeStageLink { Connecting, Active, Reconnecting, Offline }
internal enum class NativeStageFeed { Host, Opponent }

@Immutable internal data class NativeStageIdentity(
    val accountId: Int?, val name: String, val avatarUrl: String = "",
    val selectedFrame: Int = 0, val level: Int? = null, val verified: Boolean = false
)
@Immutable internal data class NativeStageSeat(
    val index: Int, val identity: NativeStageIdentity?, val host: Boolean = false,
    val speaking: Boolean = false, val microphoneMuted: Boolean? = null, val locked: Boolean = false
)
@Immutable internal data class NativeStageComment(val id: String, val from: NativeStageIdentity, val text: String,
    val createdAtMs:Long?=null)
@Immutable internal data class NativeStageGiftAnnouncement(
    val eventId:String,val from:NativeStageIdentity,val recipientId:Int?,val giftId:String,
    val title:String,val quantity:Int,val createdAtMs:Long,val posterUrl:String="",val synthetic:Boolean=false
)
internal sealed interface NativeStageChatRow {
    val key:String
    data class Message(val comment:NativeStageComment):NativeStageChatRow { override val key="comment:"+comment.id }
    data class Gift(val first:NativeStageGiftAnnouncement,val count:Long,val latestAtMs:Long):NativeStageChatRow {
        override val key="gift:"+first.eventId
    }
}
internal fun nativeStageChatRows(comments:List<NativeStageComment>,gifts:List<NativeStageGiftAnnouncement>,
    previewOnly:Boolean):List<NativeStageChatRow> {
    val timeline=mutableListOf<Pair<Long,NativeStageChatRow>>()
    comments.takeLast(50).filter{it.id.isNotBlank()}.distinctBy{it.id}.forEachIndexed{index,c->
        timeline += (c.createdAtMs?.takeIf{it>0}?:Long.MIN_VALUE+index) to NativeStageChatRow.Message(c)
    }
    gifts.takeLast(40).filter{g->g.synthetic==previewOnly&&g.eventId.isNotBlank()&&g.giftId.isNotBlank()&&
        g.title.isNotBlank()&&g.from.name.isNotBlank()&&g.quantity in 1..99&&g.createdAtMs>0&&
        (g.synthetic||(g.from.accountId?:0)>0&&(g.recipientId?:0)>0)}
        .distinctBy{it.eventId}.forEach{g->timeline+=g.createdAtMs to NativeStageChatRow.Gift(g,g.quantity.toLong(),g.createdAtMs)}
    val grouped=mutableListOf<NativeStageChatRow>()
    timeline.sortedBy{it.first}.forEach{(_,row)->
        val prior=grouped.lastOrNull() as? NativeStageChatRow.Gift
        if(row is NativeStageChatRow.Gift&&prior!=null){
            val a=prior.first;val b=row.first
            val sameSender=if(a.synthetic)a.from.name==b.from.name else a.from.accountId==b.from.accountId
            if(sameSender&&a.synthetic==b.synthetic&&a.recipientId==b.recipientId&&a.giftId==b.giftId&&
                row.latestAtMs-prior.latestAtMs in 0L..5000L){
                grouped[grouped.lastIndex]=prior.copy(count=prior.count+row.count,latestAtMs=row.latestAtMs);return@forEach
            }
        }
        grouped+=row
    }
    return grouped.takeLast(40).asReversed()
}
@Immutable internal data class NativeStageBattle(
    val opponent: NativeStageIdentity?, val homePoints: Long?, val opponentPoints: Long?,
    val remainingSeconds: Int?
)
@Immutable internal data class NativeStageGift(
    val id: String, val title: String, val coinPrice: Long?, val previewUrl: String = "", val available: Boolean = false,
    val category:String="أخرى",val animationUrl:String=""
)
internal enum class NativeGiftCatalogSource { ServerApproved,SyntheticFixture }
@Immutable internal data class NativeStageGiftTrayState(
    val catalog: List<NativeStageGift>, val selectedId: String?, val balanceCoins: Long? = null, val pending: Boolean = false,
    val source:NativeGiftCatalogSource=NativeGiftCatalogSource.ServerApproved,val soundEnabled:Boolean?=null
)
internal fun nativeVisibleGifts(tray:NativeStageGiftTrayState,previewOnly:Boolean):List<NativeStageGift> =
    if((tray.source==NativeGiftCatalogSource.SyntheticFixture)!=previewOnly)emptyList()
    else tray.catalog.filter{it.id.isNotBlank()&&it.title.isNotBlank()}.distinctBy{it.id}.take(100)
internal fun nativeReviewedGift(tray:NativeStageGiftTrayState,previewOnly:Boolean,link:NativeStageLink,enabled:Boolean):NativeStageGift? =
    if(!enabled||tray.pending||link!=NativeStageLink.Active)null
    else nativeVisibleGifts(tray,previewOnly).firstOrNull{it.id==tray.selectedId&&it.available&&it.coinPrice!=null&&it.coinPrice>0}
internal fun nativeSafeGiftArt(url:String):Boolean=runCatching {
    val u=URI(url);u.scheme=="https"&&!u.host.isNullOrBlank()&&u.userInfo==null&&u.rawQuery==null&&u.rawFragment==null
}.getOrDefault(false)
@Immutable internal data class NativeStageUiState(
    val mode: NativeStageMode, val host: NativeStageIdentity, val roomTitle: String,
    val link: NativeStageLink, val viewerCount: Int?, val following: Boolean? = null,
    val comments: List<NativeStageComment> = emptyList(), val seats: List<NativeStageSeat> = emptyList(),
    val battle: NativeStageBattle? = null, val draft: String = "", val commentsVisible: Boolean = true,
    val sending: Boolean = false, val microphoneMuted: Boolean? = null, val cameraEnabled: Boolean? = null,
    val musicPlaying: Boolean? = null, val error: String? = null,
    val giftTray: NativeStageGiftTrayState? = null, val previewOnly: Boolean = false,
    val confirmedGiftChat:List<NativeStageGiftAnnouncement> = emptyList(),
    val hostMayEnd:Boolean=false,val endPending:Boolean=false,val endResultRevision:Long=0
)

/** Each optional action is an explicit capability. The controller handles permissions and confirmation. */
internal data class NativeStageActions(
    val onExit: () -> Unit, val onProfile: ((Int) -> Unit)? = null, val onViewers: (() -> Unit)? = null,
    val onFollow: (() -> Unit)? = null, val onDraft: ((String) -> Unit)? = null, val onSend: (() -> Unit)? = null,
    val onGifts: (() -> Unit)? = null, val onShare: (() -> Unit)? = null, val onMore: (() -> Unit)? = null,
    val onToggleComments: (() -> Unit)? = null, val onMicrophone: (() -> Unit)? = null,
    val onCamera: (() -> Unit)? = null, val onMusic: (() -> Unit)? = null, val onSeat: ((Int) -> Unit)? = null,
    val onRetry: (() -> Unit)? = null, val onDismissGifts: (() -> Unit)? = null,
    val onGiftSelection: ((String) -> Unit)? = null,
    // Requests separate controller-side gift review, never sends money from this UI.
    val onReviewGift: ((String) -> Unit)? = null,
    val onClearGiftSelection:(()->Unit)?=null,val onGiftSoundToggle:((Boolean)->Unit)?=null,
    val onOpenRecharge:(()->Unit)?=null,
    // Explicit host end capability; current controller alone confirms success.
    val onConfirmEnd:(()->Unit)?=null
)
internal fun nativeBattleRatio(home: Long?, other: Long?): Float? {
    if (home == null || other == null || home < 0 || other < 0) return null
    val total = home.toDouble() + other.toDouble()
    return if (total <= 0.0) null else (home.toDouble() / total).toFloat().coerceIn(0f, 1f)
}
internal fun nativeStageClock(seconds: Int?): String =
    if (seconds == null || seconds < 0) "—" else "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

private val Night = Color(0xFF0B1424)
private val Glass = Color(0xE5182437)
private val Pale = Color(0xFFD8E3F8)
private val Mist = Color(0xFF9EB1CE)
private val Edge = Color(0x386C8AB4)
private val Blue = Color(0xFF2854D6)
private val Ice = Color(0xFF9CB7FF)
private val Live = Color(0xFFFF6678)

@Composable
internal fun NativeStagePrototype(
    state: NativeStageUiState, actions: NativeStageActions, modifier: Modifier = Modifier,
    giftArtwork: @Composable (NativeStageGift,Modifier)->Unit={gift,bounds->NativeGiftPoster(gift.previewUrl,gift.title,bounds)},
    giftChatArtwork: @Composable (NativeStageGiftAnnouncement,Modifier)->Unit={gift,bounds->NativeGiftPoster(gift.posterUrl,gift.title,bounds)},
    media: @Composable (NativeStageFeed, Modifier) -> Unit = { _, bounds ->
        Box(bounds.background(Night), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.VideocamOff, null, tint = Mist, modifier = Modifier.size(40.dp))
        }
    }
) {
    var showEndDialog by remember{mutableStateOf(false)}
    var requestedEnd by remember{mutableStateOf(false)}
    // Controller must set pending for a request and bump revision on a definite
    // failure; on success it leaves only after acknowledgement. Fail closed otherwise.
    LaunchedEffect(state.endPending,state.endResultRevision){if(!state.endPending)requestedEnd=false}
    val hostCanEnd=state.hostMayEnd&&actions.onConfirmEnd!=null
    // A viewer leaves their own room; host end explicitly confirms in app.
    val effectiveActions=actions.copy(onExit={
        if(hostCanEnd){if(!state.endPending&&!requestedEnd)showEndDialog=true}else actions.onExit()
    })
    BackHandler(enabled=hostCanEnd){if(!state.endPending&&!requestedEnd)showEndDialog=true}
    if(showEndDialog&&hostCanEnd) AlertDialog(
        onDismissRequest={if(!state.endPending&&!requestedEnd)showEndDialog=false},
        title={Text("إنهاء البث؟")},
        text={Text(if(state.endPending||requestedEnd)"جارٍ تأكيد الإنهاء…" else state.error?.takeIf{it.isNotBlank()}?:"يمكنك إلغاء الطلب ومتابعة البث.")},
        confirmButton={Button(enabled=!state.endPending&&!requestedEnd,onClick={
            if(!requestedEnd&&!state.endPending){requestedEnd=true;actions.onConfirmEnd?.invoke()}
        }){Text("تأكيد الإنهاء")}},
        dismissButton={TextButton(enabled=!state.endPending&&!requestedEnd,onClick={showEndDialog=false}){Text("إلغاء")}}
    )
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        BoxWithConstraints(modifier.fillMaxSize().background(Night)) {
            // Media depends on mode and injected renderer, never chat text or watch-count keys.
            NativeMediaCanvas(state.mode, media)
            val maxTray = maxHeight * .44f
            val maxCommentsHeight = maxHeight * .26f
            val landscape = maxWidth > maxHeight && maxWidth >= 540.dp
            val giftHeight=maxHeight*if(landscape).69f else .57f
            val keyboard=LocalSoftwareKeyboardController.current
            LaunchedEffect(state.giftTray!=null){if(state.giftTray!=null)keyboard?.hide()}
            Column(Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .navigationBarsPadding().imePadding().padding(horizontal = 10.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                NativeHeader(state, effectiveActions)
                if (state.mode == NativeStageMode.Battle) BattleStrip(state.battle, actions)
                NativeLinkStatus(state, actions)
                if (landscape) {
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            if (state.mode == NativeStageMode.Voice) VoiceSeats(state.seats, actions, Modifier.fillMaxSize())
                            if (state.mode == NativeStageMode.Battle) NativeBattleFeeds(media)
                        }
                        Box(Modifier.weight(.65f).fillMaxHeight(), contentAlignment = Alignment.BottomStart) {
                            if (state.commentsVisible) Comments(state.comments,state.confirmedGiftChat,state.previewOnly,actions,Modifier.fillMaxWidth().heightIn(max=maxTray),giftChatArtwork)
                        }
                    }
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        if (state.mode == NativeStageMode.Voice) VoiceSeats(state.seats, actions, Modifier.fillMaxSize())
                            if (state.mode == NativeStageMode.Battle) NativeBattleFeeds(media)
                    }
                    if (state.commentsVisible) Comments(state.comments,state.confirmedGiftChat,state.previewOnly,actions,Modifier.fillMaxWidth().heightIn(max=maxCommentsHeight),giftChatArtwork)
                }
                QuickActions(state, actions)
                ComposerDock(state, actions)
            }
            state.giftTray?.let { tray ->
                NativeStageGiftSheet(tray,state.previewOnly,state.link,actions,
                    Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().fillMaxWidth(),giftHeight,giftArtwork)
            }
        }
    }
}

@Composable private fun NativeMediaCanvas(mode: NativeStageMode, media: @Composable (NativeStageFeed, Modifier) -> Unit) {
    Box(Modifier.fillMaxSize()) {
        when (mode) {
            NativeStageMode.Video -> media(NativeStageFeed.Host, Modifier.fillMaxSize())
            NativeStageMode.Battle -> Unit // Battle video is fitted in the dedicated arena between status and chat.
            NativeStageMode.Voice -> Box(Modifier.fillMaxSize().background(
                Brush.radialGradient(listOf(Color(0xFF243C67), Night, Color(0xFF080F1D)))))
        }
        if (mode == NativeStageMode.Video) {
            Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().fillMaxHeight(.30f)
                .background(Brush.verticalGradient(listOf(Color(0xC5000000), Color.Transparent))))
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(.45f)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x5C000000), Color(0xDC000000)))))
        }
    }
}

@Composable private fun NativeBattleFeeds(media: @Composable (NativeStageFeed, Modifier) -> Unit) {
    Row(Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)).background(Night), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(Modifier.weight(1f).fillMaxHeight()) { media(NativeStageFeed.Host, Modifier.fillMaxSize()) }
        Box(Modifier.weight(1f).fillMaxHeight()) { media(NativeStageFeed.Opponent, Modifier.fillMaxSize()) }
    }
}

@Composable private fun NativeHeader(state: NativeStageUiState, actions: NativeStageActions) {
    val host = state.host
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Surface(Modifier.weight(1f), shape = RoundedCornerShape(27.dp), color = Glass, border = BorderStroke(1.dp, Edge)) {
            Row(Modifier.padding(horizontal = 5.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                StageAvatar(host, 40, actions.onProfile)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(host.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f, fill = false).testTag("native-stage-host-name"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (host.verified) Icon(Icons.Rounded.Verified, "حساب موثق", Modifier.size(14.dp), tint = Ice)
                    }
                    Text(state.roomTitle.ifBlank { "غرفة مباشرة" }, fontSize = 10.sp, color = Pale,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val follow = actions.onFollow
                if (state.following != null && follow != null) Surface(
                    onClick = follow, color = if (state.following) Color(0x403D4E6B) else Blue,
                    contentColor = Color.White, shape = CircleShape, modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.semantics {
                        contentDescription = if (state.following) "إلغاء المتابعة" else "متابعة المضيف"
                    }) { Icon(if (state.following) Icons.Rounded.Check else Icons.Rounded.Add, null, Modifier.size(23.dp)) }
                }
            }
        }
        val viewers = state.viewerCount?.takeIf { it >= 0 }?.toString() ?: "—"
        Surface(onClick = actions.onViewers ?: {}, enabled = actions.onViewers != null,
            shape = RoundedCornerShape(26.dp), modifier = Modifier.heightIn(min = 48.dp),
            color = Glass, contentColor = Color.White, border = BorderStroke(1.dp, Edge)) {
            Row(Modifier.padding(horizontal = 9.dp, vertical = 8.dp).semantics { contentDescription = "المشاهدون $viewers" },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Rounded.Visibility, null, Modifier.size(18.dp), tint = Pale)
                Text(viewers, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
            }
        }
        ActionCircle(Icons.Rounded.Close, if(state.hostMayEnd&&actions.onConfirmEnd!=null)"إنهاء البث" else "مغادرة الغرفة", actions.onExit)
    }
}
@Composable private fun NativeLinkStatus(state: NativeStageUiState, actions: NativeStageActions) {
    val label = if (state.previewOnly) "معاينة · ليست بثًا" else when (state.link) {
        NativeStageLink.Connecting -> "جارٍ الاتصال"
        NativeStageLink.Active -> if (state.mode == NativeStageMode.Voice) "غرفة صوتية" else "مباشر"
        NativeStageLink.Reconnecting -> "إعادة الاتصال"
        NativeStageLink.Offline -> "الاتصال غير متاح"
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(shape = RoundedCornerShape(13.dp), color = Glass, contentColor = Color.White) {
            Row(Modifier.padding(horizontal = 9.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(7.dp).background(if (state.link == NativeStageLink.Active && !state.previewOnly) Live else Mist, CircleShape))
                Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Image(painterResource(R.drawable.relaxia_logo), uiText(R.string.ui_logo), Modifier.size(19.dp).clip(RoundedCornerShape(5.dp)))
        val error = state.error?.trim().orEmpty()
        if (error.isNotEmpty()) Text(error, Modifier.weight(1f), color = Pale, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        else Spacer(Modifier.weight(1f))
        actions.onRetry?.takeIf { state.link == NativeStageLink.Offline }?.let {
            TextButton(onClick = it, colors = ButtonDefaults.textButtonColors(contentColor = Ice)) { Text("إعادة المحاولة") }
        }
    }
}

@Composable private fun BattleStrip(battle: NativeStageBattle?, actions: NativeStageActions) {
    val fraction = nativeBattleRatio(battle?.homePoints, battle?.opponentPoints)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(19.dp)).background(Glass).padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("المضيف", Modifier.weight(1f), color = Pale, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Surface(shape = CircleShape, color = Color(0xFF263754), contentColor = Color.White) {
                Text("PK · ${nativeStageClock(battle?.remainingSeconds)}", Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                battle?.opponent?.let { StageAvatar(it, 28, actions.onProfile) }
                Text(battle?.opponent?.name ?: "الطرف الآخر", Modifier.weight(1f, fill = false), color = Pale,
                    fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (fraction != null) Row(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape)) {
            if (fraction > 0f) Box(Modifier.weight(max(.001f, fraction)).fillMaxHeight().background(Ice))
            if (fraction < 1f) Box(Modifier.weight(max(.001f, 1f - fraction)).fillMaxHeight().background(Color(0xFFFFA67F)))
        } else Box(Modifier.fillMaxWidth().height(6.dp).background(Color(0xFF43516A), CircleShape))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(battle?.homePoints?.takeIf { it >= 0 }?.toString() ?: "—", color = Ice, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Text(battle?.opponentPoints?.takeIf { it >= 0 }?.toString() ?: "—", color = Color(0xFFFFBEA3), fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
    }
}

@Composable private fun StageAvatar(identity: NativeStageIdentity, size: Int, action: ((Int) -> Unit)?) {
    val id = identity.accountId
    if (action != null && id != null && id > 0) Surface(onClick = { action(id) }, color = Color.Transparent,
        shape = CircleShape, modifier = Modifier.size(max(size, 48).dp)) {
        Box(contentAlignment = Alignment.Center) { RelaxiaAvatar(identity.name, identity.selectedFrame, size, identity.avatarUrl) }
    } else RelaxiaAvatar(identity.name, identity.selectedFrame, size, identity.avatarUrl)
}
@Composable private fun VoiceSeats(seats: List<NativeStageSeat>, actions: NativeStageActions, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val compact = maxWidth < 300.dp || LocalDensity.current.fontScale >= 1.3f
        val visible = remember(seats) { seats.distinctBy { it.index }.sortedBy { it.index } }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 5.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            visible.firstOrNull { it.host }?.let { VoiceSeat(it, actions, Modifier.widthIn(min = 84.dp, max = 160.dp), true) }
            val cols = if (compact) 3 else 4
            visible.filter { !it.host }.chunked(cols).forEach { line ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Top) {
                    line.forEach { VoiceSeat(it, actions, Modifier.weight(1f), false) }
                    repeat(cols - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (visible.isEmpty()) Text("لم تصل بيانات المقاعد بعد", color = Mist, fontSize = 12.sp)
        }
    }
}
@Composable private fun VoiceSeat(seat: NativeStageSeat, actions: NativeStageActions, modifier: Modifier, feature: Boolean) {
    val size = if (feature) 65 else 48; val identity = seat.identity
    Column(modifier.padding(horizontal = 1.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (identity != null) {
            Box(contentAlignment = Alignment.Center) {
                if (seat.speaking && seat.microphoneMuted != true)
                    Box(Modifier.size((size + 10).dp).background(Color(0x4036E7BD), CircleShape))
                StageAvatar(identity, size, actions.onProfile)
                if (seat.microphoneMuted == true) Surface(Modifier.align(Alignment.BottomEnd), color = Color(0xFFBD3656),
                    shape = CircleShape, contentColor = Color.White) {
                    Icon(Icons.Rounded.MicOff, "الميكروفون مكتوم", Modifier.padding(4.dp).size(13.dp))
                }
            }
            Text(identity.name, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (seat.host) Text("المضيف", color = Ice, fontSize = 10.sp)
            else identity.level?.takeIf { it > 0 }?.let { Text("Lv. $it", color = Mist, fontSize = 10.sp) }
        } else {
            Surface(onClick = { actions.onSeat?.invoke(seat.index) }, enabled = !seat.locked && actions.onSeat != null,
                modifier = Modifier.size(size.dp), shape = CircleShape, color = Color(0x374C638C),
                contentColor = Pale, border = BorderStroke(1.dp, Edge)) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.semantics {
                    contentDescription = if (seat.locked) "مقعد مغلق" else "مقعد متاح ${seat.index + 1}"
                }) { Icon(if (seat.locked) Icons.Rounded.Lock else Icons.Rounded.Add, null, Modifier.size(21.dp)) }
            }
            Text(if (seat.locked) "مغلق" else "مقعد ${seat.index + 1}", color = Mist, fontSize = 10.sp, maxLines = 1)
        }
    }
}
@Composable private fun Comments(comments:List<NativeStageComment>,gifts:List<NativeStageGiftAnnouncement>,
    previewOnly:Boolean,actions:NativeStageActions,modifier:Modifier,
    artwork:@Composable (NativeStageGiftAnnouncement,Modifier)->Unit) {
    val rows=remember(comments,gifts,previewOnly){nativeStageChatRows(comments,gifts,previewOnly)}
    if(rows.isEmpty()){Text("مرحبًا بك في الغرفة",modifier.padding(start=5.dp),color=Pale,fontSize=12.sp);return}
    val scroll=rememberLazyListState()
    val scope=rememberCoroutineScope()
    var followLatest by remember{mutableStateOf(true)}
    LaunchedEffect(scroll){
        var wasScrolling=false
        snapshotFlow{Triple(scroll.isScrollInProgress,scroll.firstVisibleItemIndex,scroll.firstVisibleItemScrollOffset)}.collect{(scrolling,index,offset)->
            if(scrolling||wasScrolling)followLatest=index==0&&offset<=4
            wasScrolling=scrolling
        }
    }
    LaunchedEffect(rows.firstOrNull()?.key){if(followLatest&&!scroll.isScrollInProgress)scroll.scrollToItem(0)}
    Box(modifier){
        LazyColumn(Modifier.fillMaxWidth(),state=scroll,reverseLayout=true,verticalArrangement=Arrangement.spacedBy(5.dp)){
            items(rows,key={it.key}){row->
                when(row){
                    is NativeStageChatRow.Message->{
                        val c=row.comment
                        Row(Modifier.fillMaxWidth(.94f),verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                            StageAvatar(c.from,27,actions.onProfile)
                            Surface(color=Color(0x9C0F192A),shape=RoundedCornerShape(13.dp)){
                                Column(Modifier.padding(horizontal=8.dp,vertical=4.dp)){
                                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                                        Text(c.from.name,fontSize=11.sp,color=Ice,fontWeight=FontWeight.Bold,maxLines=1,
                                            overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f,fill=false))
                                        c.from.level?.takeIf{it>0}?.let{Text("Lv.$it",fontSize=9.sp,color=Pale,maxLines=1)}
                                    }
                                    Text(c.text,fontSize=12.sp,lineHeight=17.sp,color=Color.White,maxLines=3,overflow=TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    is NativeStageChatRow.Gift->{
                        val g=row.first
                        Row(Modifier.fillMaxWidth(.94f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                            StageAvatar(g.from,27,actions.onProfile)
                            Surface(color=Color(0xB4253048),shape=RoundedCornerShape(13.dp)){
                                Row(Modifier.padding(horizontal=7.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,
                                    horizontalArrangement=Arrangement.spacedBy(5.dp)){
                                    artwork(g,Modifier.size(27.dp))
                                    Column(Modifier.weight(1f,fill=false)){
                                        Text(g.from.name,fontSize=11.sp,color=Color(0xFFF3D084),fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                                        Text("أرسل ${g.title} ×${row.count}",fontSize=12.sp,color=Color.White,maxLines=1,overflow=TextOverflow.Ellipsis)
                                        if(g.synthetic)Text("تجريبي · دون خصم",fontSize=9.sp,color=Pale,maxLines=1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if(!followLatest)Surface(onClick={followLatest=true;scope.launch{scroll.animateScrollToItem(0)}},
            modifier=Modifier.align(Alignment.TopEnd),color=Glass,shape=RoundedCornerShape(12.dp)){
            Text("الأحدث ↓",Modifier.padding(horizontal=9.dp,vertical=5.dp),color=Ice,fontSize=10.sp)
        }
    }
}
@Composable private fun QuickActions(state: NativeStageUiState, actions: NativeStageActions) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically) {
        actions.onMicrophone?.takeIf { state.microphoneMuted != null }?.let {
            ActionCircle(if (state.microphoneMuted == true) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                if (state.microphoneMuted == true) "فتح الميكروفون" else "كتم الميكروفون", it)
        }
        actions.onCamera?.takeIf { state.cameraEnabled != null && state.mode != NativeStageMode.Voice }?.let {
            ActionCircle(if (state.cameraEnabled == true) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                if (state.cameraEnabled == true) "إيقاف الكاميرا" else "تشغيل الكاميرا", it)
        }
        actions.onMusic?.takeIf { state.musicPlaying != null && state.mode == NativeStageMode.Voice }?.let {
            ActionCircle(Icons.Rounded.MusicNote, if (state.musicPlaying == true) "إدارة الصوت المشغّل" else "تشغيل ملف صوتي", it)
        }
        actions.onToggleComments?.let { ActionCircle(if (state.commentsVisible) Icons.Rounded.ChatBubbleOutline else Icons.Rounded.Chat,
            if (state.commentsVisible) "إخفاء التعليقات" else "إظهار التعليقات", it) }
        actions.onShare?.let { ActionCircle(Icons.Rounded.Share, "مشاركة الغرفة", it) }
        actions.onMore?.let { ActionCircle(Icons.Rounded.MoreHoriz, "المزيد من الخيارات", it) }
    }
}
@Composable private fun ComposerDock(state: NativeStageUiState, actions: NativeStageActions) {
    val draft = actions.onDraft; val send = actions.onSend
    val enabled = draft != null && send != null && !state.sending && state.link == NativeStageLink.Active
    val canSend = enabled && state.draft.isNotBlank()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (draft != null && send != null) OutlinedTextField(
            state.draft, draft, modifier = Modifier.weight(1f), enabled = enabled, singleLine = true,
            placeholder = { Text("اكتب تعليقًا…", fontSize = 12.sp, color = Mist) }, shape = RoundedCornerShape(28.dp),
            textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 13.sp, textDirection = TextDirection.Content),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { if (canSend) send() }),
            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                cursorColor = Ice, focusedContainerColor = Glass, unfocusedContainerColor = Glass,
                disabledContainerColor = Glass, focusedBorderColor = Ice, unfocusedBorderColor = Edge),
            trailingIcon = { IconButton(onClick = send, enabled = canSend) {
                Icon(Icons.Rounded.Send, "إرسال التعليق", tint = if (canSend) Ice else Mist, modifier = Modifier.size(20.dp))
            } }
        ) else Spacer(Modifier.weight(1f))
        actions.onGifts?.let { gift -> Surface(onClick = gift, enabled = state.link == NativeStageLink.Active,
            modifier = Modifier.size(54.dp).semantics { contentDescription = "فتح الهدايا" },
            shape = RoundedCornerShape(19.dp), color = Blue, contentColor = Color.White,
            border = BorderStroke(1.dp, Ice.copy(alpha = .62f))) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.CardGiftcard, null, Modifier.size(27.dp)) }
        } }
    }
}
private val GiftNight=Color(0xFF121827)
private val GiftInk=Color(0xFF202D44)
private val GiftBlue=Color(0xFF3257CB)
private val GiftText=Color(0xFFDCE5F7)
private val GiftMuted=Color(0xFF9BB0C9)

@Composable private fun GiftCoinGlyph(modifier:Modifier=Modifier){
    Box(modifier.size(13.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFFF9E3A3),Color(0xFFD29A36)))),
        contentAlignment=Alignment.Center) {
        Text("R",color=Color(0xFF62410C),fontSize=8.sp,fontWeight=FontWeight.Black,lineHeight=8.sp)
    }
}
@Composable private fun NativeGiftPoster(url:String,title:String,modifier:Modifier){
    if(nativeSafeGiftArt(url))ReferenceImage(url,modifier)
    else Box(modifier,contentAlignment=Alignment.Center){Icon(Icons.Rounded.CardGiftcard,"صورة غير متاحة: $title",tint=Ice,modifier=Modifier.size(30.dp))}
}
@Composable internal fun NativeStageGiftSheet(tray:NativeStageGiftTrayState,previewOnly:Boolean,link:NativeStageLink,
    actions:NativeStageActions,modifier:Modifier=Modifier,sheetHeight:Dp,
    artwork: @Composable (NativeStageGift, Modifier) -> Unit = {gift,bounds->NativeGiftPoster(gift.previewUrl,gift.title,bounds)}){
    val dismiss=actions.onDismissGifts
    if(dismiss!=null)BackHandler(onBack=dismiss)
    var category by remember{mutableStateOf("الكل")}
    val catalog=remember(tray.catalog,tray.source,previewOnly){nativeVisibleGifts(tray,previewOnly)}
    val categories=remember(catalog){listOf("الكل")+catalog.map{it.category.ifBlank{"أخرى"}}.distinct().filter{it!="الكل"}}
    val activeCategory=category.takeIf{it in categories}?:"الكل"
    val visible=remember(catalog,activeCategory){if(activeCategory=="الكل")catalog else catalog.filter{it.category==activeCategory}}
    Surface(modifier.height(sheetHeight),shape=RoundedCornerShape(topStart=22.dp,topEnd=22.dp),
        color=GiftNight,contentColor=Color.White,shadowElevation=8.dp){
        BoxWithConstraints(Modifier.fillMaxSize()){
            val columns=if(maxWidth>=600.dp)6 else if(LocalDensity.current.fontScale>=1.35f)3 else 4
            val compact=maxHeight<340.dp
            val tileHeight=if(compact)96.dp else 110.dp
            Column(Modifier.fillMaxSize().padding(horizontal=9.dp)){
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top=6.dp).width(32.dp).height(3.dp).clip(CircleShape).background(GiftMuted.copy(alpha=.75f)))
                Row(Modifier.fillMaxWidth().padding(top=2.dp,bottom=3.dp),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text("الهدايا",fontSize=17.sp,fontWeight=FontWeight.Bold,maxLines=1)
                        Text(if(previewOnly)"معاينة محلية · قيم افتراضية" else if(actions.onReviewGift==null)"عرض فقط · لا يمكن الإرسال" else "اختر هدية ثم راجع الإرسال",fontSize=10.sp,color=GiftMuted,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    val sound=tray.soundEnabled;val toggle=actions.onGiftSoundToggle
                    if(sound!=null&&toggle!=null) IconButton(onClick={toggle(!sound)},modifier=Modifier.size(44.dp)){
                        Icon(if(sound)Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                            if(sound)"كتم صوت الهدية" else "تمكين صوت الهدية",tint=GiftText,modifier=Modifier.size(20.dp))
                    }
                    if(dismiss!=null)IconButton(onClick=dismiss,modifier=Modifier.size(44.dp)){
                        Icon(Icons.Rounded.Close,"إغلاق الهدايا",tint=GiftText,modifier=Modifier.size(20.dp))
                    }
                }
                HorizontalDivider(color=Color(0xFF26334A),thickness=1.dp)
                if(visible.isEmpty())Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center){Text("لا توجد هدايا متاحة",color=GiftMuted,fontSize=12.sp)}
                else LazyVerticalGrid(columns=GridCells.Fixed(columns),modifier=Modifier.weight(1f).fillMaxWidth().semantics{contentDescription="شبكة الهدايا: $columns أعمدة"},
                    contentPadding=PaddingValues(vertical=4.dp),horizontalArrangement=Arrangement.spacedBy(3.dp),
                    verticalArrangement=Arrangement.spacedBy(3.dp)){
                    items(visible,key={it.id}){gift->
                        val active=tray.selectedId==gift.id
                        val review=actions.onReviewGift
                        val canReview=active&&nativeReviewedGift(tray,previewOnly,link,review!=null)?.id==gift.id
                        Column(Modifier.fillMaxWidth().height(tileHeight).clip(RoundedCornerShape(13.dp))
                            .background(if(active)GiftInk else Color.Transparent).clickable(enabled=actions.onGiftSelection!=null&&!tray.pending){actions.onGiftSelection?.invoke(gift.id)}
                            .padding(horizontal=3.dp,vertical=2.dp),horizontalAlignment=Alignment.CenterHorizontally){
                            artwork(gift,Modifier.weight(1f).fillMaxWidth().padding(horizontal=3.dp))
                            if(!active)Text(gift.title,color=GiftText,fontSize=11.sp,maxLines=1,
                                overflow=TextOverflow.Ellipsis,lineHeight=14.sp)
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center){
                                Text(gift.coinPrice?.takeIf{it>=0}?.toString()?:"—",fontSize=12.sp,fontWeight=FontWeight.SemiBold,color=Color.White,lineHeight=15.sp)
                                Spacer(Modifier.width(3.dp));GiftCoinGlyph()
                            }
                            if(active)Surface(onClick={if(canReview)review?.invoke(gift.id)},enabled=canReview,modifier=Modifier.fillMaxWidth().height(28.dp)
                                .semantics{contentDescription=(if(previewOnly)"إرسال تجريبي " else "مراجعة إرسال ")+gift.title},
                                color=if(canReview)GiftBlue else GiftInk,shape=RoundedCornerShape(8.dp)){
                                Box(contentAlignment=Alignment.Center){Text(if(!canReview)"غير متاح" else if(previewOnly)"إرسال تجريبي" else "مراجعة الإرسال",fontSize=10.sp,color=if(canReview)Color.White else GiftMuted,fontWeight=FontWeight.Bold,maxLines=1)}
                            }
                        }
                    }
                }
                HorizontalDivider(color=Color(0xFF26334A),thickness=1.dp)
                Row(Modifier.fillMaxWidth().height(45.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically){
                        categories.forEach{label->
                            val active=activeCategory==label
                            Surface(onClick={category=label;actions.onClearGiftSelection?.invoke()},shape=RoundedCornerShape(15.dp),
                                color=if(active)GiftInk else Color.Transparent){
                                Text(label,Modifier.padding(horizontal=9.dp,vertical=6.dp),
                                    color=if(active)Color.White else GiftMuted,fontSize=11.sp,maxLines=1)
                            }
                        }
                    }
                    val recharge=actions.onOpenRecharge?.takeUnless{previewOnly}
                    Surface(onClick={recharge?.invoke()},enabled=recharge!=null,shape=RoundedCornerShape(11.dp),color=GiftInk){
                        Row(Modifier.padding(horizontal=7.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
                            GiftCoinGlyph();Spacer(Modifier.width(4.dp))
                            Text(if(recharge==null)"الشحن غير متاح" else "الرصيد ${tray.balanceCoins?.takeIf{it>=0}?:"—"}",color=GiftMuted,fontSize=10.sp,maxLines=1)
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun ActionCircle(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp),
        colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White)) {
        Box(Modifier.size(39.dp).clip(CircleShape).background(Glass), contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(21.dp))
        }
    }
}
