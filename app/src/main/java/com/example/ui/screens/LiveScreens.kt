package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.webkit.*
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.filled.*

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import com.example.R
import com.example.media.RoomAudioShares
import com.example.media.RoomAudioShareItem
import com.example.media.RoomAudioSharePrompt
import com.example.media.RoomAudioLibraryDialog
import com.example.media.RoomAudioLibrary
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.api.LayaliApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray
import java.net.URLEncoder

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LiveLobbyFilters(selected: String, onSelect: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("all" to uiText(com.example.R.string.ui_all), "audio" to uiText(com.example.R.string.ui_audio_filter), "video" to uiText(com.example.R.string.ui_video), "free" to uiText(com.example.R.string.ui_free_filter), "paid" to uiText(com.example.R.string.ui_paid_filter))
            .forEach { (key, label) ->
                FilterChip(
                    selected = selected == key,
                    onClick = { onSelect(key) },
                    label = { Text(label) }
                )
            }
    }
}

@Composable
internal fun LiveLobbyUnavailable(detail: String, refreshing: Boolean, retry: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.large) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(uiText(com.example.R.string.ui_no_live), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (detail.isNotBlank()) {
                Text(localizedAppNotice(detail), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = retry, enabled = !refreshing) {
                Text(if (refreshing) uiText(com.example.R.string.ui_connecting) else uiText(com.example.R.string.ui_retry))
            }
        }
    }
}

