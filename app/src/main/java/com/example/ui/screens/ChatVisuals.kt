package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.border
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import com.example.ui.theme.RelaxiaLayout
import androidx.compose.ui.platform.LocalDensity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class ConversationColors(val background: Color, val incoming: Color, val accent: Color, val soft: Color)
@Composable
internal fun conversationColors():ConversationColors {
    val scheme=MaterialTheme.colorScheme
    return ConversationColors(scheme.background,scheme.surfaceVariant,scheme.primary,scheme.secondaryContainer)
}

@Composable
internal fun ChatAvatar(name:String,size:Int,url:String="",online:Boolean=false,frame:Int=0){
    Box(Modifier.size(size.dp)){
        ReferenceAvatar(name,frame,size,url)
        if(online)Box(Modifier.align(Alignment.BottomEnd).size((size*.27f).dp)
            .background(Color(0xFF20B679),CircleShape).border(2.dp,conversationColors().background,CircleShape))
    }
}

internal fun compactChatHeader(widthDp:Float,fontScale:Float)=widthDp<390f || fontScale>=1.3f

@Composable
private fun ChatPeerLabel(name:String,publicId:String,verified:Boolean,online:Boolean,presenceKnown:Boolean,modifier:Modifier=Modifier){
    val safeName=publicAccountName(name,publicId)
    Column(modifier,verticalArrangement=Arrangement.spacedBy(2.dp)){
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
            Text(safeName,color=MaterialTheme.colorScheme.onSurface,style=MaterialTheme.typography.titleMedium,
                fontWeight=FontWeight.SemiBold,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,modifier=Modifier.weight(1f,fill=false))
            if(verified)Icon(Icons.Rounded.Verified, uiText(com.example.R.string.ui_chat_verified),Modifier.size(16.dp),tint=MaterialTheme.colorScheme.primary)
        }
        Text(buildString{
            publicAccountId(publicId).takeIf { "ID: $it" != safeName && it.isNotBlank() }?.let { append('\u2066').append("ID: ").append(it).append('\u2069') }
            if(presenceKnown){if(isNotEmpty())append(" · ");append(if(online)"متصل الآن"else"غير متصل")}
            if(isEmpty())append("محادثة خاصة")
        },color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodySmall,maxLines=1,
            overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

@Composable
internal fun ChatHeader(name:String,back:()->Unit,call:()->Unit,buy:()->Unit,enabled:Boolean,publicId:String="",avatar:String="",
    video:()->Unit=call,verified:Boolean=false,priceCoins:Long=0,online:Boolean=false,presenceKnown:Boolean=false,block:()->Unit={},frame:Int=0,openProfile:(()->Unit)?=null,callEnabled:Boolean=enabled){
    val colors=conversationColors()
    Column(Modifier.background(MaterialTheme.colorScheme.surface).statusBarsPadding()){
        BoxWithConstraints(Modifier.fillMaxWidth()){
            val compact=compactChatHeader(maxWidth.value,LocalDensity.current.fontScale)
            Column{
                Row(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(RelaxiaLayout.tightGap)){
                    IconButton(back,modifier=Modifier.size(RelaxiaLayout.controlMin)){Icon(Icons.Rounded.ArrowForward, uiText(com.example.R.string.ui_back),tint=MaterialTheme.colorScheme.onSurface)}
                    Row(Modifier.weight(1f)
                        .then(if(openProfile!=null) Modifier.clickable(
                            onClickLabel = "عرض الملف الشخصي", onClick = openProfile
                        ) else Modifier)
                        .heightIn(min=RelaxiaLayout.controlMin),
                        verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(RelaxiaLayout.tightGap)){
                        ChatAvatar(publicAccountName(name,publicId),42,avatar,online=presenceKnown&&online,frame=frame)
                        ChatPeerLabel(name,publicId,verified,online,presenceKnown,Modifier.weight(1f))
                    }
                    if(!compact){
                        FilledTonalIconButton(video,enabled=callEnabled,modifier=Modifier.size(RelaxiaLayout.controlMin)){Icon(Icons.Rounded.Videocam, uiText(com.example.R.string.ui_video_call))}
                        FilledTonalIconButton(call,enabled=callEnabled,modifier=Modifier.size(RelaxiaLayout.controlMin)){Icon(Icons.Rounded.Call, uiText(com.example.R.string.ui_start_call))}
                    }
                    IconButton(block,modifier=Modifier.size(RelaxiaLayout.controlMin)){Icon(Icons.Rounded.MoreVert, uiText(com.example.R.string.ui_privacy_options),tint=MaterialTheme.colorScheme.onSurfaceVariant)}
                }
                if(compact)Row(Modifier.fillMaxWidth().padding(horizontal=RelaxiaLayout.pageInset,vertical=4.dp),
                    horizontalArrangement=Arrangement.spacedBy(RelaxiaLayout.gap)){
                    OutlinedButton(video,enabled=callEnabled,modifier=Modifier.weight(1f).heightIn(min=RelaxiaLayout.controlMin),shape=MaterialTheme.shapes.small){
                        Icon(Icons.Rounded.Videocam, uiText(com.example.R.string.ui_video_call),Modifier.size(20.dp));Spacer(Modifier.width(6.dp));Text(uiText(com.example.R.string.ui_video),maxLines=1)
                    }
                    OutlinedButton(call,enabled=callEnabled,modifier=Modifier.weight(1f).heightIn(min=RelaxiaLayout.controlMin),shape=MaterialTheme.shapes.small){
                        Icon(Icons.Rounded.Call, uiText(com.example.R.string.ui_start_call),Modifier.size(20.dp));Spacer(Modifier.width(6.dp));Text(uiText(com.example.R.string.ui_audio),maxLines=1)
                    }
                }
            }
        }
        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
        if(priceCoins > 0) Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), shape = RoundedCornerShape(25.dp), color = colors.soft) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(if(priceCoins > 0) Icons.Rounded.Lock else Icons.Rounded.ChatBubbleOutline, null, Modifier.size(24.dp), tint = colors.accent)
                Column(Modifier.weight(1f)) {
                    Text(if(priceCoins > 0) uiText(com.example.R.string.ui_paid_chat_title) else "مساحتكما الخاصة", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text(if(priceCoins > 0) "$priceCoins رصيد لكل رسالة · بتأكيدك قبل الإرسال" else "رسائل وصور وتسجيلات صوتية", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Button(buy, enabled = enabled, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = MaterialTheme.colorScheme.onPrimary), shape = RoundedCornerShape(20.dp)) { Text(uiText(com.example.R.string.ui_balance_buy), fontSize = 12.sp) }
            }
        }

    }
}

