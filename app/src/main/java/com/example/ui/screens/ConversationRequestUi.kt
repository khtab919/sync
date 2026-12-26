package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun ConversationInboxSelector(selected:String, unread:Int, select:(String)->Unit) {
    LazyRow(contentPadding=PaddingValues(horizontal=16.dp),
        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        item{FilterChip(selected=="main",{select("main")},{Text("المحادثات")})}
        item{FilterChip(selected=="requests",{select("requests")},{
            Text(if(unread>0) "الطلبات · " + (if(unread>99)"99+" else unread.toString()) else "الطلبات")
        })}
        item{FilterChip(selected=="ignored",{select("ignored")},{Text("المخفية")})}
    }
}

@Composable
internal fun ConversationRequestBanner(state:ConversationRequestState, busy:Boolean,
    onDecision:(String)->Unit,onBlock:()->Unit) {
    if(state.message.isBlank())return
    Surface(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=6.dp),
        shape=MaterialTheme.shapes.medium,color=MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Text(state.message,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSecondaryContainer)
            if(state.isIncoming) {
                Button(onClick={onDecision("accept")},enabled=!busy,modifier=Modifier.fillMaxWidth()){
                    Text("قبول طلب المراسلة")
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    TextButton(onClick={onDecision("ignore")},enabled=!busy,modifier=Modifier.weight(1f),contentPadding=PaddingValues(horizontal=2.dp)){Text("تجاهل")}
                    TextButton(onClick={onDecision("decline")},enabled=!busy,modifier=Modifier.weight(1f),contentPadding=PaddingValues(horizontal=2.dp)){Text("رفض")}
                    TextButton(onClick=onBlock,enabled=!busy,modifier=Modifier.weight(1f),contentPadding=PaddingValues(horizontal=2.dp)){Text("حظر")}
                }
            }
        }
    }
}
