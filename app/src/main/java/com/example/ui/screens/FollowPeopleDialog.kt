package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.api.LayaliApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
internal fun FollowPeopleDialog(api: LayaliApi, accountId:Int, kind:String, onDismiss:()->Unit, onProfile:(Int)->Unit) {
    val scope=rememberCoroutineScope()
    var people by remember(accountId,kind) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var cursor by remember(accountId,kind) { mutableStateOf("") }
    var busy by remember(accountId,kind) { mutableStateOf(true) }
    var error by remember(accountId,kind) { mutableStateOf("") }
    val session=remember(accountId,kind) { api.token }
    suspend fun load(append:Boolean=false) {
        busy=true;error=""
        try {
            val result=api.request("/api/people/$accountId?kind=$kind"+if(append) "&after=$cursor" else "")
            if(session!=api.token)return
            val data=result.getJSONArray("items")
            val fresh=(0 until data.length()).map { data.getJSONObject(it) }
            people=(if(append) people+fresh else fresh).distinctBy{it.optInt("id")}
            cursor=if(result.isNull("next"))"" else result.optString("next")
        } catch(e: CancellationException){throw e}
        catch(e: Exception){error="تعذر تحميل القائمة. أعد المحاولة."}
        finally{busy=false}
    }
    LaunchedEffect(accountId,kind){load()}
    AlertDialog(onDismissRequest=onDismiss,
        title={Text(when(kind){"requests"->uiText(com.example.R.string.ui_follow_requests);"following"->"يتابع";else->uiText(com.example.R.string.ui_notification_followers)})},
        text={
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
                if(error.isNotBlank()) {
                    Text(error,color=MaterialTheme.colorScheme.error)
                    TextButton(onClick={scope.launch{load()}},enabled=!busy){Text(uiText(com.example.R.string.ui_retry))}
                }
                if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if(!busy&&people.isEmpty()&&error.isBlank())
                    Text(if(kind=="requests")"لا توجد طلبات معلّقة." else "القائمة فارغة.")
                LazyColumn(Modifier.fillMaxWidth().heightIn(max=420.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    items(people,key={it.optInt("id")}){person->
                        val id=person.optInt("id")
                        Column(verticalArrangement=Arrangement.spacedBy(5.dp)){
                            Row(Modifier.fillMaxWidth().clickable{onProfile(id)},verticalAlignment=Alignment.CenterVertically,
                                horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                ReferenceAvatar(person.optString("name"),person.optInt("selected_frame"),42,person.optString("avatar_url"))
                                Column(Modifier.weight(1f)){
                                    Text(person.optString("name"),fontWeight=FontWeight.SemiBold)
                                    Text("ID: "+person.optString("public_id"),style=MaterialTheme.typography.labelSmall)
                                }
                            }
                            if(kind=="requests") Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                for(action in listOf("accept","decline")){
                                    OutlinedButton(onClick={
                                        busy=true;error=""
                                        scope.launch{
                                            try {
                                                api.request("/api/follow-requests/$id","POST",JSONObject().put("action",action))
                                                if(session==api.token) people=people.filterNot{it.optInt("id")==id}
                                            }catch(e:CancellationException){throw e}
                                            catch(e:Exception){error="تعذر تحديث الطلب. أعد المحاولة."}
                                            finally{busy=false}
                                        }
                                    },enabled=!busy,modifier=Modifier.weight(1f)){
                                        Text(if(action=="accept")uiText(com.example.R.string.ui_accept) else uiText(com.example.R.string.ui_reject))
                                    }
                                }
                            }
                            HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                    if(cursor.isNotBlank()) item { TextButton(onClick={scope.launch{load(true)}},enabled=!busy){Text(uiText(com.example.R.string.ui_show_more))} }
                }
            }
        },
        confirmButton={TextButton(onClick=onDismiss){Text(uiText(com.example.R.string.ui_close))}})
}