@Composable
internal fun ChatComposer(body: String, change: (String) -> Unit, busy: Boolean, photo: () -> Unit, record: () -> Unit, send: () -> Unit) {
    ChatComposerWithActions(body, change, busy, photo, record, send = send)
}

@Composable
internal fun ChatComposerWithActions(body: String, change: (String) -> Unit, busy: Boolean, photo: () -> Unit, record: () -> Unit, attach: (() -> Unit)? = null, gift: (() -> Unit)? = null, send: () -> Unit) {
    val colors = conversationColors()
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // Keep a stable action position: empty drafts record; written drafts send.
        Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
            if(body.isBlank()) FilledIconButton(record, enabled = !busy, modifier = Modifier.fillMaxSize(), shape = CircleShape, colors = IconButtonDefaults.filledIconButtonColors(containerColor = colors.accent, contentColor = MaterialTheme.colorScheme.onPrimary)) { Icon(Icons.Rounded.MicNone, uiText(com.example.R.string.ui_record_voice), Modifier.size(27.dp)) }
            else FilledIconButton(send, enabled = !busy, modifier = Modifier.fillMaxSize(), shape = CircleShape, colors = IconButtonDefaults.filledIconButtonColors(containerColor = colors.accent, contentColor = MaterialTheme.colorScheme.onPrimary)) { Icon(Icons.Rounded.Send, uiText(com.example.R.string.ui_send_message), Modifier.size(24.dp)) }
        }
        OutlinedTextField(body, change, placeholder = { Text(uiText(com.example.R.string.ui_message_hint), fontSize = 16.sp) }, minLines = 1, maxLines = 4, enabled = !busy, shape = RoundedCornerShape(26.dp), modifier = Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { if(body.isNotBlank() && !busy) send() }),
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Color.Transparent, focusedBorderColor = colors.accent.copy(alpha = .35f), unfocusedContainerColor = colors.incoming, focusedContainerColor = colors.incoming))
        if(gift!=null) IconButton(onClick=gift,enabled=!busy,modifier=Modifier.size(40.dp)) {
            Icon(Icons.Rounded.CardGiftcard, uiText(com.example.R.string.ui_send_gift),tint=colors.accent)
        }
        if(attach!=null) IconButton(onClick=attach,enabled=!busy,modifier=Modifier.size(40.dp)){
            Icon(Icons.Rounded.AddCircleOutline, uiText(com.example.R.string.ui_attach),tint=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FilledIconButton(photo, enabled = !busy, modifier = Modifier.size(48.dp), shape = CircleShape, colors = IconButtonDefaults.filledIconButtonColors(containerColor = colors.soft, contentColor = MaterialTheme.colorScheme.onSurface)) { Icon(Icons.Rounded.Image, uiText(com.example.R.string.ui_send_photo), Modifier.size(25.dp)) }
    }
}