private fun liveError(e:Exception)=when(e.message){
    "live_update_required"->"يلزم تحديث خادم Relaxia لتشغيل هذه النسخة من الغرف."
    "live_not_configured"->"خدمة الصوت والصورة غير مفعّلة على الخادم."
    "live_server_unavailable"->"تعذّر الاتصال بخدمة الصوت والصورة. حاول بعد قليل."
    "invalid_input"->"تحقّق من عنوان البث وإعدادات الغرفة."
    "invalid_stage_mode","invalid_live_limits"->"تحقق من عدد المتحدثين والمشاهدين ومدة الخدمة."
    "already_broadcasting"->"لديك بث جارٍ بالفعل. أنهِ الجلسة السابقة أولًا."
    "live_capacity"->"اكتمل العدد المسموح لهذه الجلسة."
    "host_not_transmitting"->"صاحب البث يعيد الاتصال. حاول بعد قليل."
    "invitation_required"->"هذا البث مخصص للمدعوين."
    "broadcast_forbidden"->"لا يملك حسابك صلاحية دخول هذا البث."
    "broadcast_ended"->"انتهى البث."
    "unknown_invited_user"->"تحقق من أرقام الحسابات العامة للمدعوين (5 أرقام)."
    "admission_refunded"->"أُعيد مبلغ هذه الجلسة؛ لا يتاح دخولها بهذا الطلب."
    else->commerceError(e)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun LiveLobby(api:LayaliApi,baseUrl:String,openProfile:(Int)->Unit,buy:()->Unit,initialFilter:String="all",initialCreate:Boolean=false,initialRoomId:String="",minimized:Boolean=false,onMinimize:(String)->Unit={},onMicStatus:(String)->Unit={},onRoomMessage:(Int,String)->Unit={_,_->},onSessionClosed:()->Unit={},back:()->Unit){
    val scope=rememberCoroutineScope();var rows by remember{mutableStateOf<List<JSONObject>>(emptyList())};var error by remember{mutableStateOf("")};var query by remember{mutableStateOf("")}
    var allowed by remember{mutableStateOf(false)};var available by remember{mutableStateOf(false)};var maximumLimit by remember{mutableIntStateOf(25)};var busy by remember{mutableStateOf(false)};var create by remember(initialCreate){mutableStateOf(initialCreate)}
    var title by remember{mutableStateOf("")};var privateLive by remember{mutableStateOf(false)};var inviteOnly by remember{mutableStateOf(false)};var invites by remember{mutableStateOf("")}
    var price by remember{mutableStateOf("100")};var limit by remember{mutableStateOf("25")};var minimum by remember{mutableStateOf("30")};var gifts by remember{mutableStateOf(true)}
    var roomFilter by remember(initialFilter){mutableStateOf(if(initialFilter in listOf("audio","video","free","paid"))initialFilter else "all")};var audioOnly by remember(initialFilter){mutableStateOf(initialFilter=="audio")};var speakers by remember(initialFilter){mutableStateOf(if(initialFilter=="audio")"9" else "1")};var giftGoal by remember{mutableStateOf("0")}
    var selected by remember{mutableStateOf<JSONObject?>(null)};var active by remember{mutableStateOf<JSONObject?>(null)};var activeId by remember{mutableStateOf("")}
    var listError by remember { mutableStateOf("") }
    var appliedQuery by remember { mutableStateOf("") }
    var refreshingList by remember { mutableStateOf(true) }
    var checkedLive by remember { mutableStateOf(false) }
    var listRefresh by remember { mutableIntStateOf(0) }
    var ownRoomId by remember { mutableStateOf("") }
    var pendingHostRoom by remember { mutableStateOf("") }
    val resumableHostRoom = pendingHostRoom.ifBlank { ownRoomId }
    var roomPassword by remember{mutableStateOf("")}
    var switchTarget by remember { mutableStateOf<JSONObject?>(null) }

    // A home card deep-links into this actual broadcast, with the existing
    // paid-room confirmation intact. Do not auto-charge or create a room.
    var homeSelectionHandled by remember(initialRoomId){ mutableStateOf(false) }
    LaunchedEffect(rows,initialRoomId){
        if(initialRoomId.isNotBlank()&&!homeSelectionHandled){
            val target=rows.firstOrNull{it.optString("id")==initialRoomId}
            if(target!=null){
                selected=target
                homeSelectionHandled=true
            }
        }
    }
    fun act(block:suspend()->Unit){if(busy)return;busy=true;error="";scope.launch{try{block()}catch(e:CancellationException){throw e}catch(e:Exception){error=liveError(e)}finally{busy=false}}}
    fun enter(row:JSONObject){act{
        val payload=JSONObject().put("confirmed",true).put("price_cents",row.optLong("price_cents"))
        if(row.optBoolean("password_protected"))payload.put("password",roomPassword)
        active=api.request("/api/live/${row.getString("id")}/admission","POST",payload)
        roomPassword=""
        activeId=row.getString("id");selected=null
    }}
    LaunchedEffect(switchTarget,active) {
        val next=switchTarget
        if(next!=null && active==null){
            switchTarget=null
            enter(next)
        }
    }
    suspend fun resumeHostRoom(roomId: String) {
        try {
            val ticket = api.request("/api/live/$roomId/admission", "POST", JSONObject())
            activeId = roomId
            active = ticket
            pendingHostRoom = ""
            create = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e.message in setOf("broadcast_unavailable", "broadcast_ended")) {
                pendingHostRoom = ""
                ownRoomId = ""
                listRefresh++
            }
            throw e
        }
    }
    LaunchedEffect(query) {
        delay(320)
        appliedQuery = query.trim()
    }
    LaunchedEffect(appliedQuery, listRefresh, activeId, active != null) {
        if (active != null) return@LaunchedEffect
        refreshingList = true
        var retryDelay = 5000L
        while (true) {
            try {
                val result = api.request("/api/live?q=" + URLEncoder.encode(appliedQuery, "UTF-8"))
                if (result.optInt("stage_version") < 3) throw IllegalStateException("live_update_required")
                val items = result.optJSONArray("items")
                rows = if (items == null) emptyList() else (0 until items.length()).map { items.getJSONObject(it) }
                allowed = result.optBoolean("can_broadcast")
                available = result.optBoolean("available")
                maximumLimit = result.optInt("max_viewers", 25)
                ownRoomId = if (result.isNull("own_room_id")) "" else result.optString("own_room_id")
                listError = if (available) "" else liveError(
                    IllegalStateException(result.optString("unavailable_reason").ifBlank { "live_server_unavailable" })
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                available = false
                listError = liveError(e)
            } finally {
                checkedLive = true
                refreshingList = false
            }
            delay(retryDelay)
            retryDelay = if (listError.isBlank()) 5000L else (retryDelay * 2).coerceAtMost(30000L)
        }
    }
    active?.let{room->
        val broadcastId=activeId
        // Only unrestricted free video rooms may be opened by a gesture.
        // Paid/password/invite-only rooms keep the original confirmation flow.
        val browseRooms=rows.filter { r->
            r.optString("mode")=="video" && !r.optBoolean("private") &&
            !r.optBoolean("password_protected") && !r.optBoolean("invite_only") &&
            !r.optBoolean("owner") && r.optLong("price_cents")==0L
        }
        val canSwipe=!room.optBoolean("owner")&&room.optString("mode")=="video"&&
            !minimized&&browseRooms.any{it.optString("id")!=broadcastId}
        var memberId by remember(broadcastId){mutableIntStateOf(0)}
        var member by remember(memberId){mutableStateOf<JSONObject?>(null)}
        var memberError by remember(memberId){mutableStateOf("")}
        LaunchedEffect(memberId){
            if(memberId<=0)return@LaunchedEffect
            while(true){
                try { member=api.request("/api/creators/$memberId");memberError="" }
                catch(e:CancellationException){throw e}
                catch(e:Exception){memberError=liveError(e)}
                delay(3000)
            }
        }
        // A WebView failure must not silently end an owner's live room or charge a paid guest again.
        key(room.optString("ticket")){
            LiveRoomView(
                baseUrl=baseUrl,
                bootstrap=room,
                api=api,
                profile={id->memberId=id},
                minimized=minimized,
                onMinimize=onMinimize,
                onMicStatus=onMicStatus,
                onRoomMessage=onRoomMessage,
                onBrowse=if(canSwipe) ({ direction:Int ->
                    if(!busy&&switchTarget==null){
                        val index=browseRooms.indexOfFirst{it.optString("id")==broadcastId}
                        val next=if(index<0) browseRooms.firstOrNull() else
                            browseRooms.getOrNull((index+direction+browseRooms.size)%browseRooms.size)
                        if(next!=null&&next.optString("id")!=broadcastId){
                            selected=null;roomPassword="";switchTarget=next;active=null
                        }
                    }
                }) else null,
                retry={
                    if(broadcastId.isNotBlank() && !busy){
                        // Unmount the existing WebView before opening a new one so its
                        // media captures cannot race the next live-room instance.
                        active=null
                        act{
                            val fresh=api.request("/api/live/$broadcastId/admission","POST",JSONObject())
                            active=fresh
                        }
                    }
                },
                finish={
                    // Only leave after LiveRoomView verifies authoritative completion.
                    // Never submit a second end POST after the WebView closes the room.
                    onSessionClosed()
                    active = null
                    if (room.optBoolean("owner")) {
                        ownRoomId = ""
                        pendingHostRoom = ""
                        listRefresh++
                    }
                },
                onTopup=buy
            )
        }
        if(memberId>0) AlertDialog(
            onDismissRequest={memberId=0}, title={Text(uiText(com.example.R.string.ui_profile))},
            text={
                val person=member
                if(person!=null) Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    val name=person.publicAccountName()
                    ReferenceAvatar(name,person.optInt("selected_frame"),72,person.optString("avatar_url"))
                    Text(name,style=MaterialTheme.typography.titleMedium)
                    Text("ID: "+person.optString("public_id"))
                    RelaxiaLevelBadge(person.optInt("level"))
                    if(person.optInt("vip_tier")>0) Text("VIP "+person.optInt("vip_tier"))
                    if(person.optBoolean("identity_verified")) Text(uiText(com.example.R.string.ui_verified_diacritic))
                    if(person.optString("bio").isNotBlank()) Text(person.optString("bio"))
                } else if(memberError.isNotBlank()) Text(memberError) else CircularProgressIndicator()
            },
            confirmButton={TextButton(onClick={memberId=0}){Text(uiText(com.example.R.string.ui_return_room))}}
        )
        return
    }
    // Host routes render the actual pre-live setup immediately, without mounting
    // the browsing lobby underneath it (no preliminary screen flash).
    if(!create){
    val filteredRooms = remember(rows, roomFilter) {
        rows.filter { room ->
            when (roomFilter) {
                "audio", "video" -> room.optString("mode") == roomFilter
                "free" -> !room.optBoolean("private")
                "paid" -> room.optBoolean("private")
                else -> true
            }
        }
    }
    Scaffold(topBar = {
        CenterAlignedTopAppBar(
            title = { Text(uiText(com.example.R.string.ui_live_and_rooms), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) },
            navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, uiText(com.example.R.string.ui_back)) } },
            actions = { IconButton(buy) { Icon(Icons.Rounded.AccountBalanceWallet, uiText(com.example.R.string.ui_balance)) } },
            colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background)
        )
    }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (available && allowed) item(key = "broadcast_action") {
                Button(
                    onClick = {
                        if (resumableHostRoom.isNotBlank()) act { resumeHostRoom(resumableHostRoom) }
                        else create = true
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (resumableHostRoom.isNotBlank()) uiText(com.example.R.string.ui_resume_live) else uiText(com.example.R.string.ui_start_live))
                }
            }
            if (busy) item(key = "action_loading") { LuxuryLoadingStatus(uiText(com.example.R.string.ui_connecting_room)) }
            if (error.isNotBlank()) item(key = "action_error") {
                Text(localizedAppNotice(error), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            if (!checkedLive) item(key = "initial_loading") { LuxuryLoadingStatus(uiText(com.example.R.string.ui_check_live)) }
            if (checkedLive && !available) item(key = "unavailable") {
                LiveLobbyUnavailable(listError, refreshingList) {
                    refreshingList = true
                    listRefresh++
                }
            }
            if (available) {
                item(key = "room_search") {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it.take(100) },
                        label = { Text(uiText(com.example.R.string.ui_search_room)) },
                        leadingIcon = { Icon(Icons.Rounded.Search, null) },
                        trailingIcon = if (query.isEmpty()) null else ({
                            IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, uiText(com.example.R.string.ui_clear_search)) }
                        }),
                        singleLine = true,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item(key = "room_filters") {
                    LiveLobbyFilters(roomFilter) { roomFilter = it }
                }
                if (query.trim() != appliedQuery || refreshingList) {
                    item(key = "results_loading") { LuxuryLoadingStatus(uiText(com.example.R.string.ui_refresh_rooms)) }
                } else if (filteredRooms.isEmpty()) {
                    item(key = "empty_rooms") {
                        ReferenceEmpty(
                            Icons.Rounded.MicNone,
                            if (appliedQuery.isNotEmpty()) "لا توجد نتائج" else "لا توجد غرف نشطة الآن",
                            if (appliedQuery.isNotEmpty() || roomFilter != "all") "جرّب كلمة بحث أو فلترًا آخر."
                            else "ستظهر هنا الغرف فور بدء البث."
                        )
                    }
                }
                if (query.trim() == appliedQuery && !refreshingList) {
                    items(filteredRooms, key = { it.getString("id") }) { row -> LiveBroadcastCard(row) { selected = row } }
                }
                item(key = "room_recording_notice") {
                    Text(uiText(com.example.R.string.ui_live_recording_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
    selected?.let{row->
        LiveAdmissionDialog(row,roomPassword,busy,error,
            onPassword={roomPassword=it},
            onJoin={enter(row)},
            onClose={selected=null;roomPassword="";error=""},
            onProfile={selected=null;roomPassword="";openProfile(row.optInt("owner_id"))})
    }
    }
    if(create){LiveHostSetupScreen(onClose={if(initialCreate)back() else { create=false; error="" }},audioOnly=audioOnly,onAudioOnlyChange={if(audioOnly!=it){audioOnly=it;speakers=if(it)"9"else"1"}},title=title,onTitleChange={title=it},privateLive=privateLive,onPrivateLiveChange={privateLive=it},price=price,onPriceChange={price=it},inviteOnly=inviteOnly,onInviteOnlyChange={inviteOnly=it},invites=invites,onInvitesChange={invites=it},speakers=speakers,onSpeakersChange={speakers=it},limit=limit,onLimitChange={limit=it},minimum=minimum,onMinimumChange={minimum=it},gifts=gifts,onGiftsChange={gifts=it},giftGoal=giftGoal,onGiftGoalChange={giftGoal=it},maximumLimit=maximumLimit,busy=busy||!allowed||!available,
        error=error.ifBlank {
            when {
                !checkedLive -> ""
                listError.isNotBlank() -> listError
                !allowed -> "هذا الحساب غير مخوّل لبدء بث حاليًا."
                else -> ""
            }
        },
        resuming=resumableHostRoom.isNotBlank(),
        checkingReadiness=!checkedLive || refreshingList,
        retryReadiness=if(checkedLive && !available && listError.isNotBlank()) ({
            if(!refreshingList && !busy) {
                refreshingList = true
                listRefresh++
            }
        }) else null,
        onStartStream={
            act {
                if (resumableHostRoom.isNotBlank()) {
                    resumeHostRoom(resumableHostRoom)
                    return@act
                }
                val p=price.toIntOrNull()?:0
                val n=limit.toIntOrNull()?:0
                val m=minimum.toIntOrNull()?:0
                val t=title.trim().ifEmpty{if(audioOnly)"غرفة صوتية" else "بث مباشر"}
                if(!liveHostSettingsValid(title,limit,minimum,privateLive,price,maximumLimit))
                    throw IllegalArgumentException("invalid_input")
                val row=api.request("/api/live","POST",JSONObject()
                    .put("title",t).put("private",privateLive).put("invite_only",inviteOnly)
                    .put("price_cents",p).put("max_viewers",n).put("minimum_seconds",m)
                    .put("gifts_enabled",gifts).put("mode",if(audioOnly)"audio"else"video")
                    .put("max_speakers",speakers.toInt()).put("gift_goal_cents",giftGoal.toIntOrNull()?:0)
                    .put("invite_names",JSONArray(if(inviteOnly) publicInviteIdentifiers(invites) else emptyList<String>())))
                val roomId = row.getString("id")
                pendingHostRoom = roomId
                ownRoomId = roomId
                resumeHostRoom(roomId)
            }
        })
    }
}

/** Keep the selected admission and its password/price immutable while the server
 * is confirming a join. Never imply or initiate an admission from the dialog
 * merely by showing it. */
@Composable
internal fun LiveAdmissionDialog(row:JSONObject,password:String,busy:Boolean,error:String,
    onPassword:(String)->Unit,onJoin:()->Unit,onClose:()->Unit,onProfile:()->Unit){
    AlertDialog(
        onDismissRequest={if(!busy)onClose()},
        title={Text(row.optString("title"))},
        text={
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                if(error.isNotBlank())Text(localizedAppNotice(error),color=MaterialTheme.colorScheme.error)
                Text(row.publicAccountName("owner_name"))
                Text(when{
                    row.optBoolean("private")->uiText(com.example.R.string.ui_paid_entry_price,row.optLong("price_cents").toString())
                    row.optBoolean("invite_only")->uiText(com.example.R.string.ui_invite_only)
                    else->uiText(com.example.R.string.ui_free_content)
                })
                if(row.optBoolean("password_protected")){
                    OutlinedTextField(value=password,onValueChange={onPassword(it.take(40))},
                        enabled=!busy,label={Text(uiText(com.example.R.string.ui_room_password))},
                        visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        singleLine=true,modifier=Modifier.fillMaxWidth().testTag("live-admission-password"))
                }
                Text(row.optString("refund_policy"),style=MaterialTheme.typography.bodySmall)
                TextButton(onProfile,enabled=!busy,modifier=Modifier.heightIn(min=48.dp).testTag("live-admission-profile")){
                    Text(uiText(com.example.R.string.ui_view_profile))
                }
                if(busy){
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(uiText(com.example.R.string.ui_connecting_room),Modifier.semantics{liveRegion=LiveRegionMode.Polite},
                        style=MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton={
            TextButton(onJoin,enabled=!busy&&(!row.optBoolean("password_protected")||password.length>=4),
                modifier=Modifier.heightIn(min=48.dp).testTag("live-admission-confirm")){
                Text(if(row.optBoolean("private"))uiText(com.example.R.string.ui_live_join_confirm)
                    else if(row.optString("mode")=="audio")"دخول الغرفة"else"مشاهدة")
            }
        },
        dismissButton={TextButton(onClose,enabled=!busy,modifier=Modifier.heightIn(min=48.dp).testTag("live-admission-cancel")){
            Text(uiText(com.example.R.string.ui_cancel))
        }}
    )
}

@Composable
internal fun LiveRoomEndDialog(pending:Boolean,error:String,onCancel:()->Unit,onConfirm:()->Unit){
    AlertDialog(
        onDismissRequest={if(!pending)onCancel()},
        title={Text(uiText(com.example.R.string.ui_end_live))},
        text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text(uiText(com.example.R.string.ui_end_live_confirm))
            if(pending)Text(uiText(com.example.R.string.ui_live_end_wait),modifier=Modifier.semantics{liveRegion=LiveRegionMode.Polite})
            if(error.isNotBlank())Text(localizedAppNotice(error),color=MaterialTheme.colorScheme.error,modifier=Modifier.semantics{liveRegion=LiveRegionMode.Polite})
        }},
        dismissButton={TextButton(onClick=onCancel,enabled=!pending){Text(uiText(com.example.R.string.ui_cancel))}},
        confirmButton={Button(onClick=onConfirm,enabled=!pending,colors=ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.error,contentColor=MaterialTheme.colorScheme.onError)){Text(if(pending)uiText(com.example.R.string.ui_live_ending) else uiText(com.example.R.string.ui_confirm))}}
    )
}

internal const val ROOM_AUDIO_MAX_BYTES=24L*1024*1024
internal fun roomAudioDirectLibraryAllowed(enabled:Boolean,sdk:Int):Boolean =
    enabled&&RoomAudioLibrary.permissionFor(sdk)!=null
internal enum class RoomAudioChooserContract { DENIED, LEGACY, DIRECT }
internal fun roomAudioChooserContract(raw:String?,supportsDirect:Boolean):RoomAudioChooserContract=when(raw){
    "\"legacy-v1\""->RoomAudioChooserContract.LEGACY
    "\"direct-v1\""->if(supportsDirect)RoomAudioChooserContract.DIRECT else RoomAudioChooserContract.DENIED
    else->RoomAudioChooserContract.DENIED
}
internal fun roomAudioChooserAllowed(enabled:Boolean,trustedRoom:Boolean,types:Array<out String>,single:Boolean,capture:Boolean):Boolean{
    val accepted=types.flatMap{it.split(",")}.map{it.trim()}.filter{it.isNotEmpty()}
    return enabled&&trustedRoom&&single&&!capture&&accepted.isNotEmpty()&&accepted.all{it.startsWith("audio/")}
}
internal fun roomAudioDocumentAllowed(scheme:String?,authority:String?,mime:String?,size:Long?,granted:Boolean,ownPackage:String):Boolean =
    scheme=="content"&&!authority.isNullOrBlank()&&authority!=ownPackage&&
        !authority.startsWith("$ownPackage.")&&mime?.startsWith("audio/")==true&&
        size!=null&&size in 1L..ROOM_AUDIO_MAX_BYTES&&granted

@Composable internal fun LiveRoomView(baseUrl:String,bootstrap:JSONObject,api:LayaliApi,profile:((Int)->Unit)?=null,retry:()->Unit,finish:()->Unit,onTopup:()->Unit={},minimized:Boolean=false,onMinimize:(String)->Unit={},onMicStatus:(String)->Unit={},onRoomMessage:(Int,String)->Unit={_,_->},onBrowse:((Int)->Unit)?=null){
    val transportTheme=if(MaterialTheme.colorScheme.background.luminance()<.25f)"dark"else"light"
    val context=LocalContext.current;val lifecycle=LocalLifecycleOwner.current.lifecycle;val owner=bootstrap.optBoolean("owner");val audioOnly=bootstrap.optString("mode")=="audio"
    val roomId=android.net.Uri.parse(bootstrap.optString("url")).pathSegments.dropLast(1).lastOrNull().orEmpty()
    val endScope=rememberCoroutineScope()
    val currentFinish by rememberUpdatedState(finish)
    var endDialog by remember(roomId){mutableStateOf(false)}
    var endBusy by remember(roomId){mutableStateOf(false)}
    var endError by remember(roomId){mutableStateOf("")}
    var bridgeChecking by remember(roomId){mutableStateOf(false)}
    var exitCompleted by remember(roomId){mutableStateOf(false)}
    fun finishOnce(){if(!exitCompleted){exitCompleted=true;currentFinish()}}
    // Server-confirmed eviction is a distinct lifecycle event, never an end POST.
    RelaxiaRoomRealtimeGuard(api=api,roomId=roomId,userId=bootstrap.optInt("user_id"),onEvicted={finishOnce()})
    fun showNativeEnd(){if(owner&&!exitCompleted&&!endBusy&&!bridgeChecking){endError="";endDialog=true}}
    fun confirmNativeEnd(){
        if(!owner||!endDialog||endBusy||bridgeChecking||exitCompleted||roomId.isBlank())return
        endBusy=true;endError=""
        endScope.launch{
            try{
                val result=api.request("/api/live/$roomId","POST",JSONObject().put("action","end"))
                if(result.optString("status")!="ended")throw IllegalStateException("end_not_confirmed")
                endDialog=false;finishOnce()
            }catch(e:CancellationException){throw e}
            catch(_:Exception){endError="لم نتلقّ تأكيد إنهاء البث. تحقق من الاتصال ثم أعد المحاولة أو ألغِ الطلب."}
            finally{endBusy=false}
        }
    }
    fun closeFromTrustedPage(){
        if(exitCompleted||endBusy||bridgeChecking)return
        if(!owner){finishOnce();return}
        // Older server pages may call closeRoom without ending. Verify via the
        // existing authenticated detail endpoint; never duplicate their end POST.
        if(roomId.isBlank()){showNativeEnd();return}
        bridgeChecking=true
        endScope.launch{
            var ended=false
            try{
                val result=api.request("/api/live/$roomId")
                ended=result.optString("status") in setOf("ended","failed")
                if(ended)finishOnce()
            }catch(e:CancellationException){throw e}
            catch(_:Exception){}
            finally{bridgeChecking=false}
            if(!ended&&!exitCompleted){showNativeEnd();endError="تعذر التحقق من انتهاء البث. يمكنك تأكيد الإنهاء أو الإلغاء."}
        }
    }
    var granted by remember{mutableStateOf(!owner)};var error by remember{mutableStateOf("")};var view by remember{mutableStateOf<WebView?>(null)}
    var requestingGuest by remember{mutableStateOf(false)}
    var requestedMode by remember{mutableStateOf(if(audioOnly)"audio"else"video")}
    // Keep native progress visible until both the room DOM and its media scripts have loaded.
    val roomTicket=bootstrap.optString("ticket")
    // Only the authenticated owner of an audio room can choose a local audio file.
    val roomAudioEnabled=owner&&audioOnly&&bootstrap.optBoolean("room_audio_enabled")
    var roomAudioCallback by remember(roomTicket){mutableStateOf<ValueCallback<Array<Uri>>?>(null)}
    var audioLibraryOpen by remember(roomTicket){mutableStateOf(false)}
    var audioLibraryDirect by remember(roomTicket){mutableStateOf(false)}
    var libraryForeground by remember(roomTicket){mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))}
    var shareCandidate by remember(roomTicket){mutableStateOf<RoomAudioShareItem?>(null)}
    var preparedSharedAudio by remember(roomTicket){mutableStateOf<RoomAudioShareItem?>(null)}
    var shareSerial by remember(roomTicket){mutableIntStateOf(0)}
    var validatingShare by remember(roomTicket){mutableStateOf(false)}
    var lastShareAt by remember(roomTicket){mutableLongStateOf(-10_000L)}

    val roomAudioPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        val callback=roomAudioCallback
        if(callback!=null)endScope.launch {
            val valid=withContext(Dispatchers.IO){
                uri?.takeIf { candidate ->
                    runCatching {
                        val documents=android.provider.DocumentsContract.isDocumentUri(context,candidate)
                        val granted=context.checkUriPermission(candidate,android.os.Process.myPid(),android.os.Process.myUid(),
                            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)==PackageManager.PERMISSION_GRANTED
                        if(!documents||!granted||candidate.scheme!="content"||candidate.authority.isNullOrBlank()||
                            candidate.authority==context.packageName||candidate.authority?.startsWith(context.packageName+".")==true)return@runCatching false
                        val size=context.contentResolver.query(candidate,arrayOf(android.provider.OpenableColumns.SIZE),null,null,null)
                            ?.use{cursor->if(cursor.moveToFirst()&&!cursor.isNull(0))cursor.getLong(0)else null}
                        roomAudioDocumentAllowed(candidate.scheme,candidate.authority,
                            context.contentResolver.getType(candidate),size,granted,context.packageName)
                    }.getOrDefault(false)
                }
            }
            if(roomAudioCallback===callback){
                roomAudioCallback=null
                val url=view?.url.orEmpty()
                val trusted=view!=null&&trustedCallOrigin(url,baseUrl)&&Uri.parse(url).path==Uri.parse(bootstrap.optString("url")).path
                callback.onReceiveValue(if(trusted&&roomAudioEnabled)valid?.let{arrayOf(it)}else null)
                if(trusted&&roomAudioEnabled&&uri!=null&&valid==null)view?.evaluateJavascript("window.relaxiaRoomAudioInvalid?.()",null)
            }
        }
    }
    DisposableEffect(roomTicket){onDispose{roomAudioCallback?.onReceiveValue(null);roomAudioCallback=null}}
    LaunchedEffect(minimized){if(minimized)view?.evaluateJavascript("window.relaxiaStopRoomAudio?.()",null)}

    var pageReady by remember(roomTicket){mutableStateOf(false)}
    var pageFinished by remember(roomTicket){mutableStateOf(false)}
    var nativeStageStatus by remember(roomTicket){mutableStateOf("جارٍ تحميل واجهة الغرفة")}
    var bootFlags by remember(roomTicket){mutableIntStateOf(-1)}
    var webWidthPx by remember(roomTicket){mutableIntStateOf(0)}
    var webHeightPx by remember(roomTicket){mutableIntStateOf(0)}
    var scriptFailure by remember(roomTicket){mutableStateOf("")}
    val shareEligible by rememberUpdatedState(roomAudioEnabled&&pageReady&&!minimized&&!exitCompleted&&!endDialog&&!endBusy&&!bridgeChecking&&error.isBlank())
    fun currentRoomWebView():WebView?=view?.takeIf{
        shareEligible&&trustedCallOrigin(it.url.orEmpty(),baseUrl)&&
            Uri.parse(it.url.orEmpty()).path==Uri.parse(bootstrap.optString("url")).path
    }
    fun cancelLibrary(){
        audioLibraryOpen=false
        roomAudioCallback?.onReceiveValue(null);roomAudioCallback=null
    }
    // Server state and transport can revoke the source while browsing. Never
    // retain an open library or return a URI on a stale room capability.
    LaunchedEffect(audioLibraryOpen,libraryForeground,shareEligible){
        if(!audioLibraryOpen)return@LaunchedEffect
        if(!shareEligible){cancelLibrary();return@LaunchedEffect}
        if(!libraryForeground)return@LaunchedEffect
        while(audioLibraryOpen){
            val callback=roomAudioCallback
            val current=currentRoomWebView()
            if(current==null||callback==null){cancelLibrary();break}
            current.evaluateJavascript("(function(){return typeof roomMusic!=='undefined'&&roomMusic?.allowed()===true})()"){ok->
                if(audioLibraryOpen&&libraryForeground&&roomAudioCallback===callback&&ok!="true")cancelLibrary()
            }
            delay(1500)
        }
    }
    if(audioLibraryOpen)RoomAudioLibraryDialog(
        foreground=libraryForeground,canUse={currentRoomWebView()!=null&&roomAudioCallback!=null},
        confirmRightsOnSelection=!audioLibraryDirect,
        authorize={action->
            val w=currentRoomWebView();val callback=roomAudioCallback
            if(w==null||callback==null)cancelLibrary()
            else w.evaluateJavascript("(function(){return typeof roomMusic!=='undefined'&&roomMusic?.allowed()===true})()"){ok->
                if(audioLibraryOpen&&roomAudioCallback===callback){
                    if(ok=="true"&&libraryForeground&&currentRoomWebView()!=null)action()else cancelLibrary()
                }
            }
        },
        onDismiss={cancelLibrary()},
        onSaf={
            audioLibraryOpen=false
            try{roomAudioPicker.launch(arrayOf("audio/*"))}catch(_:Exception){cancelLibrary()}
        },
        onChosen={track->
            val w=currentRoomWebView();val callback=roomAudioCallback
            audioLibraryOpen=false
            if(w==null||callback==null)cancelLibrary()
            else w.evaluateJavascript("(function(){return typeof roomMusic!=='undefined'&&roomMusic?.allowed()===true})()"){ok->
                if(roomAudioCallback===callback){
                    roomAudioCallback=null
                    callback.onReceiveValue(if(ok=="true"&&libraryForeground&&currentRoomWebView()!=null&&RoomAudioLibrary.hasPermission(context))arrayOf(track.uri)else null)
                }
            }
        }
    )

    // The listener exists only for the active authorized host room; no queue
    // survives process death, room exit, minimization or an eligibility change.
    DisposableEffect(roomTicket,roomAudioEnabled,pageReady,minimized,exitCompleted,endDialog,endBusy,bridgeChecking,error){
        val registration=if(shareEligible)RoomAudioShares.register { request ->
            val now=android.os.SystemClock.elapsedRealtime()
            if(currentRoomWebView()==null||roomAudioCallback!=null||shareCandidate!=null||
                preparedSharedAudio!=null||validatingShare||now-lastShareAt<2000)false
            else{
                lastShareAt=now;validatingShare=true
                val serial=++shareSerial
                endScope.launch {
                    try{
                        val item=withContext(Dispatchers.IO){RoomAudioShares.validate(context,request)}
                        if(serial==shareSerial&&currentRoomWebView()!=null){
                            if(item!=null)shareCandidate=item
                            else android.widget.Toast.makeText(context,"اختر ملفًا صوتيًا صالحًا بحجم لا يتجاوز 24 ميغابايت.",android.widget.Toast.LENGTH_LONG).show()
                        }
                    }finally{if(serial==shareSerial)validatingShare=false}
                }
                true
            }
        }else null
        onDispose{registration?.close();shareSerial++;validatingShare=false;shareCandidate=null;preparedSharedAudio=null}
    }
    LaunchedEffect(shareCandidate,preparedSharedAudio){
        val item=shareCandidate?:preparedSharedAudio?:return@LaunchedEffect
        delay((item.request.expiresAt-android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0))
        if(shareCandidate===item)shareCandidate=null
        if(preparedSharedAudio===item)preparedSharedAudio=null
    }
    shareCandidate?.let{item->
        key(item.request){
            RoomAudioSharePrompt(fileName=item.displayName,onCancel={shareCandidate=null},onPrepare={
                shareCandidate=null
                val w=currentRoomWebView()
                if(w!=null&&android.os.SystemClock.elapsedRealtime()<item.request.expiresAt){
                    preparedSharedAudio=item
                    w.evaluateJavascript("(function(){if(typeof roomMusic!=='undefined' && roomMusic?.allowed() && typeof roomMusicSheet==='function'){roomMusicSheet();return true}return false})()"){ok->
                        if(ok!="true"&&preparedSharedAudio===item){
                            preparedSharedAudio=null
                            android.widget.Toast.makeText(context,"الموسيقى غير متاحة حاليًا في هذه الغرفة.",android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                }
            })
        }
    }
    fun bootFailureReason(flags:Int):String {
        val hint=if(scriptFailure.isBlank())"" else " · $scriptFailure"
        return when {
            flags<0->"D00: تعذر فحص JavaScript في WebView$hint"
            (flags and 1)==0->"D01: استجابة الخادم لا تتضمن عناصر واجهة الغرفة$hint"
            (flags and 2)==0->"D02: استجابة الغرفة لا تتضمن إعدادات جلسة البث$hint"
            (flags and 4)==0->"D03: مكتبة LiveKit غير متاحة داخل صفحة الغرفة$hint"
            (flags and 8)==0->"D04: ملفات تجهيز الصوت والفيديو لم تكتمل داخل WebView$hint"
            (flags and 16)==0->"D05: تعطل JavaScript قبل اكتمال تهيئة واجهة البث$hint"
            (flags and 32)==0 && (webHeightPx<=1 || webWidthPx<=1)->"D06A: نافذة WebView نفسها بلا مساحة عرض على الهاتف$hint"
            (flags and 32)==0->"D06B: أبعاد النافذة موجودة لكن ارتفاع واجهة الغرفة صفر$hint"
            else->"D07: الصفحة مهيأة لكن WebView لم يؤكد رسمها$hint"
        }
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){result->
        val accepted=result[Manifest.permission.RECORD_AUDIO]==true&&(requestedMode=="audio"||result[Manifest.permission.CAMERA]==true)
        if(requestingGuest){if(accepted)runCatching{com.example.notifications.MediaSessionService.start(context,true)};view?.evaluateJavascript("window.dispatchEvent(new CustomEvent('publishpermissions',{detail:"+accepted+"}));",null);requestingGuest=false}
        else{granted=accepted;error="";if(!accepted)error=if(audioOnly)"اسمح بالميكروفون لبدء البث الصوتي."else"اسمح بالميكروفون والكاميرا لبدء البث."}
    }
    LaunchedEffect(Unit){if(owner){val list=if(audioOnly)arrayOf(Manifest.permission.RECORD_AUDIO)else arrayOf(Manifest.permission.RECORD_AUDIO,Manifest.permission.CAMERA);if(list.all{ContextCompat.checkSelfPermission(context,it)==PackageManager.PERMISSION_GRANTED})granted=true else permission.launch(list)}}
    // WebView.onPageFinished can precede deferred script execution and GPU compositing.
    // Wait for actual stage DOM readiness, then a visual frame, before removing the native loader.
    LaunchedEffect(granted,pageFinished,roomTicket){
        if(!granted || !pageFinished)return@LaunchedEffect
        var fullyInitializedChecks=0
        repeat(25){
            if(pageReady || error.isNotBlank())return@LaunchedEffect
            // Only return bit flags; never read tokens, chat content or customer data.
            // On some Android WebViews 100vh/100dvh can resolve to zero while the
            // native view already has size. Repair only this zero-height case using
            // native layout pixels converted to CSS pixels. No room token is exposed.
            val heightPx=webHeightPx.coerceAtLeast(0)
            val widthPx=webWidthPx.coerceAtLeast(0)
            val probeScript="""
                (function(){
                    var e=document.getElementById('stage');
                    if(e && e.getBoundingClientRect().height<2 && $heightPx>100 && $widthPx>100){
                        var ratio=Math.max(1,window.devicePixelRatio||1);
                        var h=Math.max(window.innerHeight||0,
                                       document.documentElement.clientHeight||0,
                                       Math.round($heightPx/ratio));
                        if(h>50){
                            document.documentElement.style.minHeight=h+'px';
                            document.body.style.minHeight=h+'px';
                            e.style.setProperty('height',h+'px','important');
                            e.style.setProperty('min-height',h+'px','important');
                        }
                    }
                    return (e?1:0)|
                           (document.getElementById('config')?2:0)|
                           (typeof LivekitClient!=='undefined'?4:0)|
                           (typeof RelaxiaMedia!=='undefined'?8:0)|
                           (window.relaxiaStageLoaded===true?16:0)|
                           (e&&e.getBoundingClientRect().height>1?32:0);
                })()
            """.trimIndent()
            view?.evaluateJavascript(probeScript){raw->
                val flags=raw?.toIntOrNull() ?: -1
                bootFlags=flags
                if(flags==63 && !pageReady){
                    fullyInitializedChecks++
                    val current=view
                    current?.postVisualStateCallback(42L,object:WebView.VisualStateCallback(){
                        override fun onComplete(requestId:Long){pageReady=true}
                    })
                    // A native loading overlay can occasionally suppress a visual
                    // callback on certain Android WebView/GPU combinations.
                    // The DOM, assets, geometry and JS boot flag are already ready.
                    // Reveal the WebView after three successful probes, keeping
                    // the native recovery controls visible if rendering fails.
                    if(fullyInitializedChecks>=3)pageReady=true
                }else if(flags!=63){
                    fullyInitializedChecks=0
                }
            }
            delay(950)
        }
        if(!pageReady && error.isBlank())error=bootFailureReason(bootFlags)
    }
    LaunchedEffect(granted,roomTicket){
        if(!granted)return@LaunchedEffect
        delay(32000)
        if(!pageReady && error.isBlank())error=bootFailureReason(bootFlags)
    }
    LaunchedEffect(pageReady,roomTicket){
        if(!pageReady)return@LaunchedEffect
        while(true){
            delay(3000)
            view?.evaluateJavascript("(function(){var s=document.getElementById('status');return (s&&s.textContent||'').slice(0,100)})()"){raw->
                val text=runCatching{JSONArray("[$raw]").optString(0)}.getOrDefault("")
                if(text.isNotBlank())nativeStageStatus=text
            }
        }
    }
    fun requestExit(){
        if(!owner){finishOnce();return}
        if(endBusy||bridgeChecking||exitCompleted)return
        val current=view
        if(pageReady&&error.isBlank()&&current!=null){
            current.evaluateJavascript("(function(){return window.relaxiaRequestEnd?.()===true})()") { opened ->
                if(opened!="true")showNativeEnd()
            }
        }else showNativeEnd()
    }
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    BackHandler(enabled=!minimized) {
        if (keyboardVisible) {
            // Android back should dismiss Gboard first, not exit a live stream.
            view?.evaluateJavascript(
                "(function(){if(document.activeElement && document.activeElement.blur)document.activeElement.blur()})()",
                null
            )
            val keyboard = context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                as? android.view.inputmethod.InputMethodManager
            view?.windowToken?.let { keyboard?.hideSoftInputFromWindow(it, 0) }
        } else if(endBusy||bridgeChecking) {
            // A confirmed request is in flight; back must not unmount media.
        } else if(endDialog) {
            endDialog=false
        } else if (pageReady && view!=null) {
            view?.evaluateJavascript("(function(){if(window.relaxiaHandleEndBack?.())return true;var s=document.getElementById('sheet');if(s&&s.open){s.close();return true}return false})()") { handled ->
                if(handled!="true"){
                    if(audioOnly)onMinimize(bootstrap.optString("title").ifBlank { "الغرفة الصوتية" })
                    else requestExit()
                }
            }
        } else requestExit()
    }
    if(endDialog)LiveRoomEndDialog(pending=endBusy,error=endError,onCancel={if(!endBusy)endDialog=false},onConfirm={confirmNativeEnd()})
    // Screenshots are allowed in Relaxia live rooms. Do not set FLAG_SECURE.
    DisposableEffect(Unit){onDispose{view?.loadUrl("about:blank");view?.destroy()}}
    DisposableEffect(granted){
        if(granted)runCatching{com.example.notifications.MediaSessionService.start(context,owner)}.onFailure{error="تعذّر تشغيل خدمة الجلسة في الخلفية."}
        onDispose{com.example.notifications.MediaSessionService.stop(context)}
    }
    DisposableEffect(lifecycle){val observer=LifecycleEventObserver{_,event->
        if(event==Lifecycle.Event.ON_STOP){libraryForeground=false;view?.evaluateJavascript("window.setNativeBackground?.(true)",null)}
        if(event==Lifecycle.Event.ON_START){libraryForeground=true;view?.evaluateJavascript("window.setNativeBackground?.(false)",null)}
    };lifecycle.addObserver(observer);onDispose{lifecycle.removeObserver(observer)}}
    Surface(Modifier.fillMaxSize(),color=Color(0xFF080F23),contentColor=Color.White){Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()){
        if(error.isNotBlank()){
            Column(Modifier.fillMaxWidth().padding(22.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
                Icon(Icons.Rounded.ErrorOutline, uiText(com.example.R.string.ui_live_failed),Modifier.size(32.dp),tint=Color(0xFFF4BC97))
                Text(localizedAppNotice(error),color=Color.White,style=MaterialTheme.typography.bodyLarge)
                if(owner&&!granted)TextButton({requestedMode=if(audioOnly)"audio"else"video";permission.launch(if(audioOnly)arrayOf(Manifest.permission.RECORD_AUDIO)else arrayOf(Manifest.permission.RECORD_AUDIO,Manifest.permission.CAMERA))}){Text(uiText(com.example.R.string.ui_permissions_retry))}
                Button(onClick=retry){Text(uiText(com.example.R.string.ui_rejoin_ticket))}
                OutlinedButton(onClick={requestExit()}){Text(uiText(com.example.R.string.ui_end_back_rooms),color=Color.White)}
            }
        }
        if(granted&&error.isBlank()&&pageReady&&onBrowse!=null&&!keyboardVisible){
            var dragTotal by remember { mutableFloatStateOf(0f) }
            val threshold=with(LocalDensity.current){64.dp.toPx()}
            val browseAction by rememberUpdatedState(onBrowse)
            Row(Modifier.fillMaxWidth().background(Color(0xFF152D54))
                .pointerInput(roomId,threshold){detectVerticalDragGestures(
                    onDragStart={dragTotal=0f},
                    onDragEnd={if(kotlin.math.abs(dragTotal)>=threshold)browseAction?.invoke(if(dragTotal<0)1 else -1);dragTotal=0f},
                    onDragCancel={dragTotal=0f}
                ){change,amount->change.consume();dragTotal+=amount}}
                .padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
                IconButton(onClick={onBrowse?.invoke(-1)}){Icon(Icons.Rounded.KeyboardArrowDown, uiText(com.example.R.string.ui_previous_live))}
                Text(uiText(com.example.R.string.ui_swipe_live),Modifier.weight(1f),style=MaterialTheme.typography.labelMedium)
                IconButton(onClick={onBrowse?.invoke(1)}){Icon(Icons.Rounded.KeyboardArrowUp, uiText(com.example.R.string.ui_next_live))}
            }
        }
        if(granted&&error.isBlank())Box(Modifier.fillMaxSize()){
            AndroidView(
                modifier=Modifier.fillMaxSize().onSizeChanged{
                    webWidthPx=it.width
                    webHeightPx=it.height
                },
                factory={ctx->WebView(ctx).apply{
            view=this;setBackgroundColor(android.graphics.Color.rgb(8,15,35));settings.javaScriptEnabled=true;settings.allowFileAccess=false;settings.allowContentAccess=false;settings.domStorageEnabled=true;settings.databaseEnabled=true;settings.cacheMode=WebSettings.LOAD_NO_CACHE;settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW;settings.mediaPlaybackRequiresUserGesture=false
            val allowedPath=Uri.parse(bootstrap.getString("url")).path
            addJavascriptInterface(object{@JavascriptInterface fun canOpenProfile():Boolean=profile!=null
            @JavascriptInterface fun canPickRoomAudio():Boolean=roomAudioEnabled
            // Versioned UI capability only. Server still grants publication and
            // this device still requires explicit read permission for MediaStore.
            @JavascriptInterface fun canBrowseRoomAudio():Boolean=roomAudioDirectLibraryAllowed(roomAudioEnabled,android.os.Build.VERSION.SDK_INT)
            @JavascriptInterface fun minimizeRoom(title:String){post {
                if(audioOnly && trustedCallOrigin(url.orEmpty(),baseUrl) && Uri.parse(url).path==allowedPath) onMinimize(title.take(120))
            }}
            @JavascriptInterface fun roomMicStatus(label:String){post {
                if(audioOnly && trustedCallOrigin(url.orEmpty(),baseUrl) && Uri.parse(url).path==allowedPath) onMicStatus(label.take(32))
            }}
            @JavascriptInterface fun messageMember(id:Int,name:String){post {
                if(audioOnly && id>0 && trustedCallOrigin(url.orEmpty(),baseUrl) && Uri.parse(url).path==allowedPath) onRoomMessage(id,name.take(120))
            }}
            @JavascriptInterface fun openProfile(id:Int){android.os.Handler(android.os.Looper.getMainLooper()).post{if(trustedCallOrigin(url.orEmpty(),baseUrl)&&Uri.parse(url).path==allowedPath)profile?.invoke(id)}}
            @JavascriptInterface fun requestPublishPermissions(mode:String){android.os.Handler(android.os.Looper.getMainLooper()).post{
                if(trustedCallOrigin(url.orEmpty(),baseUrl)&&Uri.parse(url).path==allowedPath&&mode in listOf("audio","video")){
                    requestedMode=mode;val list=if(mode=="audio")arrayOf(Manifest.permission.RECORD_AUDIO)else arrayOf(Manifest.permission.RECORD_AUDIO,Manifest.permission.CAMERA)
                    if(list.all{ContextCompat.checkSelfPermission(context,it)==PackageManager.PERMISSION_GRANTED})evaluateJavascript("window.dispatchEvent(new CustomEvent('publishpermissions',{detail:true}));",null)
                    else{requestingGuest=true;permission.launch(list)}
                }
            }}
            @JavascriptInterface fun shareLive(text:String){android.os.Handler(android.os.Looper.getMainLooper()).post{if(trustedCallOrigin(url.orEmpty(),baseUrl)&&Uri.parse(url).path==allowedPath&&text.length<=1000){(context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("دعوة Relaxia",text))}}}
            @JavascriptInterface fun requestEndConfirmation(){post{if(owner&&trustedCallOrigin(url.orEmpty(),baseUrl)&&Uri.parse(url).path==allowedPath)showNativeEnd()}}
            @JavascriptInterface fun closeRoom(){post{if(trustedCallOrigin(url.orEmpty(),baseUrl)&&Uri.parse(url).path==allowedPath)closeFromTrustedPage()}}
            @JavascriptInterface fun openTopup(){android.os.Handler(android.os.Looper.getMainLooper()).post{if(trustedCallOrigin(url.orEmpty(),baseUrl)&&Uri.parse(url).path==allowedPath)onTopup()}}},"LayaliLive")
            webViewClient=object:WebViewClient(){
                private fun missingCriticalMedia(r:WebResourceRequest?):Boolean{
                    val path=r?.url?.path ?: return false
                    return trustedCallOrigin(r.url.toString(),baseUrl) &&
                        path.substringAfterLast('/') in setOf("live-stage.css","live-stage.js","live-media.js","livekit-client.umd.min.js")
                }
                override fun onReceivedHttpError(v:WebView?,r:WebResourceRequest?,response:WebResourceResponse?){
                    if(r?.isForMainFrame==true)error="رفض الخادم فتح غرفة البث (HTTP ${response?.statusCode}). ارجع إلى الغرف للحصول على تذكرة جديدة."
                    else if(missingCriticalMedia(r))error="ملفات تشغيل البث غير متاحة على الخادم (HTTP ${response?.statusCode}). يلزم تحديث خدمات البث."
                }
                override fun onReceivedError(v:WebView?,r:WebResourceRequest?,e:WebResourceError?){
                    if(r?.isForMainFrame==true)error="تعذّر الاتصال بصفحة غرفة البث. تحقق من اتصال الخادم."
                    else if(missingCriticalMedia(r))error="تعذّر تحميل ملفات محرك البث من الخادم. تحقق من نشر الملفات الثابتة."
                }
                override fun onPageFinished(v:WebView?,url:String?){
                    if(url==null||!trustedCallOrigin(url,baseUrl)||Uri.parse(url).path!=allowedPath){
                        error="انتقلت صفحة البث إلى عنوان غير متوقع. ارجع للغرف وحاول مجددًا."
                        return
                    }
                    pageFinished=true
                    // Server may still deliver an older one-row live layout: repair the
                    // trusted room DOM on device without touching media/tickets.
                    v?.evaluateJavascript(relaxiaLiveFooterRepairScript(), null)
                    // Intercept the old deployed owner X before its browser confirm/
                    // unconditional close fallback. New server modal remains native to the page.
                    if(owner)v?.evaluateJavascript("""
                        (function(){
                          if(window.relaxiaOwnerExitGuardInstalled)return;
                          window.relaxiaOwnerExitGuardInstalled=true;
                          document.addEventListener('click',function(event){
                            var target=event.target;
                            if(!target||!target.closest||!target.closest('#exit')||typeof window.relaxiaRequestEnd==='function')return;
                            event.preventDefault();event.stopImmediatePropagation();
                            window.LayaliLive?.requestEndConfirmation?.();
                          },true);
                        })();
                    """.trimIndent(),null)
                }
                override fun onRenderProcessGone(v:WebView?,detail:RenderProcessGoneDetail?):Boolean{
                    audioLibraryOpen=false
                    roomAudioCallback?.onReceiveValue(null);roomAudioCallback=null
                    view=null
                    v?.destroy()
                    error="توقّف محرك عرض البث على الهاتف. ارجع إلى الغرف لفتح جلسة جديدة."
                    return true
                }
                override fun shouldOverrideUrlLoading(v:WebView?,r:WebResourceRequest?)=r?.url?.let{!trustedCallOrigin(it.toString(),baseUrl)||it.path!=allowedPath}?:true
                override fun onReceivedSslError(v:WebView?,h:SslErrorHandler?,e:android.net.http.SslError?){h?.cancel();error="شهادة أمان الخادم غير صالحة."}
            }
            webChromeClient=object:WebChromeClient(){
                override fun onShowFileChooser(w:WebView?,callback:ValueCallback<Array<Uri>>?,params:FileChooserParams?):Boolean{
                    if(callback==null)return false
                    val current=w?.url.orEmpty()
                    val trusted=trustedCallOrigin(current,baseUrl)&&Uri.parse(current).path==allowedPath
                    val allowed=roomAudioChooserAllowed(roomAudioEnabled,trusted,params?.acceptTypes.orEmpty(),
                        params?.mode==FileChooserParams.MODE_OPEN,params?.isCaptureEnabled!=false)
                    if(!allowed||roomAudioCallback!=null){callback.onReceiveValue(null);return true}
                    roomAudioCallback=callback
                    val shared=preparedSharedAudio
                    if(shared!=null){
                        preparedSharedAudio=null
                        // The user has now actively clicked the existing audio
                        // picker after its explicit rights confirmation. Consume
                        // the one shared URI, without injecting a URI into JS.
                        endScope.launch {
                            val valid=withContext(Dispatchers.IO){RoomAudioShares.validate(context,shared.request)}
                            if(roomAudioCallback===callback){
                                roomAudioCallback=null
                                val active=currentRoomWebView()!=null
                                callback.onReceiveValue(if(active&&valid!=null)arrayOf(valid.request.uri)else null)
                                if(active&&valid==null)view?.evaluateJavascript("window.relaxiaRoomAudioInvalid?.()",null)
                            }
                        }
                    }else if(currentRoomWebView()!=null){
                        // Native library UI replaces the generic chooser; SAF remains explicit fallback.
                        w?.evaluateJavascript("(function(){if(typeof roomMusic==='undefined'||roomMusic?.allowed()!==true)return 'denied';return window.relaxiaRoomAudioDirectLibraryV1===true?'direct-v1':'legacy-v1'})()"){ok->
                            if(roomAudioCallback===callback){
                                val contract=roomAudioChooserContract(ok,roomAudioDirectLibraryAllowed(roomAudioEnabled,android.os.Build.VERSION.SDK_INT))
                                if(contract!=RoomAudioChooserContract.DENIED&&currentRoomWebView()!=null){
                                    audioLibraryDirect=contract==RoomAudioChooserContract.DIRECT
                                    audioLibraryOpen=true
                                }else cancelLibrary()
                            }
                        }
                    }else cancelLibrary()
                    return true
                }

                override fun onConsoleMessage(msg:ConsoleMessage?):Boolean{
                    if(msg?.messageLevel()==ConsoleMessage.MessageLevel.ERROR){
                        // Console strings can include room tokens: classify only,
                        // never persist or expose the original JS error message.
                        val m=msg.message().orEmpty()
                        scriptFailure=when{
                            m.contains("Content Security Policy",true)||m.contains("Refused to load",true)->"CSP"
                            m.contains("SyntaxError",true)->"JavaScript syntax"
                            m.contains("ReferenceError",true)->"JavaScript reference"
                            m.contains("TypeError",true)->"JavaScript runtime"
                            m.contains("net::ERR",true)->"network resource"
                            else->"JavaScript runtime"
                        }
                    }
                    return false
                }
                override fun onPermissionRequest(r:PermissionRequest?){
                    if(r==null)return
                    if(!trustedCallOrigin(r.origin.toString(),baseUrl)){r.deny();return}
                    val accepted=r.resources.filter{
                        (it==PermissionRequest.RESOURCE_AUDIO_CAPTURE&&ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)||
                        (it==PermissionRequest.RESOURCE_VIDEO_CAPTURE&&requestedMode=="video"&&ContextCompat.checkSelfPermission(context,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)
                    }
                    if(accepted.isNotEmpty())r.grant(accepted.toTypedArray())else r.deny()
                }
            }
            val target=bootstrap.getString("url");if(trustedCallOrigin(target,baseUrl)&&allowedPath?.startsWith("/api/live/")==true&&allowedPath.endsWith("/room"))postUrl(target,("theme="+transportTheme+"&ticket="+URLEncoder.encode(bootstrap.getString("ticket"),"UTF-8")).toByteArray())else error="عنوان بث غير صالح."
            }})
            if(!pageReady){
                // A branded loading layer, not a diagnostic page. Preserve
                // the DOM/media readiness probes above; only presentation changes.
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(
                            Color(0xFF173A71),Color(0xFF10264B),Color(0xFF070F22)
                        ))
                    ),
                    contentAlignment=Alignment.Center
                ){
                    Column(
                        horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.spacedBy(18.dp)
                    ){
                        Box(Modifier.size(130.dp),contentAlignment=Alignment.Center){
                            Box(
                                Modifier.size(112.dp).clip(RoundedCornerShape(34.dp))
                                    .background(Brush.radialGradient(
                                        listOf(Color(0xFF416BA8),Color(0xFF152F5C))
                                    )),
                                contentAlignment=Alignment.Center
                            ){
                                Image(painter=painterResource(R.drawable.relaxia_logo),
                                    contentDescription=uiText(R.string.ui_logo),
                                    modifier=Modifier.size(78.dp).clip(RoundedCornerShape(22.dp)))
                            }
                            CircularProgressIndicator(
                                modifier=Modifier.size(128.dp),
                                strokeWidth=2.5.dp,
                                color=Color(0xFFA9CDFF),
                                trackColor=Color(0x304F80BE)
                            )
                        }
                        Text("RELAXIA",fontWeight=FontWeight.Bold,
                            style=MaterialTheme.typography.titleMedium,
                            color=Color(0xFFF0F5FF))
                    }
                    // Only leave/cancel is available during initialization.
                    // Retry appears if a real media or connection error occurs.
                    IconButton(onClick={requestExit()},
                        modifier=Modifier.align(Alignment.TopEnd).padding(12.dp)
                            .size(46.dp).background(Color(0x55344D76),CircleShape)){
                        Icon(Icons.Rounded.Close, uiText(com.example.R.string.ui_leave_live),tint=Color.White)
                    }
                }
            }
            // Native recovery strip remains visible even when the embedded WebView renderer goes blank.
            if(pageReady && (nativeStageStatus.contains("تعذّر") || nativeStageStatus.contains("تعذر") || nativeStageStatus.contains("فشل"))){
                Row(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth()
                        .background(Color(0xE5102141)).padding(horizontal=8.dp,vertical=6.dp),
                    verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(6.dp)
                ){
                    Text(
                        if(audioOnly)"غرفة صوتية" else "بث فيديو",
                        fontWeight=FontWeight.SemiBold,
                        color=Color.White
                    )
                    Text(
                        nativeStageStatus,
                        modifier=Modifier.weight(1f),
                        color=Color(0xFFB4C6E5),
                        maxLines=1
                    )
                    IconButton(onClick=retry){Icon(Icons.Rounded.Refresh, uiText(com.example.R.string.ui_rejoin),tint=Color.White)}
                    IconButton(onClick={requestExit()}){Icon(Icons.Rounded.Close, uiText(com.example.R.string.ui_end_return),tint=Color.White)}
                }
            }
        }else if(error.isBlank())Text(uiText(com.example.R.string.ui_prepare_live),Modifier.padding(24.dp))
    }}
}

