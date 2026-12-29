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
        item{FilterChip(selected=="main",{select("main")},{Text(uiText(com.example.R.string.ui_chat_list))})}
        item{FilterChip(selected=="requests",{select("requests")},{
            Text(if(unread>0) "الطلبات · " + (if(unread>99)"99+" else unread.toString()) else "الطلبات")
        })}
        item{FilterChip(selected=="ignored",{select("ignored")},{Text(uiText(com.example.R.string.ui_hidden_messages))})}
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
                    Text(uiText(com.example.R.string.ui_accept_message_request))
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    TextButton(onClick={onDecision("ignore")},enabled=!busy,modifier=Modifier.weight(1f),contentPadding=PaddingValues(horizontal=2.dp)){Text(uiText(com.example.R.string.ui_ignore))}
                    TextButton(onClick={onDecision("decline")},enabled=!busy,modifier=Modifier.weight(1f),contentPadding=PaddingValues(horizontal=2.dp)){Text(uiText(com.example.R.string.ui_reject))}
                    TextButton(onClick=onBlock,enabled=!busy,modifier=Modifier.weight(1f),contentPadding=PaddingValues(horizontal=2.dp)){Text(uiText(com.example.R.string.ui_block))}
                }
            }
        }
    }
}