@Composable
internal fun ChatDayLabel(label: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Surface(shape = CircleShape, color = conversationColors().soft) { Text(label, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ChatBubble(message: JSONObject, mine: Boolean, play: (String) -> Unit, join: (String) -> Unit, retry: (String) -> Unit = {}, remove: (String) -> Unit = {}, peerName: String = "", peerAvatar: String = "", unlock: () -> Unit = {}, reply: () -> Unit = {}, delete: () -> Unit = {}, peerFrame:Int=0) {
    val colors = conversationColors()
    val outgoing = MaterialTheme.colorScheme.primary
    val outgoingInk=MaterialTheme.colorScheme.onPrimary
    val bubbleColor by animateColorAsState(if(mine)outgoing else colors.incoming,animationSpec=androidx.compose.animation.core.tween(150),label="messageColor")
    val clipboard=LocalClipboardManager.current
    var showActions by remember{mutableStateOf(false)}
    if(showActions)AlertDialog(onDismissRequest={showActions=false},title={Text(uiText(com.example.R.string.ui_message_options))},text={Column{TextButton({showActions=false;reply()}){Text(uiText(com.example.R.string.ui_reply))};if(message.optString("body").isNotBlank())TextButton({clipboard.setText(AnnotatedString(message.optString("body")));showActions=false}){Text(uiText(com.example.R.string.ui_copy_text))};if(mine&&!message.optBoolean("deleted")&&!message.optBoolean("pending"))TextButton({showActions=false;delete()}){Text(uiText(com.example.R.string.ui_delete_everyone))}}},confirmButton={TextButton({showActions=false}){Text(uiText(com.example.R.string.ui_close))}})
    var showMedia by remember { mutableStateOf(false) }
    if(showMedia) ChatMediaViewer(message.optString("attachment_url"),message.optString("attachment_mime").startsWith("video/")){showMedia=false}
    val time = runCatching { Instant.parse(message.optString("created_at")).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm")) }.getOrDefault("")
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = if(mine) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.Bottom) {
            if(!mine && peerName.isNotBlank()) { ChatAvatar(peerName, 34, peerAvatar,frame=peerFrame); Spacer(Modifier.width(6.dp)) }
            CompositionLocalProvider(LocalLayoutDirection provides relaxiaLayoutDirection(LocalRelaxiaLanguage.current)) {
                Surface(Modifier.widthIn(max = 300.dp).weight(1f, fill = false).combinedClickable(onClick={showActions=true},onLongClick={showActions=true}), shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = if(mine) 22.dp else 5.dp, bottomEnd = if(mine) 5.dp else 22.dp), shadowElevation = 0.dp, color = bubbleColor, contentColor = if(mine) outgoingInk else MaterialTheme.colorScheme.onSurface) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if(message.has("reply_to")&&!message.isNull("reply_to"))Text(uiText(com.example.R.string.ui_chat_reply_prefix)+message.optString("reply_preview").ifBlank{"مرفق"},fontSize=12.sp,color=LocalContentColor.current.copy(alpha=.65f),maxLines=2)
                        if(message.optString("body").isNotBlank() && message.optString("call_id").isBlank()) Text(message.optString("body"), style=MaterialTheme.typography.bodyLarge)
                        if(message.optBoolean("media_locked")) Surface(onClick=unlock,shape=RoundedCornerShape(16.dp),color=colors.soft) {
                            Column(Modifier.widthIn(min=180.dp).padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.Lock, uiText(com.example.R.string.ui_paid_attachment),tint=MaterialTheme.colorScheme.onSurface)
                                Text(if(message.optString("attachment_mime").startsWith("video/"))uiText(com.example.R.string.ui_private_video)else uiText(com.example.R.string.ui_private_photo),color=MaterialTheme.colorScheme.onSurface)
                                Text("فتح مقابل ${message.optLong("media_price_cents")} رصيد",color=colors.accent,fontSize=13.sp)
                            }
                        }
                        val media = message.optString("attachment_url")
                        if(media.isNotBlank() && message.optString("attachment_mime").startsWith("image/")) coil.compose.AsyncImage(model=coil.request.ImageRequest.Builder(LocalContext.current).data(media).memoryCacheKey(media.substringBefore('?')).diskCachePolicy(coil.request.CachePolicy.DISABLED).build(),contentDescription="صورة في المحادثة",modifier=Modifier.widthIn(max=250.dp).fillMaxWidth().height(190.dp).clip(RoundedCornerShape(18.dp)).clickable{showMedia=true},contentScale=androidx.compose.ui.layout.ContentScale.Crop)
                        if(media.isNotBlank() && message.optString("attachment_mime").startsWith("video/")) Surface(onClick={showMedia=true},shape=RoundedCornerShape(18.dp),color=LocalContentColor.current.copy(alpha=.1f)) {
                            Row(Modifier.padding(18.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){Icon(Icons.Rounded.PlayCircleOutline, uiText(com.example.R.string.ui_open_chat_video),Modifier.size(32.dp));Text(uiText(com.example.R.string.ui_video_clip))}
                        }
                        if(media.isNotBlank() && message.optString("attachment_mime").startsWith("audio/")) VoiceMessage(media,message.optString("client_key").ifBlank{"message-${message.optInt("id")}"})
                        if(message.optBoolean("failed")&&message.optString("failure_reason").isNotBlank())Text(message.optString("failure_reason"),fontSize=12.sp)
                        if(message.optBoolean("failed")) Row { TextButton({retry(message.optString("client_key"))},colors=ButtonDefaults.textButtonColors(contentColor=if(mine)outgoingInk else MaterialTheme.colorScheme.primary)){Text(uiText(com.example.R.string.ui_retry))};TextButton({remove(message.optString("client_key"))},colors=ButtonDefaults.textButtonColors(contentColor=if(mine)outgoingInk else MaterialTheme.colorScheme.primary)){Text(uiText(com.example.R.string.ui_delete))}}
                        if(message.optString("call_id").isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(if(message.optString("call_mode") == "video") Icons.Rounded.Videocam else Icons.Rounded.Call, null, Modifier.size(22.dp))
                                Column {
                                    Text(if(message.optString("call_mode") == "video") uiText(com.example.R.string.ui_call_video) else uiText(com.example.R.string.ui_call_voice), fontWeight = FontWeight.Medium, fontSize=14.sp)
                                    Text(when(message.optString("call_status")) { "missed" -> uiText(com.example.R.string.ui_call_missed); "rejected" -> "تم رفض الاتصال"; "ringing" -> "جارٍ الاتصال"; "accepted" -> "مكالمة جارية"; else -> uiText(com.example.R.string.ui_call_ended) }, fontSize = 12.sp)
                                }
                            }
                            if(message.optString("call_status") in listOf("ringing", "accepted")) TextButton(onClick = { join(message.optString("call_id")) }, colors = ButtonDefaults.textButtonColors(contentColor = if(mine) outgoingInk else colors.accent)) { Text(uiText(com.example.R.string.ui_open_call)) }
                        }
                        Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(time, fontSize = 11.sp, color = if(mine) outgoingInk.copy(alpha=.8f) else MaterialTheme.colorScheme.onSurfaceVariant)
                            if(mine) Icon(when {message.optBoolean("failed")->Icons.Rounded.ErrorOutline;message.optBoolean("pending")->Icons.Rounded.Schedule;!message.isNull("read_at")->Icons.Rounded.DoneAll;!message.isNull("delivered_at")->Icons.Rounded.DoneAll;else->Icons.Rounded.Check},when{message.optBoolean("failed")->"تعذّر الإرسال";message.optBoolean("pending")->"بانتظار الإرسال";!message.isNull("read_at")->"قرأها المستلم";!message.isNull("delivered_at")->"وصلت إلى جهاز المستلم";else->"تم إرسال الرسالة"},Modifier.size(14.dp),tint=if(!message.isNull("read_at"))outgoingInk else outgoingInk.copy(alpha=.7f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ConversationTile(person: JSONObject, open: () -> Unit) {
    val time = runCatching { Instant.parse(person.optString("created_at")).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm")) }.getOrDefault("")
    val unread = person.optInt("unread_count",0)
    val isMine = person.optBoolean("is_mine")
    val delivered = person.optString("delivered_at").isNotBlank() && !person.isNull("delivered_at")
    val read = person.optString("read_at").isNotBlank() && !person.isNull("read_at")
    Surface(onClick = open, modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium, shadowElevation = RelaxiaLayout.cardElevation) {
        Row(Modifier.padding(horizontal=RelaxiaLayout.rowInset,vertical=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(RelaxiaLayout.gap)) {
            RelaxiaAvatar(person.publicAccountName(), person.optInt("selected_frame"), 48, person.optString("avatar_url"))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(person.publicAccountName(), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    if(isMine) Icon(
                        if(delivered || read) Icons.Rounded.DoneAll else Icons.Rounded.Done,
                        if(read)"مقروءة" else if(delivered)"تم التسليم" else "مرسلة",
                        Modifier.size(16.dp),
                        tint=if(read) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        person.optString("last_message").ifBlank { "مرفق في المحادثة" },
                        fontSize=14.sp,
                        fontWeight=if(unread>0)FontWeight.SemiBold else FontWeight.Normal,
                        color=if(unread>0)MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines=1,
                        overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(time, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if(unread>0) Badge { Text(unread.coerceAtMost(99).toString() + if(unread>99)"+" else "") }
                else Icon(Icons.Rounded.ChevronLeft, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
