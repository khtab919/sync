package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.api.LayaliApi
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun PublicationComments(api:LayaliApi,kind:String,id:Int,count:Long?=null,onCount:(Long)->Unit={}){
    var open by remember(kind,id){mutableStateOf(false)}
    TextButton({open=true},contentPadding=PaddingValues(horizontal=2.dp)){
        Icon(Icons.Rounded.ChatBubbleOutline,"التعليقات",Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text(count?.let{"تعليق $it"}?:"التعليقات",style=MaterialTheme.typography.labelSmall,maxLines=1)
    }
    if(!open)return
    val scope=rememberCoroutineScope()
    val path="/api/publications/$kind/$id/comments"
    var text by remember{mutableStateOf("")}
    var rows by remember{mutableStateOf(emptyList<JSONObject>())}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    fun load(send:Boolean){
        if(busy)return
        busy=true;error=""
        scope.launch{
            try{
                val response=if(send)api.request(path,"POST",JSONObject().put("body",text.trim()))else api.request(path)
                val list=response.getJSONArray("items")
                response.optLong("comment_count",-1).takeIf{it>=0}?.let(onCount)
                rows=(0 until list.length()).map{list.getJSONObject(it)}
                if(send)text=""
            }catch(e:CancellationException){throw e}catch(e:Exception){error=if(e.message=="comments_closed")"التعليقات مغلقة" else "تعذّر تحديث التعليقات"}finally{busy=false}
        }
    }
    LaunchedEffect(path){load(false)}
    AlertDialog(onDismissRequest={open=false},title={Text("التعليقات")},text={Column{
        LazyColumn(Modifier.fillMaxWidth().heightIn(max=250.dp)){
            items(rows){row->
                Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    ReferenceAvatar(row.publicAccountName("name"),row.optInt("selected_frame"),38,row.optString("avatar_url"))
                    Column(Modifier.weight(1f)){
                        Text(row.publicAccountName("name"),style=MaterialTheme.typography.labelMedium)
                        Text(row.optString("body"))
                    }
                }
            }
        }
        if(rows.isEmpty()&&!busy&&error.isBlank())Text("كن أول من يعلّق")
        if(error.isNotBlank())Text(error)
        OutlinedTextField(text,{text=it.take(500)},label={Text("اكتب تعليقًا…")})
    }},confirmButton={TextButton({load(true)},enabled=!busy&&text.isNotBlank()){Text("إرسال")}},
    dismissButton={TextButton({open=false}){Text("إغلاق")}})
}
