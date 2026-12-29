package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import java.util.Locale
import java.text.NumberFormat
import org.json.JSONObject

/** Live pills mean active now, not cached, starting or reconnecting rooms. */
@Composable
internal fun RelaxiaActiveHomeStreams(
    rooms: List<JSONObject>, loading:Boolean, unavailable:Boolean,
    onOpenRoom:(JSONObject)->Unit, onBrowse:()->Unit
) {
    val visible=if(unavailable || loading) emptyList() else rooms.filter{
        it.optString("id").isNotBlank() && it.optString("status")=="active"
    }.distinctBy{it.optString("id")}
    if(visible.isEmpty()){
        val label=when {
            loading -> "جارٍ التحقق من البث المباشر…"
            unavailable -> "تعذّر تحميل البث المباشر"
            else -> "لا يوجد بث مباشر الآن"
        }
        // Compact, factual empty state. No fake circles, viewers or room links.
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp).heightIn(min=48.dp)
            .clickable(onClick=onBrowse),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(6.dp)){
            Icon(Icons.Rounded.Sensors,null,Modifier.size(19.dp),tint=MaterialTheme.colorScheme.primary)
            Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,
                color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
            Text(uiText(com.example.R.string.ui_browse),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=1.dp)) {
        // Let names and badges breathe on compact or enlarged text layouts.
        // The strip stays horizontal and can scroll rather than clipping controls.
        val minWidth=if(LocalDensity.current.fontScale>=1.3f)84.dp else 72.dp
        val width=((maxWidth-24.dp)/5).coerceIn(minWidth,104.dp)
        val locale=Locale.forLanguageTag(LocalRelaxiaLanguage.current)
        LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            items(visible,key={it.optString("id")}){room->
                val name=room.publicAccountName("owner_name")
                val audio=room.optString("mode")=="audio"
                val mode=uiText(if(audio)com.example.R.string.ui_audio_room else com.example.R.string.ui_video_broadcast)
                val viewers=room.optLong("viewers",-1L).takeIf{room.has("viewers")&&it>=0L}
                val roomState=if(viewers!=null)uiText(com.example.R.string.ui_room_viewer_fmt,mode,viewers)else mode
                Column(Modifier.width(width).heightIn(min=64.dp).clip(RoundedCornerShape(12.dp)).clickable{onOpenRoom(room)}.semantics{
                    contentDescription=name
                    stateDescription=roomState
                }.padding(vertical=3.dp).testTag("home-live-card"),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)) {
                    Box(Modifier.size(width.coerceAtMost(64.dp)).border(1.5.dp,MaterialTheme.colorScheme.primary,CircleShape),contentAlignment=Alignment.Center) {
                        ReferenceAvatar(name,room.optInt("selected_frame"),(width-7.dp).coerceAtMost(57.dp).value.toInt(),room.optString("avatar_url"))
                        Text(uiText(com.example.R.string.ui_live),Modifier.align(Alignment.BottomCenter)
                            .background(Color(0xFFC62838),RoundedCornerShape(5.dp)).padding(horizontal=6.dp,vertical=1.dp),
                            fontSize=10.sp,fontWeight=FontWeight.Bold,color=Color.White)
                    }
                    Text(name,Modifier.fillMaxWidth().testTag("home-live-host-name"),style=MaterialTheme.typography.labelMedium,
                        fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis,
                        textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                    if(viewers!=null)Row(Modifier.testTag("home-live-viewer-count"),
                        horizontalArrangement=Arrangement.spacedBy(3.dp),verticalAlignment=Alignment.CenterVertically){
                        Icon(Icons.Rounded.Person,null,Modifier.size(12.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(NumberFormat.getIntegerInstance(locale).format(viewers),style=MaterialTheme.typography.labelSmall,
                            color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
