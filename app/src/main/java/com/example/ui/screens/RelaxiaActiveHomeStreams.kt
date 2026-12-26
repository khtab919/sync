package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import org.json.JSONObject

/** Live pills mean active now, not cached, starting or reconnecting rooms. */
@Composable
internal fun RelaxiaActiveHomeStreams(
    rooms: List<JSONObject>, loading:Boolean, unavailable:Boolean,
    onOpenRoom:(JSONObject)->Unit, onBrowse:()->Unit
) {
    if(unavailable)return
    val visible=rooms.filter{it.optString("id").isNotBlank()&&it.optString("status")=="active"}
        .distinctBy{it.optString("id")}
    if(visible.isEmpty())return
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=3.dp)) {
        val width=(maxWidth-24.dp)/5
        LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            items(visible,key={it.optString("id")}){room->
                val name=room.publicAccountName("owner_name")
                val audio=room.optString("mode")=="audio"
                Column(Modifier.width(width).clickable{onOpenRoom(room)}.semantics{contentDescription=name}.padding(vertical=2.dp),
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    Box(Modifier.size(width.coerceAtMost(64.dp)).border(1.5.dp,Color(0xFFD63069),CircleShape),contentAlignment=Alignment.Center) {
                        ReferenceAvatar(name,room.optInt("selected_frame"),(width-7.dp).coerceAtMost(57.dp).value.toInt(),room.optString("avatar_url"))
                        Text("مباشر",Modifier.align(Alignment.BottomCenter)
                            .background(Color(0xFFC62838),RoundedCornerShape(5.dp)).padding(horizontal=6.dp,vertical=1.dp),
                            fontSize=10.sp,fontWeight=FontWeight.Bold,color=Color.White)
                    }
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(2.dp)) {
                        if(audio)Icon(Icons.Rounded.Mic,"غرفة صوتية",Modifier.size(12.dp),tint=MaterialTheme.colorScheme.primary)
                        if(room.has("viewers")&&room.optLong("viewers",-1)>=0){
                            Icon(Icons.Rounded.Visibility,"عدد المشاهدين",Modifier.size(12.dp))
                            Text(room.optLong("viewers").toString(),fontSize=10.sp,maxLines=1)
                        }
                    }
                }
            }
        }
    }
}