@Composable
internal fun LiveBroadcastCard(row: JSONObject, open: () -> Unit) {
    val audio = row.optString("mode") == "audio"
    val mode = if (audio) "غرفة صوتية" else "بث فيديو"
    val host = row.publicAccountName("owner_name").ifBlank { "صاحب البث" }
    val access = when {
        row.optBoolean("private") -> "${row.optLong("price_cents")} كوينز"
        row.optBoolean("invite_only") -> "بالدعوة"
        else -> "مجاني"
    }
    ElevatedCard(
        onClick = open,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 3.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ChatAvatar(host, 48, row.optString("avatar_url"))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(row.optString("title").ifBlank { mode }, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(host, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("$mode · ${row.optInt("viewers")} مشاهد", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Text(access, Modifier.padding(horizontal = 9.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
}

private class PreviewCameraResources {
    var device: android.hardware.camera2.CameraDevice? = null
    var session: android.hardware.camera2.CameraCaptureSession? = null
    var surface: android.view.Surface? = null
    var closed: Boolean = false

    fun close() {
        if (closed) return
        closed = true
        runCatching { session?.stopRepeating() }
        runCatching { session?.close() }
        runCatching { device?.close() }
        runCatching { surface?.release() }
        session = null
        device = null
        surface = null
    }
}

@Composable
internal fun CameraPreviewSurface(
    context: android.content.Context,
    facingFront: Boolean,
    modifier: Modifier = Modifier,
    onError: (String) -> Unit = {}
) {
    val resources = remember(facingFront) { PreviewCameraResources() }
    val reportError = onError
    DisposableEffect(resources) {
        onDispose { resources.close() }
    }
    // A new TextureView is required for every camera switch. AndroidView.factory
    // is not re-executed by ordinary Compose recomposition.
    key(facingFront) {
        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                android.view.TextureView(ctx).apply {
                    surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, width: Int, height: Int) {
                            if (resources.closed) return
                            try {
                                val manager = ctx.getSystemService(android.content.Context.CAMERA_SERVICE) as? android.hardware.camera2.CameraManager
                                    ?: throw IllegalStateException("Camera service unavailable")
                                val facing = if (facingFront) android.hardware.camera2.CameraCharacteristics.LENS_FACING_FRONT
                                             else android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK
                                val target = manager.cameraIdList.firstOrNull { id ->
                                    manager.getCameraCharacteristics(id).get(android.hardware.camera2.CameraCharacteristics.LENS_FACING) == facing
                                } ?: throw IllegalStateException("Requested camera unavailable")
                                if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                                    reportError("لم يُمنح إذن الكاميرا للمعاينة.")
                                    return
                                }
                                val configurations = manager.getCameraCharacteristics(target)
                                    .get(android.hardware.camera2.CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                                val supported = configurations?.getOutputSizes(android.graphics.SurfaceTexture::class.java)
                                val previewSize = supported?.minByOrNull {
                                    kotlin.math.abs(it.width - 1280) + kotlin.math.abs(it.height - 720)
                                }
                                if (previewSize != null) st.setDefaultBufferSize(previewSize.width, previewSize.height)
                                manager.openCamera(target, object : android.hardware.camera2.CameraDevice.StateCallback() {
                                    override fun onOpened(camera: android.hardware.camera2.CameraDevice) {
                                        if (resources.closed) { camera.close(); return }
                                        resources.device = camera
                                        try {
                                            val surface = android.view.Surface(st)
                                            resources.surface = surface
                                            val request = camera.createCaptureRequest(android.hardware.camera2.CameraDevice.TEMPLATE_PREVIEW).apply {
                                                addTarget(surface)
                                            }
                                            camera.createCaptureSession(
                                                listOf(surface),
                                                object : android.hardware.camera2.CameraCaptureSession.StateCallback() {
                                                    override fun onConfigured(session: android.hardware.camera2.CameraCaptureSession) {
                                                        if (resources.closed) { session.close(); return }
                                                        resources.session = session
                                                        try { session.setRepeatingRequest(request.build(), null, null) }
                                                        catch (_: Exception) { reportError("تعذّر عرض معاينة الكاميرا.") }
                                                    }
                                                    override fun onConfigureFailed(session: android.hardware.camera2.CameraCaptureSession) {
                                                        session.close()
                                                        reportError("تعذّر تجهيز معاينة الكاميرا.")
                                                    }
                                                },
                                                null
                                            )
                                        } catch (_: Exception) {
                                            resources.close()
                                            reportError("تعذّر تشغيل معاينة الكاميرا.")
                                        }
                                    }
                                    override fun onDisconnected(camera: android.hardware.camera2.CameraDevice) {
                                        camera.close()
                                        val wasActive = !resources.closed
                                        resources.close()
                                        if (wasActive) reportError("انقطع اتصال الكاميرا.")
                                    }
                                    override fun onError(camera: android.hardware.camera2.CameraDevice, error: Int) {
                                        camera.close()
                                        resources.close()
                                        reportError("فشل فتح الكاميرا. تحقق من الجهاز وأعد المحاولة.")
                                    }
                                }, null)
                            } catch (_: Exception) {
                                resources.close()
                                reportError("الكاميرا غير متاحة للمعاينة. تحقق من أذوناتها.")
                            }
                        }
                        override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, width: Int, height: Int) {}
                        override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                            resources.close()
                            return true
                        }
                        override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {}
                    }
                }
            }
        )
    }
}

