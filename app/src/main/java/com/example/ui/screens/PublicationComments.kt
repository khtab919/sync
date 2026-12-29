package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.api.LayaliApi
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Actual publication comment endpoint in a dedicated, keyboard-safe bottom sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PublicationComments(
    api:LayaliApi,kind:String,id:Int,count:Long?=null,onCount:(Long)->Unit={},stacked:Boolean=false,darkOverlay:Boolean=false
){
    var open by remember(kind,id){mutableStateOf(false)}
    TextButton({open=true},modifier=Modifier.heightIn(min=48.dp).testTag("publication-comment-trigger"),
        colors=if(darkOverlay)ButtonDefaults.textButtonColors(contentColor=Color.White) else ButtonDefaults.textButtonColors(),
        contentPadding=PaddingValues(horizontal=2.dp)){
        if(stacked)Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(2.dp)){
            Icon(Icons.Rounded.ChatBubbleOutline, uiText(com.example.R.string.ui_comments),Modifier.size(20.dp))
            Text(count?.let{uiText(com.example.R.string.ui_comment_label_count,it)}?:uiText(com.example.R.string.ui_comments),style=MaterialTheme.typography.labelSmall,maxLines=1)
        }else{
            Icon(Icons.Rounded.ChatBubbleOutline, uiText(com.example.R.string.ui_comments),Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(count?.let{uiText(com.example.R.string.ui_comment_label_count,it)}?:uiText(com.example.R.string.ui_comments),style=MaterialTheme.typography.labelSmall,maxLines=1)
        }
    }
    if(!open)return
    val scope=rememberCoroutineScope()
    val path="/api/publications/$kind/$id/comments"
    var text by remember{mutableStateOf("")}
    var rows by remember{mutableStateOf(emptyList<JSONObject>())}
    var busy by remember{mutableStateOf(false)}
    var sending by remember{mutableStateOf(false)}
    var loaded by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    var total by remember(count){mutableStateOf(count)}
    val state=rememberModalBottomSheetState(skipPartiallyExpanded=true,
        confirmValueChange={value->value!=SheetValue.Hidden||!sending})
    val listState=rememberLazyListState()
    fun load(send:Boolean){
        if(busy)return
        val draft=text.trim()
        busy=true;sending=send;error=""
        scope.launch{
            try{
                val response=api.request(path,if(send)"POST" else "GET",if(send)JSONObject().put("body",draft) else null)
                val list=response.getJSONArray("items")
                response.optLong("comment_count",-1).takeIf{it>=0}?.let{total=it;onCount(it)}
                rows=(0 until list.length()).map{list.getJSONObject(it)}.distinctBy{it.optInt("id")}
                loaded=true
                if(send){if(text.trim()==draft)text="";if(rows.isNotEmpty())listState.requestScrollToItem(0)}
            }catch(e:CancellationException){throw e}catch(e:Exception){error=if(e.message=="comments_closed")"التعليقات مغلقة" else "تعذّر تحديث التعليقات. لم يُمسح نصك."}
            finally{busy=false;sending=false}
        }
    }
    LaunchedEffect(path){load(false)}
    ModalBottomSheet(
        onDismissRequest={if(!sending)open=false},sheetState=state,
        containerColor=MaterialTheme.colorScheme.surface,contentColor=MaterialTheme.colorScheme.onSurface,
        shape=RoundedCornerShape(topStart=24.dp,topEnd=24.dp),
        dragHandle={BottomSheetDefaults.DragHandle()}
    ){
        Column(Modifier.fillMaxWidth().fillMaxHeight(.78f).imePadding().navigationBarsPadding()
            .padding(horizontal=16.dp).testTag("publication-comment-sheet"),
            verticalArrangement=Arrangement.spacedBy(6.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    Text(uiText(com.example.R.string.ui_comments),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                    total?.let{Text(uiText(com.example.R.string.ui_comment_count, it),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                }
                IconButton({load(false)},enabled=!busy,modifier=Modifier.size(48.dp).testTag("publication-comment-refresh")){
                    Icon(Icons.Rounded.Refresh,uiText(com.example.R.string.ui_refresh))
                }
                IconButton({open=false},enabled=!sending,modifier=Modifier.size(48.dp)){
                    Icon(Icons.Rounded.Close, uiText(com.example.R.string.ui_close_comments))
                }
            }
            HorizontalDivider()
            Box(Modifier.weight(1f).fillMaxWidth()){
                if(busy&&!loaded)CircularProgressIndicator(Modifier.align(Alignment.Center).size(30.dp))
                else if(rows.isEmpty()&&error.isBlank())Text(uiText(com.example.R.string.ui_first_comment),Modifier.align(Alignment.Center),
                    color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)
                else LazyColumn(Modifier.fillMaxSize().testTag("publication-comment-list"),state=listState,reverseLayout=true,
                    verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(vertical=4.dp)){
                    items(rows,key={it.optInt("id")},contentType={"publication-comment"}){row->
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            ReferenceAvatar(row.publicAccountName("name"),row.optInt("selected_frame"),36,row.optString("avatar_url"))
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                                Text(row.publicAccountName("name"),style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.SemiBold)
                                Text(row.optString("body"),style=MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
            if(error.isNotBlank())Row(Modifier.fillMaxWidth().semantics{liveRegion=LiveRegionMode.Polite},
                verticalAlignment=Alignment.CenterVertically){
                Text(localizedAppNotice(error),Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)
                if(!loaded)TextButton({load(false)},enabled=!busy){Text(uiText(com.example.R.string.ui_retry))}
            }
            if(busy&&loaded)LinearProgressIndicator(Modifier.fillMaxWidth())
            PublicationCommentComposer(text,{text=it.take(500)},sending,busy){load(true)}
        }
    }
}

/** Compact controls preserve room for the text field and keep the send target
 * visible above the IME even with large translated labels or narrow screens. */
@Composable
internal fun PublicationCommentComposer(text:String,onText:(String)->Unit,sending:Boolean,busy:Boolean,onSend:()->Unit){
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom=8.dp)){
        val compact=maxWidth<260.dp||LocalDensity.current.fontScale>=1.5f
        val canSend=!busy&&!sending&&text.isNotBlank()
        Row(Modifier.fillMaxWidth().testTag("publication-comment-composer"),
            horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
            OutlinedTextField(text,{onText(it.take(500))},enabled=!sending,modifier=Modifier.weight(1f).testTag("publication-comment-input"),
                shape=RoundedCornerShape(18.dp),maxLines=3,label={Text(uiText(com.example.R.string.ui_write_comment))})
            if(compact)FilledIconButton(onSend,enabled=canSend,modifier=Modifier.size(52.dp).testTag("publication-comment-send")){
                Icon(Icons.AutoMirrored.Rounded.Send,uiText(com.example.R.string.ui_send),Modifier.size(22.dp))
            }else Button(onSend,enabled=canSend,modifier=Modifier.heightIn(min=48.dp).testTag("publication-comment-send"),
                contentPadding=PaddingValues(horizontal=12.dp,vertical=8.dp)){
                Icon(Icons.AutoMirrored.Rounded.Send,null,Modifier.size(18.dp));Spacer(Modifier.width(4.dp));Text(uiText(com.example.R.string.ui_send))
            }
        }
    }
}