private enum class HostSettingsPanel { Advanced, Paid, Invite }

/** Mirrors the existing host creation API's local validation. Empty title
 * is allowed (the existing server request supplies its default), and the
 * resumption path does not create or reconfigure an existing paid room. */
internal fun liveHostSettingsValid(title:String,limit:String,minimum:String,privateLive:Boolean,price:String,maximumLimit:Int):Boolean =
    (title.isBlank()||title.trim().length>=2) &&
        (limit.toIntOrNull()?:0) in 1..maximumLimit &&
        (minimum.toIntOrNull()?:0) in 30..3600 &&
        (!privateLive||(price.toIntOrNull()?:0) in 1..1000000)

internal fun liveHostCanDispatch(foreground:Boolean,busy:Boolean,checkingReadiness:Boolean,settingsPanelOpen:Boolean,valid:Boolean):Boolean =
    foreground&&!busy&&!checkingReadiness&&!settingsPanelOpen&&valid

@Composable
internal fun HostOptionToggle(label:String,checked:Boolean,enabled:Boolean,onChange:(Boolean)->Unit,tag:String){
    Row(Modifier.fillMaxWidth().heightIn(min=50.dp).clip(RoundedCornerShape(12.dp))
        .toggleable(value=checked,enabled=enabled,role=Role.Switch,onValueChange=onChange).testTag(tag),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
        Switch(checked,onCheckedChange=null,enabled=enabled)
    }
}

@OptIn(ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable internal fun LiveHostSetupScreen(
    onClose: () -> Unit,
    audioOnly: Boolean,
    onAudioOnlyChange: (Boolean) -> Unit,
    title: String,
    onTitleChange: (String) -> Unit,
    privateLive: Boolean,
    onPrivateLiveChange: (Boolean) -> Unit,
    price: String,
    onPriceChange: (String) -> Unit,
    inviteOnly: Boolean,
    onInviteOnlyChange: (Boolean) -> Unit,
    invites: String,
    onInvitesChange: (String) -> Unit,
    speakers: String,
    onSpeakersChange: (String) -> Unit,
    limit: String,
    onLimitChange: (String) -> Unit,
    minimum: String,
    onMinimumChange: (String) -> Unit,
    gifts: Boolean,
    onGiftsChange: (Boolean) -> Unit,
    giftGoal: String,
    onGiftGoalChange: (String) -> Unit,
    maximumLimit: Int,
    busy: Boolean,
    error: String,
    resuming: Boolean = false,
    checkingReadiness: Boolean = false,
    retryReadiness: (() -> Unit)? = null,
    onStartStream: () -> Unit
){
    val context = LocalContext.current
    var facingFront by remember{mutableStateOf(true)}
    var hasCameraPermission by remember{
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var previewError by remember { mutableStateOf("") }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ granted ->
        hasCameraPermission = granted
        if (!granted) previewError = "لم يُمنح إذن الكاميرا. يمكنك المتابعة بغرفة صوتية."
    }
    var settingsPanel by remember { mutableStateOf<HostSettingsPanel?>(null) }
    val focusManager = LocalFocusManager.current
    val panelHeaderRequester = remember { BringIntoViewRequester() }
    fun selectSettings(panel: HostSettingsPanel?) {
        focusManager.clearFocus()
        settingsPanel = if (panel == settingsPanel) null else panel
    }
    // Selecting a video mode does not open the camera or prompt for permission.
    var previewRequested by remember(audioOnly) { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    var dispatched by remember { mutableStateOf(false) }
    val previewLifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember(previewLifecycle) { mutableStateOf(previewLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val validSettings=resuming||liveHostSettingsValid(title,limit,minimum,privateLive,price,maximumLimit)
    val canDispatch=liveHostCanDispatch(foreground,busy,checkingReadiness,settingsPanel!=null,validSettings)
    val latestCanDispatch by rememberUpdatedState(canDispatch)
    val latestStart by rememberUpdatedState(onStartStream)
    val latestBusy by rememberUpdatedState(busy)
    DisposableEffect(previewLifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    foreground = true
                    hasCameraPermission=ContextCompat.checkSelfPermission(context,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
                }
                Lifecycle.Event.ON_PAUSE,Lifecycle.Event.ON_STOP -> foreground = false
                else -> Unit
            }
        }
        previewLifecycle.addObserver(observer)
        onDispose { previewLifecycle.removeObserver(observer) }
    }
    LaunchedEffect(starting,canDispatch) {
        if(!starting||dispatched)return@LaunchedEffect
        // Releasing the local preview is not a server start. Cancel if the
        // Activity loses focus/readiness before dispatch; never restart on resume.
        if(!latestCanDispatch){starting=false;return@LaunchedEffect}
        withFrameNanos { }
        delay(280)
        if(!latestCanDispatch||!previewLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)){
            starting=false
            return@LaunchedEffect
        }
        dispatched=true
        latestStart()
    }
    LaunchedEffect(dispatched,busy) {
        if(dispatched&&!busy){
            // The parent unmounts on success. A short idle observation also
            // handles validation failure returning before a busy frame rendered.
            delay(320)
            if(!latestBusy){starting=false;dispatched=false}
        }
    }
    LaunchedEffect(audioOnly, facingFront) { previewError = "" }

    BackHandler {
        if(!starting){
            if (settingsPanel != null) selectSettings(null) else onClose()
        }
    }

    // Reveal the selected inline section when it is below the fold. A single
    // relocation of its header is enough; don't scroll a potentially tall card.
    LaunchedEffect(settingsPanel) {
        if (settingsPanel != null) {
            withFrameNanos { }
            panelHeaderRequester.bringIntoView()
        }
    }

    val colors = MaterialTheme.colorScheme
    val showingPreview = !audioOnly && previewRequested && hasCameraPermission && foreground && !starting
    val requiresCameraPermission = !audioOnly && !resuming && !hasCameraPermission
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose,enabled=!starting,modifier=Modifier.testTag("live-host-close")) { Icon(Icons.Rounded.Close, uiText(com.example.R.string.ui_close_live_setup)) }
                Text(uiText(com.example.R.string.ui_live_setup), Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.width(48.dp))
            }
            HorizontalDivider(color = colors.outlineVariant)

            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FlowRow(
                    Modifier.fillMaxWidth().selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = audioOnly, enabled = !starting, onClick = { onAudioOnlyChange(true) },
                        label = { Text(uiText(com.example.R.string.ui_audio_room)) },
                        leadingIcon = { Icon(Icons.Rounded.Mic, null, Modifier.size(18.dp)) }
                    )
                    FilterChip(
                        selected = !audioOnly, enabled = !starting, onClick = { onAudioOnlyChange(false) },
                        label = { Text(uiText(com.example.R.string.ui_video_broadcast)) },
                        leadingIcon = { Icon(Icons.Rounded.Videocam, null, Modifier.size(18.dp)) }
                    )
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                    color = colors.surfaceContainerLow, tonalElevation = 2.dp
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Surface(shape = MaterialTheme.shapes.small, color = colors.primaryContainer) {
                                Icon(
                                    if (audioOnly) Icons.Rounded.Mic else Icons.Rounded.Videocam, null,
                                    Modifier.size(40.dp).padding(9.dp), tint = colors.onPrimaryContainer
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(if (audioOnly) uiText(com.example.R.string.ui_mic_only) else uiText(com.example.R.string.ui_camera),
                                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (audioOnly) "الكاميرا لا تُستخدم في الغرفة الصوتية."
                                    else "المعاينة على جهازك ولا تبدأ بثًا.",
                                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant
                                )
                            }
                        }
                        if (!audioOnly) {
                            if (showingPreview && previewError.isBlank()) {
                                CameraPreviewSurface(
                                    context = context, facingFront = facingFront,
                                    modifier = Modifier.fillMaxWidth().height(150.dp).clip(MaterialTheme.shapes.medium),
                                    onError = { previewError = it }
                                )
                            }
                            if (previewError.isNotBlank()) {
                                Text(
                                    previewError, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    style = MaterialTheme.typography.bodySmall, color = colors.error
                                )
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (showingPreview && previewError.isBlank()) {
                                    TextButton(
                                        onClick = { previewRequested = false },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) { Text(uiText(com.example.R.string.ui_stop_preview)) }
                                    TextButton(
                                        onClick = { facingFront = !facingFront },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) { Text(if (facingFront) uiText(com.example.R.string.ui_rear_camera) else uiText(com.example.R.string.ui_front_camera)) }
                                } else {
                                    TextButton(
                                        onClick = {
                                            previewError = ""
                                            previewRequested = true
                                            if (!hasCameraPermission) cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                        },
                                        enabled = !starting,
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) { Text(if (previewError.isNotBlank()) uiText(com.example.R.string.ui_retry_preview) else uiText(com.example.R.string.ui_camera_preview)) }
                                }
                            }
                        }
                    }
                }

                if (checkingReadiness || error.isNotBlank()) {
                    val inError = error.isNotBlank()
                    Surface(
                        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                        shape = MaterialTheme.shapes.medium,
                        color = if (inError) colors.errorContainer else colors.surfaceContainer
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                if (inError && retryReadiness != null) "خدمة البث غير متاحة الآن"
                                else if (inError) "راجع إعداد البث"
                                else "جارٍ التحقق من جاهزية البث…",
                                color = if (inError) colors.onErrorContainer else colors.onSurface,
                                style = MaterialTheme.typography.titleSmall
                            )
                            if (inError) Text(localizedAppNotice(error), color = colors.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall)
                            if (retryReadiness != null) TextButton(
                                onClick = retryReadiness, enabled = !checkingReadiness && !starting,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text(if (checkingReadiness) uiText(com.example.R.string.ui_checking_wait) else uiText(com.example.R.string.ui_recheck), color = colors.onErrorContainer) }
                        }
                    }
                }

                OutlinedTextField(
                    value = title, onValueChange = { onTitleChange(it.take(120)) },
                    label = { Text(uiText(com.example.R.string.ui_live_title)) },
                    leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                    enabled = !starting, singleLine = true,
                    isError = !resuming && title.isNotBlank() && title.trim().length<2,
                    shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()
                )

                Text(uiText(com.example.R.string.ui_privacy_and_options), style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.Start),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = privateLive, enabled = !starting, onClick = { selectSettings(HostSettingsPanel.Paid) },
                        label = { Text(if (privateLive) uiText(com.example.R.string.ui_paid_entry_price, price) else uiText(com.example.R.string.ui_paid_entry)) },
                        leadingIcon = { Icon(Icons.Rounded.AttachMoney, null, Modifier.size(16.dp)) }
                    )
                    FilterChip(
                        selected = inviteOnly, enabled = !starting, onClick = { selectSettings(HostSettingsPanel.Invite) },
                        label = { Text(if (inviteOnly) uiText(com.example.R.string.ui_invite_only_enabled) else uiText(com.example.R.string.ui_invite_only)) },
                        leadingIcon = { Icon(Icons.Rounded.PersonAdd, null, Modifier.size(16.dp)) }
                    )
                    AssistChip(
                        enabled = !starting, onClick = { selectSettings(HostSettingsPanel.Advanced) },
                        label = { Text(uiText(com.example.R.string.ui_advanced_options)) },
                        leadingIcon = { Icon(Icons.Rounded.Settings, null, Modifier.size(16.dp)) }
                    )
                }

                settingsPanel?.let { panel ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                        color = colors.surfaceContainerLow, tonalElevation = 2.dp
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                when (panel) {
                                    HostSettingsPanel.Advanced -> "إعدادات البث المتقدمة"
                                    HostSettingsPanel.Paid -> "الدخول المدفوع"
                                    HostSettingsPanel.Invite -> "البث للمدعوين فقط"
                                },
                                Modifier.bringIntoViewRequester(panelHeaderRequester),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            when (panel) {
                                HostSettingsPanel.Advanced -> {
                                    Text(if (audioOnly) uiText(com.example.R.string.ui_seats_host) else uiText(com.example.R.string.ui_speaker_count))
                                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        (if (audioOnly) listOf("5","9","13") else listOf("1","2","4","6","12")).forEach { n ->
                                            FilterChip(selected = speakers == n, enabled=!starting,onClick = { onSpeakersChange(n) }, label = { Text(n) })
                                        }
                                    }
                                    OutlinedTextField(value=limit, onValueChange={onLimitChange(it.filter{c->c.isDigit()}.take(3))},
                                        label={Text(uiText(com.example.R.string.ui_max_viewers, maximumLimit))}, modifier=Modifier.fillMaxWidth(),
                                        enabled=!starting,isError=!resuming&&(limit.toIntOrNull()?:0) !in 1..maximumLimit,
                                        singleLine=true, keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Number))
                                    OutlinedTextField(value=minimum, onValueChange={onMinimumChange(it.filter{c->c.isDigit()}.take(4))},
                                        label={Text(uiText(com.example.R.string.ui_service_duration_seconds))}, modifier=Modifier.fillMaxWidth(),
                                        enabled=!starting,isError=!resuming&&(minimum.toIntOrNull()?:0) !in 30..3600,
                                        singleLine=true, keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Number))
                                    HostOptionToggle(uiText(com.example.R.string.ui_allow_gifts),gifts,!starting,onGiftsChange,"live-host-gifts")
                                    if (gifts) OutlinedTextField(
                                        value=giftGoal, onValueChange={onGiftGoalChange(it.filter{c->c.isDigit()}.take(8))},
                                        label={Text(uiText(com.example.R.string.ui_gift_goal))}, modifier=Modifier.fillMaxWidth(),
                                        singleLine=true, keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Number)
                                    )
                                }
                                HostSettingsPanel.Paid -> {
                                    HostOptionToggle(uiText(com.example.R.string.ui_entry_fee),privateLive,!starting,onPrivateLiveChange,"live-host-paid")
                                    if(privateLive) OutlinedTextField(
                                        value=price,onValueChange={onPriceChange(it.filter{c->c.isDigit()}.take(7))},
                                        label={Text(uiText(com.example.R.string.ui_entry_price))}, modifier=Modifier.fillMaxWidth(),
                                        enabled=!starting,isError=!resuming&&(price.toIntOrNull()?:0) !in 1..1000000,
                                        singleLine=true, keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Number)
                                    )
                                }
                                HostSettingsPanel.Invite -> {
                                    HostOptionToggle(uiText(com.example.R.string.ui_restrict_accounts),inviteOnly,!starting,onInviteOnlyChange,"live-host-invites")
                                    if(inviteOnly) OutlinedTextField(
                                        value=invites,onValueChange={onInvitesChange(it.take(1000))},
                                        label={Text(uiText(com.example.R.string.ui_allowed_ids))},modifier=Modifier.fillMaxWidth(),
                                        minLines=1,maxLines=3
                                    )
                                }
                            }
                            TextButton(
                                onClick = { selectSettings(null) },
                                modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)
                            ) { Text(if (panel == HostSettingsPanel.Advanced) "تم" else uiText(com.example.R.string.ui_save)) }
                        }
                    }
                }
            }

            Surface(color = colors.surface, tonalElevation = 3.dp) {
                Column {
                    HorizontalDivider(color = colors.outlineVariant)
                    if(!validSettings)Text(uiText(com.example.R.string.ui_error_live_input),
                        Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=4.dp).semantics{liveRegion=LiveRegionMode.Polite}.testTag("live-host-validation"),
                        color=colors.error,style=MaterialTheme.typography.bodySmall)
                    Button(
                        onClick = {
                            if (requiresCameraPermission) {
                                previewRequested = false
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            } else starting = true
                        },
                        enabled = canDispatch && !starting,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                            .heightIn(min = 52.dp).testTag("live-host-start"),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Text(
                            when {
                                starting -> "جارٍ الاتصال…"
                                resuming -> "متابعة البث الحالي"
                                requiresCameraPermission -> "منح إذن الكاميرا"
                                audioOnly -> "بدء الغرفة الصوتية"
                                else -> "بدء بث الفيديو"
                            }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

}
