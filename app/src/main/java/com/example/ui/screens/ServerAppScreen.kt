package com.example.ui.screens

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput

import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import com.example.R
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.example.data.api.MessageInbox
import android.content.Intent
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.api.LayaliApi
import com.example.data.api.SecureSessionStore
import com.example.data.api.relaxiaStorageScope
import com.example.data.api.relaxiaWebsiteHost
import com.example.data.api.RelaxiaBrandedApiOrigin
import com.example.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

private val destinations = listOf("تصفح", "ريلز", "العرض", "دردشة", "حسابي")
private val destinationLabels = listOf(R.string.ui_home, R.string.ui_reels, R.string.ui_market, R.string.ui_messages, R.string.ui_my_account)
private val destinationIcons = listOf(Icons.Rounded.Home, Icons.Rounded.SmartDisplay, Icons.Rounded.Storefront, Icons.Rounded.ChatBubbleOutline, Icons.Rounded.PersonOutline)

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ServerAppScreen(baseUrl: String) {
    ServerAppScreenContent(baseUrl)
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ServerAppScreenContent(baseUrl: String, testApi: LayaliApi? = null) {
    val context = LocalContext.current
    val marketplaceColumns = if (LocalConfiguration.current.screenWidthDp < 360 ||
        LocalDensity.current.fontScale >= 1.3f) 1 else 2
    val prefs = remember { context.getSharedPreferences("layali_appearance", 0) }
    var dark by rememberSaveable { mutableStateOf(prefs.getBoolean("dark", false)) }
    var uiLanguage by rememberSaveable { mutableStateOf(supportedRelaxiaLanguage(prefs.getString("language", "ar"))) }
    fun changeLanguage(value: String) {
        uiLanguage = supportedRelaxiaLanguage(value)
        prefs.edit().putString("language", uiLanguage).apply()
        com.example.notifications.NotificationRoutes.setup(context)
    }
    val api = remember(baseUrl, testApi) { testApi ?: LayaliApi(baseUrl, SecureSessionStore(context.applicationContext, relaxiaStorageScope(baseUrl.trimEnd('/')))) }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var foreground by remember { mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var activeCall by rememberSaveable { mutableStateOf("") }
    var incomingCall by remember { mutableStateOf<JSONObject?>(null) }
    var incomingActionError by remember { mutableStateOf<Pair<String,String>?>(null) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ -> foreground = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var signedIn by remember { mutableStateOf(false) }
    var depositOpening by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf(true) }
    var remembered by remember { mutableStateOf(false) }
    var resumeRevision by remember { mutableIntStateOf(0) }
    var securityDialog by remember { mutableStateOf(false) }
    var nextServices by remember { mutableStateOf("") }
    var nextConversations by remember { mutableStateOf("") }
    var pagingBusy by remember { mutableStateOf(false) }
    var insights by remember { mutableStateOf<JSONObject?>(null) }
    var nextReels by remember { mutableStateOf("") }
    var directReel by remember { mutableStateOf("") }
    var sharedPhoto by remember { mutableStateOf<JSONObject?>(null) }
    var sharedPhotoAccount by remember { mutableIntStateOf(0) }
    var savedReels by remember { mutableStateOf(false) }
    var reelOriginTab by rememberSaveable { mutableIntStateOf(0) }
    var reelOriginPage by rememberSaveable { mutableStateOf("") }
    var reelOriginQuery by rememberSaveable { mutableStateOf("") }
    var reelOriginSearchCategory by rememberSaveable { mutableStateOf("الكل") }
    var reelOriginHistory by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var sponsorEligibleReels by remember { mutableStateOf(false) }
    var moreReels by remember { mutableStateOf(false) }
    var reelProfileReturn by remember { mutableStateOf<ReelProfileReturn?>(null) }
    var reelResumeId by remember { mutableIntStateOf(0) }
    var reelResumeMs by remember { mutableLongStateOf(0L) }
    var register by rememberSaveable { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var page by rememberSaveable { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var accountDiscipline by remember { mutableStateOf<JSONObject?>(null) }
    var restrictionClock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(accountDiscipline) {
        while(accountDiscipline!=null){
            restrictionClock=System.currentTimeMillis()
            delay(1000)
        }
    }
    var contentError by remember { mutableStateOf("") }
    var profile by remember { mutableStateOf(JSONObject()) }
    var services by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var livePreview by remember(signedIn,profile.optInt("id")) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var livePreviewLoading by remember(signedIn,profile.optInt("id")) { mutableStateOf(true) }
    var livePreviewError by remember(signedIn,profile.optInt("id")) { mutableStateOf(false) }
    // Room selected from the home feed, not a newly created broadcast.
    var selectedHomeRoomId by remember { mutableStateOf("") }
    var creators by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var selected by remember { mutableStateOf(JSONObject()) }
    var creator by remember { mutableStateOf(JSONObject()) }
    var creatorContent by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var showBlockConfirmation by remember { mutableStateOf(false) }
    var showReportConfirmation by remember { mutableStateOf(false) }
    var accountReportReason by remember { mutableStateOf("") }
    val chatState = rememberSaveableStateHolder()
    var routeHistory by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var walletAccountId by remember { mutableIntStateOf(0) }
    var walletLoading by remember { mutableStateOf(false) }
    var walletError by remember { mutableStateOf("") }
    var wallet by remember { mutableStateOf(JSONObject()) }
    var accountMatches by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var searchLoading by remember { mutableStateOf(false) }
    var searchReels by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var selectedReelId by remember { mutableIntStateOf(0) }
    var showCreationSheet by remember { mutableStateOf(false) }
    var moreAccountActions by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var conversationSearch by rememberSaveable(profile.optInt("id")) { mutableStateOf("") }
    var conversationInbox by rememberSaveable(profile.optInt("id")) { mutableStateOf("main") }
    var requestsSupported by remember(profile.optInt("id")) { mutableStateOf(false) }
    var requestsUnread by remember(profile.optInt("id")) { mutableIntStateOf(0) }
    var category by rememberSaveable { mutableStateOf("الكل") }
    var searchCategory by rememberSaveable { mutableStateOf("الكل") }
    var followingOnly by rememberSaveable { mutableStateOf(false) }
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var gender by rememberSaveable { mutableStateOf("") }
    var profileGender by rememberSaveable { mutableStateOf("") }
    var adultConfirmed by rememberSaveable { mutableStateOf(false) }
    var title by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var price by rememberSaveable { mutableStateOf("") }
    var image by rememberSaveable { mutableStateOf("") }
    var offerKind by rememberSaveable { mutableStateOf("خدمة") }
    var peerId by rememberSaveable { mutableStateOf("") }
    var publicIdInput by rememberSaveable(profile.optInt("id")) { mutableStateOf("") }
    var peerName by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf("") }
    var displayName by rememberSaveable { mutableStateOf("") }
    var bio by rememberSaveable { mutableStateOf("") }
    var avatarUrl by rememberSaveable { mutableStateOf("") }
    var emailPassword by remember { mutableStateOf("") }
    var profileEmail by rememberSaveable { mutableStateOf("") }
    var chatPrice by rememberSaveable { mutableStateOf("") }
    val withdrawalAccountId = profile.optInt("id")
    var withdrawalAmount by rememberSaveable(withdrawalAccountId) { mutableStateOf("") }
    var destination by rememberSaveable(withdrawalAccountId) { mutableStateOf("") }
    var withdrawalNetwork by rememberSaveable(withdrawalAccountId) { mutableStateOf("usdttrc20") }
    var withdrawalHistory by remember(withdrawalAccountId) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var withdrawalHistoryLoaded by remember(withdrawalAccountId) { mutableStateOf(false) }
    var recentTransactions by remember(withdrawalAccountId) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var recentTransactionsError by remember(withdrawalAccountId) { mutableStateOf(false) }
    var unreadNotifications by remember(signedIn,profile.optInt("id")) { mutableIntStateOf(0) }
    var peopleTarget by remember(signedIn,profile.optInt("id")) { mutableStateOf<Pair<Int,String>?>(null) }
    var requestKey by rememberSaveable(withdrawalAccountId) { mutableStateOf(UUID.randomUUID().toString()) }
    var reportKind by rememberSaveable { mutableStateOf("service") }
    var reportId by rememberSaveable { mutableStateOf("") }
    var reason by rememberSaveable { mutableStateOf("") }

    fun open(route: String) {
        if(route!=page) routeHistory = if(page.isBlank()) arrayListOf("") else ArrayList(routeHistory + page)
        page = route; notice = ""; contentError = ""; query = ""; searchCategory = "الكل" }
    fun enterReels(target: String? = null, preview: Int = 0) {
        reelProfileReturn = null; reelResumeId = 0; reelResumeMs = 0L
        if (tab != 1 || page.isNotBlank()) {
            reelOriginTab = if (tab == 1) 0 else tab
            reelOriginPage = if (tab == 1) "" else page
            reelOriginQuery = query
            reelOriginSearchCategory = searchCategory
            reelOriginHistory = if (tab == 1) arrayListOf() else ArrayList(routeHistory)
        }
        savedReels = false
        directReel = target.orEmpty()
        selectedReelId = preview
        page = ""; tab = 1; query = ""; notice = ""; contentError = ""; revision++
    }
    fun leaveReels() {
        reelProfileReturn = null; reelResumeId = 0; reelResumeMs = 0L
        page = reelOriginPage; tab = reelOriginTab
        routeHistory = ArrayList(reelOriginHistory)
        query = reelOriginQuery; searchCategory = reelOriginSearchCategory
        notice = ""; contentError = ""; directReel = ""; selectedReelId = 0; savedReels = false
    }
    // Check the authenticated API on each tap. No account identifier or bearer token reaches the browser.
    fun buyCredits() {
        if (depositOpening || submitting) return
        val originalSession = api.token ?: return
        depositOpening = true
        scope.launch {
            try {
                val ready = api.request("/api/deposit-portal")
                if (api.token != originalSession || !signedIn) return@launch
                val target = if (ready.optBoolean("enabled")) externalDepositIntent(ready.optString("url")) else null
                if (target == null) { open("شحن الرصيد"); return@launch }
                try { context.startActivity(target) }
                catch (_: android.content.ActivityNotFoundException) { open("شحن الرصيد"); notice = "لا يوجد متصفح متاح. يمكنك متابعة الشحن داخل التطبيق." }
                catch (_: SecurityException) { open("شحن الرصيد"); notice = "تعذّر فتح الشحن الخارجي. يمكنك متابعة الشحن داخل التطبيق." }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (api.token == originalSession && signedIn) open("شحن الرصيد")
                else if (api.token == null) { signedIn = false; remembered = false }
            } finally { depositOpening = false }
        }
    }
    fun back() { page = routeHistory.lastOrNull().orEmpty(); routeHistory = ArrayList(routeHistory.dropLast(1)); query = ""; notice = "" }
    fun perform(action: suspend () -> Unit) {
        if (submitting) return
        submitting = true
        notice = ""
        scope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if(e.message in listOf("account_suspended","account_banned_permanent","invalid_credentials")
                   && email.isNotBlank() && password.isNotBlank() && !register){
                    val status=runCatching {
                        api.request("/api/account/status","POST",JSONObject()
                            .put("email",email.trim()).put("password",password))
                    }.getOrNull()
                    if(status!=null&&status.optString("status") in listOf("suspended","banned_permanent")){
                        accountDiscipline=status
                        notice=""
                    }else notice=friendlyError(e.message)
                }else notice=friendlyError(e.message)
            }
            finally { if (api.token == null) { signedIn = false; remembered = false } else if (!signedIn) remembered = true; submitting = false }
        }
    }
    fun finishInternalCall() {
        val id = activeCall
        activeCall = ""
        if (id.isNotBlank()) scope.launch { runCatching { api.request("/api/calls/$id", "POST", JSONObject().put("action", "end")) } }
    }
    fun openInternalCall(id: String) { perform {
        val row = api.request("/api/calls/$id")
        if (row.optInt("callee_id") == profile.optInt("id") && row.optString("status") == "ringing") api.request("/api/calls/$id", "POST", JSONObject().put("action", "accept"))
        if (row.optString("status") in listOf("ringing", "accepted")) { incomingCall = null; activeCall = id }
        else notice = "هذه المكالمة انتهت بالفعل. يمكنك بدء مكالمة جديدة."
    } }
    // The visible popup may outlive another device accepting or ending the call.
    // Use the same expected-status contract as the system CallStyle action.
    fun respondIncomingCall(row:JSONObject,action:String) {
        val target=row.optString("id")
        val account=profile.optInt("id")
        val session=api.token
        if(target.isBlank()||account<=0||session==null||submitting||row.optInt("callee_id")!=account||
            row.optString("status")!="ringing"||action !in setOf("accept","reject"))return
        incomingActionError=null
        perform {
            try {
                val result=api.request("/api/calls/$target","POST",JSONObject().put("action",action).put("expected_status","ringing"))
                if(api.token!=session||!signedIn||profile.optInt("id")!=account)return@perform
                if(incomingCallAcknowledged(result,target,account,action)){
                    if(incomingCall?.optString("id")==target)incomingCall=null
                    if(action=="accept")activeCall=target
                }else incomingActionError=target to "لم يتم تأكيد الإجراء. تحقق من حالة المكالمة."
            }catch(e:CancellationException){throw e}
            catch(e:Exception){
                if(api.token==session&&signedIn&&profile.optInt("id")==account){
                    incomingActionError=target to if(e.message=="call_finished")"تغيّرت حالة المكالمة. جارٍ تحديثها." else "تعذّر تنفيذ الإجراء. تحقق من الاتصال."
                }
            }
        }
    }
    fun startChat(id: Int, name: String) {
        if(id<=0 || id==profile.optInt("id"))return
        if(page=="صفحة المذيعة" && routeHistory.lastOrNull()=="محادثة" && peerId.toIntOrNull()==id){
            back();return
        }
        peerId = id.toString(); peerName = name; message = ""; open("محادثة")
    }
    fun openChatByPublicId(input:String){
        val publicId=normalizeTypedPublicId(input)
        if(publicId.isBlank()){notice="اكتب رقم حساب صالحًا من خمس خانات.";return}
        val owner=profile.optInt("id")
        val session=api.token ?: return
        perform{
            val results=api.request("/api/accounts/search?q="+publicId).rows()
            if(!signedIn||api.token!=session||profile.optInt("id")!=owner||page!="محادثة جديدة"||
                normalizeTypedPublicId(publicIdInput)!=publicId)return@perform
            val account=results.firstOrNull{it.optString("public_id")==publicId && it.optInt("id")>0 && it.optInt("id")!=owner}
            if(account==null)notice="لم يُعثر على الحساب، أو لا يمكن مراسلته حاليًا."
            else {publicIdInput="";startChat(account.getInt("id"),account.publicAccountName())}
        }
    }
    // Keep only an in-memory URI grant until the account owner confirms the preview.
    var avatarCandidate by remember(profile.optInt("id")) { mutableStateOf<Uri?>(null) }
    var avatarPickerOwner by remember { mutableIntStateOf(0) }
    var avatarPickerSession by remember { mutableStateOf<String?>(null) }
    var confirmAvatarDeletion by remember(profile.optInt("id")) { mutableStateOf(false) }
    fun avatarScopeCurrent(owner:Int,session:String?):Boolean = owner>0 && session!=null &&
        profile.optInt("id")==owner && api.token==session && signedIn && page=="تعديل الملف"
    val avatarPicker=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()){uri->
        if(uri?.scheme=="content" && avatarScopeCurrent(avatarPickerOwner,avatarPickerSession)) avatarCandidate=uri
        avatarPickerOwner=0;avatarPickerSession=null
    }
    fun applyAvatar(uri:Uri) {
        val owner=profile.optInt("id");val session=api.token
        if(!avatarScopeCurrent(owner,session)||submitting)return
        avatarCandidate=null
        perform{
            if(api.request("/health/").optInt("avatar_upload_version")<1)throw IllegalStateException("avatar_update_required")
            if(!avatarScopeCurrent(owner,session))return@perform
            val uploaded=api.upload(context,uri,"avatar")
            if(!avatarScopeCurrent(owner,session))return@perform
            val updated=api.request("/api/me","PATCH",JSONObject().put("avatar_id",uploaded.getString("id")))
            if(!avatarScopeCurrent(owner,session)||updated.positiveServerId("id")!=owner)return@perform
            profile=updated;avatarUrl=updated.optString("avatar_url");notice="تم رفع صورة الملف وحفظها."
        }
    }
    LaunchedEffect(page,signedIn,profile.optInt("id")){
        if(!signedIn || page!="تعديل الملف") {
            avatarCandidate=null;confirmAvatarDeletion=false;avatarPickerOwner=0;avatarPickerSession=null;emailPassword=""
        }
    }
    fun editProfile() {
        profileGender=profile.optString("gender").takeIf { it in listOf("male","female") } ?: ""
        displayName = profile.optString("display_name").takeIf { it == publicAccountName(it) && !it.startsWith("ID: ") && it != "مستخدم Relaxia" }.orEmpty()
        bio = profile.optString("bio")
        avatarUrl = profile.optString("avatar_url")
        profileEmail = profile.optString("email")
        chatPrice = profile.optInt("chat_price_cents").toString()
        open("تعديل الملف")
    }
    fun showService(item: JSONObject) { selected = item; open("تفاصيل العرض") }
    fun showCreator(id: Int, returnToReel: ReelProfileReturn? = null, chatProfileError: ((String)->Unit)? = null) {
        if (id <= 0) { notice = "هذا الملف غير متاح حاليًا."; return }
        if (submitting || !signedIn) return
        val originalSession = api.token ?: return
        val originPage = page
        val originTab = tab
        val viewer = profile.positiveServerId("id")
        if(chatProfileError!=null && (originPage!="محادثة" || peerId.toIntOrNull()!=id || id==viewer))return
        if (id == viewer) {
            if (returnToReel != null) {
                creatorContent = emptyList()
                reelProfileReturn = returnToReel
                open("حسابي") // keep the Reels tab as the back-stack origin
            } else { page = ""; tab = 4 }
            return
        }
        perform {
            val fresh = try { api.request("/api/creators/$id") }
                catch(e:CancellationException){ throw e }
                catch(e:Exception){
                    if(chatProfileError==null)throw e
                    if(api.token==originalSession&&signedIn&&page==originPage&&tab==originTab&&peerId.toIntOrNull()==id)
                        chatProfileError("تعذّر فتح الملف الشخصي حاليًا.")
                    return@perform
                }
            if (api.token != originalSession || !signedIn || page != originPage || tab != originTab ||
                (chatProfileError!=null && peerId.toIntOrNull()!=id)) return@perform
            if (fresh.positiveServerId("id") != id) {
                if(chatProfileError!=null)chatProfileError("هذا الملف غير متاح حاليًا.")
                else notice = "هذا الملف غير متاح حاليًا."
                return@perform
            }
            creatorContent = emptyList()
            creator = fresh
            reelProfileReturn = returnToReel
            open("صفحة المذيعة")
            revision++
        }
    }
    LaunchedEffect(query,page,tab,signedIn,followingOnly,revision,profile.optInt("id")){
        val target=if(page.isBlank())destinations[tab]else page
        if(!signedIn||target !in listOf("تصفح","العرض","صنّاع المحتوى","محادثة جديدة"))return@LaunchedEffect
        val term=if(target=="محادثة جديدة")publicAccountSearchTerm(query) else query.trim().removePrefix("@")
        val searchOwner=profile.optInt("id")
        val searchSession=api.token
        // Old recipients must not remain tappable during a fresh query or account switch.
        if(target=="محادثة جديدة")accountMatches=emptyList()
        searchLoading=true
        try{
            delay(300)
            val escaped=java.net.URLEncoder.encode(term,"UTF-8")
            if(target=="محادثة جديدة"){
                val result=if(term.length>=2)api.request("/api/accounts/search?q=$escaped").rows() else emptyList()
                if(api.token==searchSession && searchSession!=null && profile.optInt("id")==searchOwner &&
                    signedIn && page==target && publicAccountSearchTerm(query) == term) {
                    accountMatches=result.filter { it.optInt("id") > 0 && it.optInt("id") != searchOwner }.distinctBy { it.optInt("id") }
                    contentError=""
                }
                return@LaunchedEffect
            }
            if(term.length>=2){
                accountMatches=api.request("/api/accounts/search?q=$escaped").rows()
                searchReels=api.request("/api/reels?q=$escaped").rows()
            }else{accountMatches=emptyList();searchReels=emptyList()}
            val result=api.request("/api/services?q=$escaped"+(if(followingOnly && target=="تصفح")"&following=1"else ""))
            services=result.rows();nextServices=result.optString("next_cursor").takeUnless{it=="null"}.orEmpty();contentError=""
        }catch(e:CancellationException){throw e}catch(e:Exception){contentError="تعذّر البحث. تحقق من اتصالك وأعد المحاولة."}finally{searchLoading=false}
    }
    LaunchedEffect(api, resumeRevision) {
        restoring = true
        try {
            if (api.token != null || api.restoreSession()) {
                profile = api.request("/api/me")
                // Admins use the same app login and enter the in-app MFA screen.
                page = if (profile.optBoolean("is_admin")) "لوحة الإدارة" else ""
                signedIn = true
                remembered = true
                notice = ""
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { notice = friendlyError(e.message); remembered = api.token != null }
        finally { restoring = false }
    }
    val pushPermission=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
    val pushRoute by com.example.notifications.NotificationRoutes.pending.collectAsState()
    val pushCallAction by com.example.notifications.NotificationRoutes.incomingAction.collectAsState()
    LaunchedEffect(signedIn,foreground,restoring,profile.optInt("id")) {
        if(restoring || testApi != null)return@LaunchedEffect
        com.example.notifications.NotificationRoutes.account(context,if(signedIn)profile.optInt("id")else 0)
        if(signedIn && foreground){
            if(android.os.Build.VERSION.SDK_INT>=33){
                val pushPrefs=context.getSharedPreferences("relaxia_push",0)
                if(!pushPrefs.getBoolean("asked",false)){
                    pushPrefs.edit().putBoolean("asked",true).apply()
                    pushPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            runCatching { com.google.firebase.messaging.FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                context.getSharedPreferences("relaxia_push",0).edit().putString("token",token).apply()
                scope.launch { runCatching { api.request("/api/push/devices","POST",JSONObject().put("token",token)) } }
            } }
        }
    }
    LaunchedEffect(pushRoute,signedIn) {
        val route=pushRoute
        if(signedIn && route!=null){
            if(route["account_id"]==profile.optInt("id").toString() || route["category"] in listOf("reel","profile","live_link","photo")){
                when(route["category"]){
                    "reel" -> enterReels(route["target"])
                    "photo" -> {
                        val id=route["target"]?.toIntOrNull()?.takeIf{it>0}
                        val account=profile.optInt("id")
                        val session=api.token
                        if(id!=null && activeCall.isBlank() && page !in listOf("البث المباشر","الغرف الصوتية",HomeBroadcastSetupRoute,"بدء غرفة صوتية","بدء بث فيديو")){
                            try{
                                val item=api.request("/api/paid-posts/$id").optJSONObject("item")
                                if(api.token==session && profile.optInt("id")==account && item!=null &&
                                    item.positiveServerId("id")==id && !item.optBoolean("owner_only",true) &&
                                    item.optInt("price_cents",-1)==0 && !item.optBoolean("locked",true)){
                                    sharedPhoto=JSONObject(item.toString()).put("kind","photo"); sharedPhotoAccount=account
                                    open("المنشور")
                                }else notice="المنشور غير متاح حاليًا."
                            }catch(e:CancellationException){throw e}
                            catch(_:Exception){if(api.token==session)notice="المنشور غير متاح حاليًا."}
                        }else notice="أنه الجلسة الحالية أولًا لعرض المنشور."
                    }
                    "profile", "follow" -> route["target"]?.toIntOrNull()?.let{showCreator(it)}
                    "live_link" -> open("البث المباشر")
                    "messages" -> route["target"]?.toIntOrNull()?.let{startChat(it,"")}
                    "calls" -> {
                        // A generic notification tap only opens its matching
                        // live invitation, never answers or selects another call.
                        val target=route["target"].orEmpty()
                        val row=runCatching{api.request("/api/calls").optJSONObject("incoming")}.getOrNull()
                        if(row!=null&&row.optString("id")==target&&row.optInt("callee_id")==profile.optInt("id")&&row.optString("status")=="ringing")incomingCall=row
                    }
                    "bookings" -> open("الحجوزات")
                    "wallet" -> open("المحفظة")
                    "live" -> open("البث المباشر")
                }
            }
            com.example.notifications.NotificationRoutes.pending.value=null
        }
    }
    // Only an immutable system notification action through our private
    // Activity reaches this flow. A tap on an exported deep link cannot answer.
    LaunchedEffect(pushCallAction,signedIn,foreground,profile.optInt("id")) {
        val action=pushCallAction?:return@LaunchedEffect
        if(!signedIn||!foreground)return@LaunchedEffect
        val account=profile.optInt("id")
        val target=action.notice.callId
        val session=api.token
        var ownsSubmit=false
        try{
            while(submitting&&action.notice.expiresAt>System.currentTimeMillis())delay(80)
            if(session==null||api.token!=session||account!=action.notice.accountId||
                action.notice.expiresAt<=System.currentTimeMillis()||submitting)return@LaunchedEffect
            if(action.action=="accept"&&(activeCall.isNotBlank()||page.ifBlank{destinations[tab]}=="البث المباشر")){
                notice="أنهِ الجلسة الحالية أولًا قبل قبول مكالمة جديدة."
                return@LaunchedEffect
            }
            submitting=true;ownsSubmit=true
            val row=api.request("/api/calls/$target")
            if(api.token!=session||!signedIn||!foreground||profile.optInt("id")!=account||
                !com.example.notifications.canApplyIncomingCallAction(action,account,System.currentTimeMillis(),row)){
                notice="انتهت صلاحية طلب المكالمة أو تغيّرت حالتها."
                return@LaunchedEffect
            }
            val result=api.request("/api/calls/$target","POST",JSONObject()
                .put("action",action.action).put("expected_status","ringing"))
            if(api.token!=session||!signedIn||profile.optInt("id")!=account)return@LaunchedEffect
            if(result.optString("id")==target&&result.optInt("callee_id")==account&&
                result.optString("status")== (if(action.action=="accept")"accepted"else"rejected")){
                if(incomingCall?.optString("id")==target)incomingCall=null
                if(action.action=="accept")activeCall=target
            }else notice="لم يتم تأكيد إجراء المكالمة. تحقق من الاتصال."
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(api.token==session)notice="تعذّر تنفيذ إجراء المكالمة. افتح التطبيق للتحقق من حالتها."}
        finally{
            if(ownsSubmit)submitting=false
            if(com.example.notifications.NotificationRoutes.incomingAction.value==action)
                com.example.notifications.NotificationRoutes.incomingAction.value=null
        }
    }
    insights?.let { data -> AlertDialog(onDismissRequest={insights=null},title={Text(uiText(com.example.R.string.ui_my_content_stats))},text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
        Text(uiText(com.example.R.string.ui_stats_reels_prefix)+data.optInt("reels"));Text(uiText(com.example.R.string.ui_stats_likes_prefix)+data.optInt("likes"));Text(uiText(com.example.R.string.ui_stats_unique_viewers)+data.optInt("viewers"));Text(uiText(com.example.R.string.ui_stats_view_time)+data.optLong("watch_seconds"))
        Text(uiText(com.example.R.string.ui_stats_notice),style=MaterialTheme.typography.bodySmall)
    }},confirmButton={TextButton(onClick={insights=null}){Text(uiText(com.example.R.string.ui_close))}}) }
    if(showReportConfirmation && signedIn){
        AlertDialog(onDismissRequest={showReportConfirmation=false},
            title={Text(uiText(com.example.R.string.ui_report_account))},
            text={
                OutlinedTextField(
                    value=accountReportReason,
                    onValueChange={accountReportReason=it.take(500)},
                    label={Text(uiText(com.example.R.string.ui_report_reason))},
                    minLines=3,modifier=Modifier.fillMaxWidth()
                )
            },
            confirmButton={TextButton(enabled=accountReportReason.trim().length>=3,
                onClick={showReportConfirmation=false;perform{
                    api.request("/api/reports","POST",JSONObject()
                        .put("target_type","user")
                        .put("target_id",creator.optInt("id"))
                        .put("reason",accountReportReason.trim()))
                    notice="تم إرسال البلاغ إلى الإدارة."
                    accountReportReason=""
                }}){Text(uiText(com.example.R.string.ui_send_report))}},
            dismissButton={TextButton(onClick={showReportConfirmation=false}){Text(uiText(com.example.R.string.ui_cancel))}}
        )
    }
    if(showBlockConfirmation && signedIn){
        AlertDialog(
            onDismissRequest={showBlockConfirmation=false},
            title={Text(uiText(com.example.R.string.ui_block_account_question))},
            text={Text(uiText(com.example.R.string.ui_block_account_notice))},
            confirmButton={TextButton(onClick={
                showBlockConfirmation=false
                perform{
                    api.request("/api/blocks","POST",JSONObject()
                        .put("user_id",creator.optInt("id")).put("blocked",true))
                    page="";tab=0;revision++
                }
            }){Text(uiText(com.example.R.string.ui_block))}},
            dismissButton={TextButton(onClick={showBlockConfirmation=false}){Text(uiText(com.example.R.string.ui_cancel))}}
        )
    }
    if(securityDialog)AccountSecurityDialog(api,!signedIn,{securityDialog=false}){signedIn=false;remembered=false;profile=JSONObject();page=""}
    val screen = page.ifBlank { destinations[tab] }
    var homeReels by remember(profile.optInt("id"), followingOnly){mutableStateOf(emptyList<JSONObject>())}
    var homeReelsLoading by remember(profile.optInt("id"), followingOnly){mutableStateOf(true)}
    var homeReelsFailed by remember(profile.optInt("id"), followingOnly){mutableStateOf(false)}
    var homePhotos by remember(profile.optInt("id"), followingOnly) { mutableStateOf(emptyList<JSONObject>()) }
    var homePhotosCursor by remember(profile.optInt("id"), followingOnly) { mutableStateOf("") }
    var homePhotosLoading by remember(profile.optInt("id"), followingOnly) { mutableStateOf(true) }
    var homePhotosFailed by remember(profile.optInt("id"), followingOnly) { mutableStateOf(false) }
    var homePhotosBefore by remember(profile.optInt("id"), followingOnly,revision) { mutableStateOf("") }
    LaunchedEffect(screen, signedIn, revision, followingOnly, homePhotosBefore) {
        if (screen != "تصفح" || !signedIn) return@LaunchedEffect
        homePhotosLoading = true
        try {
            val before=homePhotosBefore
            val result=api.request("/api/paid-posts?limit=20"+
                (if(followingOnly) "&following=1" else "")+(if(before.isNotBlank()) "&before=$before" else ""))
            val incoming=result.rows().filter { !it.optBoolean("owner_only") && it.positiveServerId("id") != null }
                .map { JSONObject(it.toString()).put("kind","photo") }
            homePhotos=(if(before.isBlank()) incoming else homePhotos+incoming).distinctBy { it.optInt("id") }
            homePhotosCursor=result.optString("next_cursor").takeUnless { it=="null" }.orEmpty()
            homePhotosFailed=false
        } catch(e: CancellationException) { throw e }
        catch(_:Exception) { homePhotosFailed=true }
        finally { homePhotosLoading=false }
    }
    LaunchedEffect(screen,signedIn,revision,followingOnly,profile.optInt("id")){
        if(screen=="تصفح" && signedIn && profile.optInt("id")>0){
            homeReelsLoading=true
            try{
                homeReels=api.request("/api/reels"+(if(followingOnly) "?following=1" else "")).rows().take(20)
                homeReelsFailed=false
            }
            catch(cancel:kotlinx.coroutines.CancellationException){throw cancel}
            catch(_:Exception){homeReels=emptyList();homeReelsFailed=true}
            finally{homeReelsLoading=false}
        }
    }
    val homeListState = key(signedIn, profile.optInt("id")) { rememberLazyListState() }
    val marketplaceListState = key(signedIn, profile.optInt("id"), category) { rememberLazyListState() }
    val ownProfileListState = key(signedIn, profile.optInt("id")) { rememberLazyListState() }
    val viewedProfileListState = key(signedIn, profile.optInt("id"), creator.optInt("id")) { rememberLazyListState() }
    val mainListState = when (screen) {
        "تصفح" -> homeListState
        "العرض" -> marketplaceListState
        "حسابي" -> ownProfileListState
        "صفحة المذيعة" -> viewedProfileListState
        else -> remember(screen, signedIn) { androidx.compose.foundation.lazy.LazyListState() }
    }
    LaunchedEffect(signedIn,screen,foreground,revision,profile.optInt("id")){
        if(!signedIn || screen!="تصفح" || !foreground || profile.optInt("id")<=0)return@LaunchedEffect
        var retryDelay=5000L
        var firstFetch = true
        while(true){
            if (firstFetch) livePreviewLoading=true
            try{
                val response=api.request("/api/live")
                if(response.optInt("stage_version")<3 || !response.optBoolean("available")){
                    livePreview=emptyList()
                    livePreviewError=true
                }else{
                    livePreview=response.rows().filter { it.optString("status") == "active" }.take(30)
                    livePreviewError=false
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){livePreview=emptyList();livePreviewError=true}
            finally{livePreviewLoading=false; firstFetch=false}
            delay(retryDelay)
            retryDelay=if(livePreviewError)(retryDelay*2).coerceAtMost(30000L) else 5000L
        }
    }
    // Preserve the originating route rather than forcing a return to the home tab.
    BackHandler(enabled = signedIn && (page.isNotBlank() || tab == 1)) {
        if (screen == "ريلز") {
            leaveReels()
        } else back()
    }
    LaunchedEffect(signedIn, profile.optInt("id"), screen, revision) {
        if (!signedIn) return@LaunchedEffect
        if (screen !in listOf("تصفح", "حسابي", "دردشة", "المحفظة")) return@LaunchedEffect
        walletLoading = true; walletError = ""
        val accountId = profile.optInt("id")
        try { wallet = api.request("/api/wallet"); walletAccountId = accountId }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { walletError = "تعذّر تحديث الرصيد"; if (api.token == null) signedIn = false }
        finally { walletLoading = false }
    }
    var notificationRows by remember(signedIn,profile.optInt("id")) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var notificationLoaded by remember(signedIn,profile.optInt("id")) { mutableStateOf(false) }
    var noticeCursor by remember(signedIn,profile.optInt("id")) { mutableStateOf("") }
    var requestedNoticeCursor by remember(screen,signedIn,profile.optInt("id"),revision) { mutableStateOf("") }
    fun notificationScopeCurrent(owner:Int,session:String?,requirePage:Boolean=false):Boolean =
        signedIn && owner>0 && profile.optInt("id")==owner && session!=null && api.token==session &&
            (!requirePage || page=="الإشعارات")
    // A screen entry captures membership exactly once, even when refresh/polling
    // runs again. A failed acknowledgement keeps the same idempotent payload.
    var openingNoticePlan by remember(screen,signedIn,profile.optInt("id")) {
        mutableStateOf<NotificationOpeningReadPlan?>(null)
    }
    var noticeReadEpoch by remember(signedIn,profile.optInt("id")) { mutableIntStateOf(0) }
    LaunchedEffect(signedIn, foreground, profile.optInt("id"), screen, revision) {
        if (!signedIn) { unreadNotifications=0;return@LaunchedEffect }
        if (!foreground) return@LaunchedEffect
        val accountId=profile.optInt("id")
        val session=api.token ?: return@LaunchedEffect
        while(notificationScopeCurrent(accountId,session)){
            try {
                val refreshList=screen=="الإشعارات" && !loading && !submitting
                val epoch=noticeReadEpoch
                val result=api.request(if(refreshList)"/api/notifications"else"/api/notifications?limit=1")
                val parsed=notificationPage(result) ?: throw IllegalStateException("invalid_notification_response")
                // Never replace a known counter/list with an invalid or stale response.
                if(notificationScopeCurrent(accountId,session,refreshList)&&!submitting&&epoch==noticeReadEpoch&&
                    !(screen=="الإشعارات"&&loading)){
                    unreadNotifications=parsed.unread
                    if(refreshList&&!loading){
                        val hadRows=notificationRows.isNotEmpty()
                        notificationRows=(parsed.items+notificationRows).distinctBy{it.notificationRowId()}
                        if(!hadRows)noticeCursor=parsed.cursor
                        notificationLoaded=true
                    }
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){/* Retry without erasing the currently visible notification list. */}
            delay(15000)
        }
    }
    LaunchedEffect(screen, signedIn,profile.optInt("id"),revision, requestedNoticeCursor) {
        if (!signedIn || screen != "الإشعارات" || requestedNoticeCursor.isEmpty()) return@LaunchedEffect
        val epoch=noticeReadEpoch
        val ownerId=profile.optInt("id")
        val session=api.token ?: return@LaunchedEffect
        val cursor=requestedNoticeCursor
        try {
            val result = api.request("/api/notifications?before=$cursor")
            val parsed=notificationPage(result) ?: throw IllegalStateException("invalid_notification_response")
            if(notificationScopeCurrent(ownerId,session,true)&&epoch==noticeReadEpoch&&!loading&&requestedNoticeCursor==cursor){
                notificationRows = (notificationRows + parsed.items).distinctBy { it.notificationRowId() }
                unreadNotifications = parsed.unread
                noticeCursor = parsed.cursor
                if(openingNoticePlan?.payload==null)notice = ""
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { if(notificationScopeCurrent(ownerId,session,true))notice = "تعذّر تحميل الإشعارات الأقدم. أعد المحاولة." }
        finally { if(notificationScopeCurrent(ownerId,session,true)&&requestedNoticeCursor==cursor)requestedNoticeCursor = "" }
    }
    var loadedRowsScreen by remember { mutableStateOf("") }
    var conversationRowsOwner by remember { mutableIntStateOf(0) }
    var conversationRowsInbox by remember { mutableStateOf("") }
    val validRowsForReels = remember(rows, loadedRowsScreen) {
        if (loadedRowsScreen == "ريلز") validReelRows(rows) else emptyList()
    }
    val fullScreenReels = screen == "ريلز" && validRowsForReels.isNotEmpty()
    val sponsorAccountId = profile.optInt("id")
    var exoConfig by remember(signedIn,sponsorAccountId) { mutableStateOf(ExoClickPolicy()) }
    var exoConsent by remember(signedIn,sponsorAccountId) { mutableStateOf<Boolean?>(null) }
    val exoSession = remember(signedIn,sponsorAccountId) { ExoClickSession() }
    LaunchedEffect(screen,signedIn,sponsorAccountId,foreground) {
        exoConfig=ExoClickPolicy()
        if (testApi != null || !signedIn || sponsorAccountId<=0 || !foreground || screen !in listOf("تصفح","ريلز")) return@LaunchedEffect
        try { exoConfig=exoPolicy(api.request("/api/ads/exoclick")) }
        catch(e:CancellationException){throw e} catch(_:Exception){exoConfig=ExoClickPolicy()}
    }

    var reelSponsors by remember(signedIn, sponsorAccountId) { mutableStateOf(emptyList<ReelSponsor>()) }
    var sponsorInterval by remember(signedIn, sponsorAccountId) { mutableIntStateOf(6) }
    LaunchedEffect(screen, signedIn, sponsorAccountId, sponsorEligibleReels, savedReels, directReel, foreground) {
        reelSponsors=emptyList()
        sponsorInterval=6
        if(screen!="ريلز" || !signedIn || sponsorAccountId<=0 || !foreground ||
            !sponsorEligibleReels || savedReels || directReel.isNotBlank())return@LaunchedEffect
        try {
            val placement=approvedFirstPartyPlacement(
                api.request("/api/ads/placements").optJSONObject("reels"),api.origin)
            sponsorInterval=placement.interval
            reelSponsors=placement.campaigns
        }catch(e:CancellationException){throw e}
        catch(_:Exception){reelSponsors=emptyList()}
    }
    val notificationLoadAccount = if(screen=="الإشعارات")profile.optInt("id") else 0
    LaunchedEffect(screen, signedIn, revision,notificationLoadAccount,if(screen=="دردشة")profile.optInt("id") else 0,if(screen=="دردشة")conversationInbox else "") {
        if (!signedIn) return@LaunchedEffect
        loading = true; contentError = ""
        if (loadedRowsScreen != screen) { rows = emptyList(); loadedRowsScreen = screen }
        try {
            when (screen) {
                "تصفح", "العرض", "صفحة المذيعة" -> {
                    if(screen=="صفحة المذيعة"){
                        val id=creator.optInt("id")
                        val result=api.request("/api/services?owner="+id)
                        services=result.rows()
                        nextServices=result.optString("next_cursor").takeUnless{it=="null"}.orEmpty()
                        creatorContent=api.request("/api/creators/"+id+"/content").rows()
                    }
                    creators = api.request("/api/creators").rows()

                }
                "المنشور" -> {
                    val id=sharedPhoto?.positiveServerId("id")
                    val account=profile.optInt("id")
                    if(id==null || sharedPhotoAccount!=account){sharedPhoto=null}
                    else{
                        val session=api.token
                        val result=api.request("/api/paid-posts/$id").optJSONObject("item")
                        if(api.token!=session || profile.optInt("id")!=account || result==null || result.positiveServerId("id")!=id ||
                            result.optBoolean("locked",true)||result.optBoolean("owner_only",true)||
                            result.optInt("price_cents",-1)!=0){
                            sharedPhoto=null;contentError="المنشور غير متاح حاليًا."
                        }else sharedPhoto=JSONObject(result.toString()).put("kind","photo")
                    }
                }
                "حسابي" -> {
                    profile = api.request("/api/me")
                    services = api.request("/api/services?owner="+profile.optInt("id")).rows()
                    creatorContent=api.request("/api/creators/"+profile.optInt("id")+"/content").rows()
                }
                "ريلز" -> {
                    val restored = reelProfileReturn?.takeIf { it.accountId == profile.positiveServerId("id") }
                    if (restored != null) {
                        rows = restored.rows
                        nextReels = restored.cursor
                        sponsorEligibleReels = restored.sponsored
                        savedReels = restored.saved
                        selectedReelId = restored.reelId
                        reelResumeId = restored.reelId
                        reelResumeMs = restored.positionMs
                        directReel = ""
                        reelProfileReturn = null
                        return@LaunchedEffect
                    }
                    val requestedReel = directReel
                    val eligible = requestedReel.isBlank() && !savedReels && selectedReelId <= 0
                    val result = api.request("/api/reels" + (if (requestedReel.isNotBlank()) "?reel_id=$requestedReel" else if (savedReels) "?saved=1" else ""))
                    sponsorEligibleReels = eligible
                    rows = validReelRows(result.rows())
                    directReel = ""
                    nextReels = result.optString("next_cursor").takeUnless { it == "null" }.orEmpty()
                }
                "دردشة" -> {
                    val owner=profile.optInt("id")
                    val session=api.token
                    if(owner<=0||session==null)return@LaunchedEffect
                    val inboxMode=conversationInbox
                    if(conversationRowsOwner!=owner||conversationRowsInbox!=inboxMode){rows=emptyList();nextConversations=""}
                    val result=api.request("/api/conversations?inbox=$inboxMode")
                    if(api.token!=session||profile.optInt("id")!=owner||conversationInbox!=inboxMode)return@LaunchedEffect
                    val hasRequests=result.has("requests_unread")
                    val count=strictNonnegativeCount(result.opt("requests_unread"))
                    if(hasRequests&&count==null)throw IllegalStateException("invalid_conversation_response")
                    requestsSupported=hasRequests
                    if(!requestsSupported&&inboxMode!="main"){conversationInbox="main";return@LaunchedEffect}
                    if(count!=null)requestsUnread=count else requestsUnread=0
                    rows=result.rows();nextConversations=result.optString("next_cursor").takeUnless{it=="null"}.orEmpty()
                    conversationRowsOwner=owner;conversationRowsInbox=inboxMode
                }
                "محادثة جديدة" -> creators = api.request("/api/creators").rows()
                "محادثة" -> rows = api.request("/api/messages/$peerId").rows()
                "المحفوظات" -> rows = api.request("/api/saved").rows()
                "الحجوزات" -> rows = api.request("/api/bookings").rows()
                "المحفظة" -> {
                    withdrawalHistory = api.request("/api/withdrawals").rows()
                    withdrawalHistoryLoaded = true
                    recentTransactionsError = false
                    recentTransactions = try { api.request("/api/financial-history").rows().take(6) }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { recentTransactionsError = true; emptyList() }
                }
                "الإشعارات" -> {
                    val ownerId=profile.optInt("id")
                    val session=api.token ?: return@LaunchedEffect
                    noticeReadEpoch++
                    try {
                        val result=api.request(if(openingNoticePlan==null)"/api/notifications?read_snapshot=1" else "/api/notifications")
                        if(!notificationScopeCurrent(ownerId,session,true))return@LaunchedEffect
                        val parsed=notificationPage(result) ?: throw IllegalStateException("invalid_notification_response")
                        notificationRows=parsed.items;notificationLoaded=true
                        unreadNotifications=parsed.unread;noticeCursor=parsed.cursor
                        if(openingNoticePlan==null)openingNoticePlan=notificationOpeningReadPlan(result)
                        val plan=openingNoticePlan
                        val body=plan?.payload
                        if(body!=null&&plan!=null){
                            try {
                                if(!notificationScopeCurrent(ownerId,session,true))return@LaunchedEffect
                                val ack=api.request("/api/notifications","POST",body)
                                if(!notificationScopeCurrent(ownerId,session,true))return@LaunchedEffect
                                val count=ack.notificationUnreadCount()
                                if(!notificationReadAcknowledged(ack,plan.count)||count==null)throw IllegalStateException("notification_read_unacknowledged")
                                openingNoticePlan=plan.copy(payload=null)
                                unreadNotifications=count
                                notice=plan.warning.orEmpty()
                            }catch(e:CancellationException){throw e}
                            catch(e:Exception){
                                // A retry uses this captured token/IDs, not a fresh membership.
                                if(e.message=="notification_snapshot_expired"||e.message=="invalid_notification_snapshot"){
                                    val message="انتهت صلاحية طلب تعليم الإشعارات. افتح القائمة مجددًا."
                                    openingNoticePlan=plan.copy(payload=null,warning=message)
                                    notice=message
                                }else notice="تعذّر تعليم الإشعارات كمقروءة. اضغط تحديث لإعادة المحاولة."
                            }
                            try{
                                if(!notificationScopeCurrent(ownerId,session,true))return@LaunchedEffect
                                val fresh=api.request("/api/notifications")
                                if(!notificationScopeCurrent(ownerId,session,true))return@LaunchedEffect
                                val updated=notificationPage(fresh) ?: throw IllegalStateException("invalid_notification_response")
                                notificationRows=updated.items;notificationLoaded=true
                                unreadNotifications=updated.unread;noticeCursor=updated.cursor
                            }catch(e:CancellationException){throw e}
                            catch(_:Exception){
                                if(notice.isBlank())notice="تعذّر تحديث قائمة الإشعارات. اضغط تحديث."
                            }
                        }else if(plan?.warning!=null)notice=plan.warning
                    }finally{noticeReadEpoch++}
                }
                "الدعم وخدمة العملاء" -> rows = api.request("/api/support").rows()
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            if(screen=="المنشور")sharedPhoto=null
            contentError = if (screen == "دردشة" && e.message in setOf("server_unavailable","invalid_conversation_response"))
                "تعذّر تحميل المحادثات من الخادم. اضغط «إعادة المحاولة»."
                else if(screen=="الإشعارات" && e.message=="invalid_notification_response")
                    "تعذّر التحقق من الإشعارات. لم تتغير حالة القراءة. أعد المحاولة."
                else friendlyError(e.message)
            if (api.token == null) signedIn = false
        }
        finally { loading = false }
    }

    LaunchedEffect(screen,foreground,signedIn,profile.optInt("id"),requestsSupported) {
        if(screen!="دردشة"||!foreground||!signedIn||!requestsSupported)return@LaunchedEffect
        val owner=profile.optInt("id")
        val session=api.token ?: return@LaunchedEffect
        while(true){
            delay(12000)
            try{
                val result=api.request("/api/message-requests/count")
                if(api.token!=session||profile.optInt("id")!=owner)return@LaunchedEffect
                if(result.has("requests_unread")){
                    val latest=strictNonnegativeCount(result.opt("requests_unread"))
                    if(latest!=null&&latest!=requestsUnread){
                        requestsUnread=latest
                        if(conversationInbox=="requests"&&!pagingBusy)revision++
                    }
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){ /* Next poll retries. */ }
        }
    }
    val identityItems = when(screen) {
        "تصفح", "العرض" -> services
        "ريلز", "دردشة" -> rows
        else -> emptyList()
    }
    val peerList = screen == "دردشة"
    val identityIds = identityItems.map { it.optInt(if(peerList) "id" else "owner_id") }
        .filter { it > 0 }.toSet()
    var identityRevision by remember { mutableIntStateOf(0) }
    if (signedIn && foreground && identityIds.isNotEmpty()) {
        RelaxiaRoomRealtimeGuard(api, "", profile.optInt("id"), onEvicted = {},
            observedIds = identityIds, onProfileChanged = { identityRevision++ })
    }
    LaunchedEffect(screen, foreground, signedIn, identityIds, identityRevision) {
        if(!signedIn || !foreground || identityIds.isEmpty()) return@LaunchedEffect
        delay(120)
        while(true) {
            try {
                val people = identityIds.chunked(100).flatMap { ids ->
                    api.request("/api/public-identities?ids="+ids.joinToString(",")).rows()
                }.associateBy { it.optInt("user_id") }
                val offers = screen == "تصفح" || screen == "العرض"
                val current = if(offers) services else rows
                val updated = current.map { item ->
                    val person = people[item.optInt(if(peerList) "id" else "owner_id")]
                    if(person == null) item else {
                        val fields = mapOf(
                            (if(peerList) "display_name" else "owner_name") to "name",
                            (if(offers) "owner_frame" else "selected_frame") to "selected_frame",
                            (if(offers) "owner_avatar_url" else "avatar_url") to "avatar_url",
                            "level" to "level", "vip_tier" to "vip_tier", "identity_verified" to "identity_verified"
                        )
                        if(fields.all { (key,source) -> item.opt(key)==person.opt(source) }) item
                        else JSONObject(item.toString()).apply { fields.forEach { (key,source) -> put(key,person.get(source)) } }
                    }
                }
                if(offers) services=updated else rows=updated
            } catch(e:CancellationException){ throw e } catch(_:Exception){ /* Retry after reconnect. */ }
            delay(10000)
        }
    }

    val viewedProfileId = if (screen == "حسابي") profile.optInt("id") else creator.optInt("id")
    var profileRevision by remember(viewedProfileId) { mutableIntStateOf(0) }
    if (signedIn && foreground && screen in setOf("حسابي", "صفحة المذيعة")) {
        RelaxiaRoomRealtimeGuard(api, "", profile.optInt("id"), onEvicted = {},
            observedProfileId = viewedProfileId, onProfileChanged = { profileRevision++ })
    }
    LaunchedEffect(signedIn, foreground, screen, viewedProfileId, profileRevision) {
        if (!signedIn || !foreground || viewedProfileId <= 0 ||
            screen !in setOf("حسابي", "صفحة المذيعة")) return@LaunchedEffect
        val own = screen == "حسابي"
        while (true) {
            try {
                val fresh = api.request(if (own) "/api/me" else "/api/creators/$viewedProfileId")
                if (own) profile = fresh
                else if (!submitting && fresh.positiveServerId("id") == viewedProfileId) creator = fresh
                else if (!submitting && fresh.positiveServerId("id") != viewedProfileId) {
                    creatorContent = emptyList(); creator = JSONObject(); reelProfileReturn = null
                    back(); notice = "هذا الملف غير متاح حاليًا."
                    return@LaunchedEffect
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!own && e.message in setOf("creator_unavailable", "resource_unavailable", "server_error_404")) {
                    creatorContent = emptyList(); creator = JSONObject(); reelProfileReturn = null
                    back(); notice = "هذا الملف غير متاح حاليًا."
                    return@LaunchedEffect
                }
                // Ordinary connection errors retain the last authoritative snapshot.
            }
            delay(3000)
        }
    }

    LaunchedEffect(signedIn, foreground, profile.optInt("id")) {
        if(!signedIn || !foreground)return@LaunchedEffect
        val inbox=MessageInbox(context,api.storageScope,profile.optInt("id"))
        var nextCapabilityCheck = 0L
        var messageVersion = 0
        while(true){
            try {
                val now = android.os.SystemClock.elapsedRealtime()
                if (now >= nextCapabilityCheck) {
                    messageVersion = api.request("/health/").optInt("messaging_version")
                    nextCapabilityCheck = now + 60_000L
                }
                if(messageVersion>=3)api.request("/api/presence","POST",JSONObject())
                if(messageVersion>=2){
                    val received=api.request("/api/delivery/incoming").rows()
                    if(received.isNotEmpty()){
                        withContext(Dispatchers.IO){inbox.save(received)}
                        api.request("/api/delivery/acknowledge","POST",JSONObject().put("ids",org.json.JSONArray(received.map{it.optInt("id")})))
                    }
                }
            }catch(e:CancellationException){throw e}catch(e:Exception){}
            delay(4000)
        }
    }
    LaunchedEffect(signedIn, foreground, profile.optInt("id"), activeCall,screen) {
        if (!signedIn || !foreground || activeCall.isNotBlank() || screen=="البث المباشر") { incomingCall = null; return@LaunchedEffect }
        var callsSupported = false
        while (true) {
            try {
                if (!callsSupported) {
                    callsSupported = api.request("/health/").optInt("calls_version") >= 1
                    if (!callsSupported) {
                        delay(60_000)
                        continue
                    }
                }
                incomingCall = api.request("/api/calls").optJSONObject("incoming")
            }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { incomingCall = null }
            delay(3000)
        }
    }
    DisposableEffect(incomingCall?.optString("id"), foreground) {
        if(foreground)incomingCall?.optString("id")?.takeIf{it.isNotBlank()}?.let{
            com.example.notifications.IncomingCallActions.dismissVisibleCall(context,it)
        }
        val tone = if(incomingCall != null && foreground) runCatching { android.media.RingtoneManager.getRingtone(context, android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE)) }.getOrNull() else null
        runCatching { tone?.play() }
        onDispose { runCatching { tone?.stop() } }
    }
    CompositionLocalProvider(LocalRelaxiaLanguage provides uiLanguage) {
    MyApplicationTheme(darkTheme = dark, layoutDirection = relaxiaLayoutDirection(uiLanguage)) {
        if (restoring) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.safeDrawingPadding().padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(20.dp))
                    Text(uiText(com.example.R.string.ui_account_opening))
                }
            }
            return@MyApplicationTheme
        }
        if (!signedIn && remembered) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.safeDrawingPadding().padding(28.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    Text(uiText(com.example.R.string.ui_login_title), style = MaterialTheme.typography.headlineLarge)
                    Text(uiText(com.example.R.string.ui_saved_sign_in_error))
                    if (notice.isNotBlank()) Text(localizedAppNotice(notice), color = MaterialTheme.colorScheme.error)
                    ReferencePrimary(uiText(com.example.R.string.ui_retry), !submitting) { resumeRevision++ }
                    TextButton(onClick = { perform { api.forgetSession(); remembered = false; notice = "" } }, enabled = !submitting) { Text(uiText(com.example.R.string.ui_different_account)) }
                }
            }
            return@MyApplicationTheme
        }
        if (!signedIn) {
            if(accountDiscipline?.optString("status") in listOf("suspended","banned_permanent")){
                val s=accountDiscipline!!
                val suspended=s.optString("status")=="suspended"
                val until=runCatching{java.time.Instant.parse(s.optString("suspended_until")).toEpochMilli()}.getOrDefault(0L)
                val left=((until-restrictionClock)/1000).coerceAtLeast(0)
                Surface(Modifier.fillMaxSize().safeDrawingPadding(),color=MaterialTheme.colorScheme.background){
                    Column(Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.Center){
                        Icon(Icons.Rounded.GppBad,contentDescription=null,
                            modifier=Modifier.size(60.dp),tint=MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(18.dp))
                        Text(if(suspended)uiText(com.example.R.string.ui_account_suspended)else"تم حظر الحساب نهائيًا",
                            style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        Text(uiText(com.example.R.string.ui_decision_reason_prefix)+s.optString("reason"),
                            style=MaterialTheme.typography.bodyLarge)
                        if(suspended){
                            Spacer(Modifier.height(16.dp))
                            Text(uiText(com.example.R.string.ui_time_remaining_prefix)+(left/86400)+" يوم · "+
                                ((left%86400)/3600)+" ساعة · "+
                                ((left%3600)/60)+" دقيقة · "+(left%60)+" ثانية",
                                style=MaterialTheme.typography.titleMedium)
                        }
                        Spacer(Modifier.height(20.dp))
                        OutlinedButton(onClick={accountDiscipline=null;notice="";password=""}){
                            Text(uiText(com.example.R.string.ui_return_login))
                        }
                        Text(uiText(com.example.R.string.ui_appeal_support),
                            modifier=Modifier.padding(top=12.dp),
                            style=MaterialTheme.typography.bodySmall)
                    }
                }
                return@MyApplicationTheme
            }
            ReferenceLogin(register, submitting, notice, username, password, email, adultConfirmed,
                { username = it }, { password = it }, { email = it }, { adultConfirmed = it },
                { register = !register; notice = "" }, { perform {
                    // Existing accounts (including administrators) must not be blocked by
                    // the *registration* version handshake.
                    val body = JSONObject().put("email",email.trim()).put("password",password)
                    if (register) {
                        api.requireSimpleRegistration()
                        body.put("gender",gender).put("display_name",username.trim()).put("adult_confirmed", adultConfirmed).put("accept_non_explicit_policy", true)
                        if (email.isNotBlank()) body.put("email", email.trim())
                    }
                    api.request(if (register) "/api/register" else "/api/login", "POST", body)
                    profile = api.request("/api/me")
                    password = ""; signedIn = true; tab = 0
                    page = if (profile.optBoolean("is_admin")) "لوحة الإدارة" else ""
                    if (!api.sessionSaved) notice = "تم الدخول. تعذّر حفظ الجلسة على هذا الجهاز، وقد تحتاج للدخول مجددًا عند إغلاق التطبيق."
                } }, gender=gender, onGender={gender=it},onForgot={securityDialog=true},onLanguageChange={changeLanguage(it)})
            return@MyApplicationTheme
        }
        if (signedIn && profile.optBoolean("account_restricted")) {
            AccountNotices(api){perform{api.request("/api/logout","POST",JSONObject().put("push_token",context.getSharedPreferences("relaxia_push",0).getString("token","")));signedIn=false;remembered=false;profile=JSONObject();page=""}}
            return@MyApplicationTheme
        }
        var heldRoom by remember { mutableStateOf("") }
        var miniTitle by remember { mutableStateOf("") }
        var miniMic by remember { mutableStateOf("مستمع") }
        val liveRoute = screen in listOf("البث المباشر","الغرف الصوتية", HomeBroadcastSetupRoute,"بدء غرفة صوتية","بدء بث فيديو")
        if ((liveRoute || heldRoom.isNotBlank()) && activeCall.isBlank()) {
            val route = heldRoom.ifBlank { screen }
            val mini = !liveRoute
            fun minimize(title:String) {
                miniTitle=title
                heldRoom=route
                page=""
                routeHistory=arrayListOf()
                tab=0
            }
            Box(if(mini) Modifier.size(1.dp) else Modifier.fillMaxSize()) {
                LiveLobby(api,baseUrl,{showCreator(it)},{buyCredits()},
                    initialFilter = when (route) {
                        HomeBroadcastSetupRoute, "بدء بث فيديو" -> "video"
                        "الغرف الصوتية", "بدء غرفة صوتية" -> "audio"
                        else -> "all"
                    },
                    initialCreate = route in listOf(HomeBroadcastSetupRoute, "بدء غرفة صوتية", "بدء بث فيديو"),
                    initialRoomId = selectedHomeRoomId,
                    minimized=mini,onMinimize={minimize(it)},onMicStatus={miniMic=it},
                    onRoomMessage={id,name->minimize(miniTitle.ifBlank{"الغرفة الصوتية"});startChat(id,name)},
                    onSessionClosed={heldRoom="";miniTitle="";miniMic="مستمع"}
                ){heldRoom="";selectedHomeRoomId="";back();revision++}
            }
            if (!mini) return@MyApplicationTheme
            if(screen !in listOf("نشر ريلز","إضافة عرض","نشر صورة مدفوعة")) androidx.compose.ui.window.Popup(alignment=Alignment.TopStart) {
                Surface(onClick={open(heldRoom)},modifier=Modifier.statusBarsPadding().padding(start=8.dp,top=4.dp),
                    shape=RoundedCornerShape(20.dp),color=MaterialTheme.colorScheme.primaryContainer,shadowElevation=5.dp) {
                    Text("↩  "+miniTitle.take(12)+" · "+miniMic,Modifier.padding(horizontal=12.dp,vertical=9.dp),
                        style=MaterialTheme.typography.labelMedium,maxLines=1)
                }
            }
        }
        if (activeCall.isNotBlank() && signedIn) {
            InternalCallScreen(api, baseUrl, activeCall, profile.optInt("id")) { finishInternalCall() }
            return@MyApplicationTheme
        }
        incomingCall?.let { incoming ->
            IncomingCallPresentation(incoming,submitting,
                onAccept={respondIncomingCall(incoming,"accept")},
                onReject={respondIncomingCall(incoming,"reject")},
                error=incomingActionError?.takeIf{it.first==incoming.optString("id")}?.second.orEmpty())
        }
        if (screen=="لوحة الإدارة" && profile.optBoolean("is_admin")) {
            AdminCentre(api,profile.publicAccountName(),profile.optInt("id"),dark=dark,onThemeChange={ selected -> dark=selected; prefs.edit().putBoolean("dark",selected).apply() }){back()}
            return@MyApplicationTheme
        }
        if (screen in listOf("شحن الرصيد", "تفعيل البائع", "يا نصيب", "العجلة")) {
            CommerceScreen(api, screen) { back(); revision++ }
            return@MyApplicationTheme
        }
        if(screen=="التنبيهات"){AccountNotices(api){back()};return@MyApplicationTheme}
        if(screen=="الحسابات المحظورة"){BlockedAccounts(api){back()};return@MyApplicationTheme}
        if(screen=="سجل العمليات"){FinancialHistory(api){back()};return@MyApplicationTheme}
        if(screen=="الحجوزات"){BookingHistory(api,explore={tab=2;back();revision++}){back();revision++};return@MyApplicationTheme}

        if (screen in listOf("إضافة عرض","نشر ريلز","نشر صورة مدفوعة")) {
            SellerPublishScreen(api, initialReel = screen == "نشر ريلز",initialPhoto=screen=="نشر صورة مدفوعة",returnToRoom=if(heldRoom.isNotBlank())({open(heldRoom)}) else null, accountId=profile.optInt("id"),onHome={page="";tab=0;revision++},
                onView={isReel,result->
                    if (isReel) { back(); enterReels(result.getInt("id").toString()) }
                    else {val item=result.optJSONObject("item");if(item!=null)showService(item) else {page="";tab=2;revision++}}
                }) { back(); revision++ }
            return@MyApplicationTheme
        }
        if (screen == "محادثة" && peerId.toIntOrNull() != null) {
            chatState.SaveableStateProvider("conversation-${profile.optInt("id")}-$peerId") {
                ConversationScreen(api, peerId.toInt(), peerName, profile.optInt("id"), message, { message = it }, { buyCredits() }, { openInternalCall(it) }, isSeller=profile.optBoolean("publishing_allowed"),openPeerProfile={id,onError->showCreator(id,chatProfileError=onError)}) { back(); revision++ }
            }
            return@MyApplicationTheme
        }
        peopleTarget?.let { (id, kind) ->
            FollowPeopleDialog(api,id,kind,onDismiss={peopleTarget=null;revision++},
                onProfile={personId->peopleTarget=null;showCreator(personId)})
        }
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            floatingActionButtonPosition = FabPosition.Start,
            floatingActionButton = {
                when {
                    page.isBlank() && screen == "تصفح" && !fullScreenReels -> {
                        // Both launchers remain above the bottom navigation on the
                        // main feed; never start a room/capture or publish on tap.
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                            HomeStartBroadcastButton{selectedHomeRoomId="";open(HomeBroadcastSetupRoute)}
                            HomePublishingPencil{showCreationSheet=true}
                        }
                    }
                    page.isBlank() && screen == "العرض" -> {
                        SmallFloatingActionButton(
                            onClick = { showCreationSheet = true },
                            modifier = Modifier.size(48.dp), shape = CircleShape,
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ) { Icon(Icons.Rounded.Edit, uiText(R.string.ui_create)) }
                    }
                }
            },
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                if (screen == "تصفح") {
                    RoyalHomeHeader(profile, unreadNotifications,
                        onNotices={open("الإشعارات")}, onExplore={selectedHomeRoomId="";open("البث المباشر")},
                        onProfile={page="";tab=4},
                        onBroadcast={selectedHomeRoomId="";open(HomeBroadcastSetupRoute)},
                        onCreate={showCreationSheet=true}, onWallet={buyCredits()},
                        onSaved={open("المحفوظات")}, onRefresh={revision++},
                        onSupport={open("الدعم وخدمة العملاء")},following=followingOnly,onFollowing={followingOnly=it})
                } else if (screen != "حسابي" && screen != "صفحة المذيعة" && !fullScreenReels) TopAppBar(
                    title = {
                        if (screen == "تصفح") Text("Relaxia", fontSize = 23.sp, fontWeight = FontWeight.Bold)
                        else Text(if (screen == "محادثة") peerName.ifBlank { uiText(R.string.ui_chat) } else localizedRouteTitle(screen), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    navigationIcon = { if (page.isNotBlank()) IconButton(onClick = { back() }) { Icon(if(relaxiaLayoutDirection(uiLanguage)==androidx.compose.ui.unit.LayoutDirection.Rtl) Icons.Rounded.ArrowForward else Icons.Rounded.ArrowBack, uiText(R.string.ui_back)) } },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    actions = {
                        if (screen in listOf("العرض", "دردشة")) IconButton(onClick={buyCredits()}){RelaxiaCoin(Modifier.size(25.dp).semantics { contentDescription = "الرصيد" })}
                        if (screen in listOf("تصفح", "المحفظة")) {
                            BadgedBox(badge = {
                                if (unreadNotifications > 0) Badge {
                                    Text(if (unreadNotifications > 99) "99+" else unreadNotifications.toString())
                                }
                            }) {
                                IconButton(onClick = { open("الإشعارات") }) {
                                    Icon(Icons.Rounded.Notifications, uiText(R.string.ui_notifications))
                                }
                            }
                        }
                    when (screen) {
                            "تصفح" -> HomeToolbarActions({showCreationSheet=true},{buyCredits()},{open("المحفوظات")},{revision++},{open("الدعم وخدمة العملاء")})
                            "العرض" -> {
                                IconButton(onClick = { open("الحجوزات") }) { Icon(Icons.Rounded.ShoppingBag, uiText(R.string.ui_my_bookings)) }
                            }
                        }
                        if ((screen in destinations && screen != "تصفح") || screen in listOf("المحفوظات", "الحجوزات", "المحفظة", "الإشعارات", "محادثة", "الدعم وخدمة العملاء"))
                            IconButton(enabled = !loading, onClick = { revision++ }) { Icon(Icons.Rounded.Refresh, uiText(R.string.ui_refresh)) }
                    }
                )
            },
            bottomBar = {
                if (page.isBlank() && !fullScreenReels) {
                    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).navigationBarsPadding()) {
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 3.dp,
                        windowInsets = WindowInsets(0,0,0,0),
                        modifier = Modifier.heightIn(min = 66.dp)
                    ) {
                        destinations.forEachIndexed { index, _ ->
                            val active = tab == index
                            val iconScale by animateFloatAsState(
                                targetValue = if (active) 1.13f else 1f,
                                animationSpec = tween(durationMillis = 190),
                                label = "nav_$index"
                            )
                            NavigationBarItem(
                                selected = active,
                                onClick = {
                                    if (index == 1 && tab != 1) enterReels()
                                    else if (tab == 1 && index != 1) {
                                        reelOriginPage = ""; reelOriginHistory = arrayListOf()
                                    }
                                    savedReels = false
                                    selectedReelId = 0
                                    directReel = ""
                                    tab = index
                                    query = ""
                                    category = "الكل"
                                    searchCategory = "الكل"
                                    notice = ""
                                },
                                icon = {
                                    Icon(destinationIcons[index], uiText(destinationLabels[index]),
                                        Modifier.size(21.dp).graphicsLayer {
                                            scaleX = iconScale
                                            scaleY = iconScale
                                        })
                                },
                                label = {
                                    Text(uiText(destinationLabels[index]), fontSize = 11.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1)
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                    } // navigationBarsPadding wrapper
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                if (submitting) LuxuryLoadingStatus(uiText(R.string.ui_submitting))
                if(screen !in setOf("حسابي","صفحة المذيعة")&&(notice.isNotBlank()||contentError.isNotBlank()))
                    ReferenceStatusBanner(notice.ifBlank{contentError},error=notice.isBlank()&&contentError.isNotBlank(),
                        modifier=Modifier.padding(horizontal=RelaxiaLayout.pageInset,vertical=4.dp),
                        actionLabel=if(contentError.isNotBlank())"إعادة المحاولة"else null,onAction={revision++},actionEnabled=!loading)
                if(searchLoading)LuxuryLoadingStatus(uiText(R.string.ui_searching))
                if (fullScreenReels) {
                    val reelRows = validRowsForReels
                    val campaigns = if (sponsorEligibleReels && !savedReels && directReel.isBlank() && (selectedReelId <= 0 || reelResumeId == selectedReelId)) reelSponsors else emptyList()
                    val exoAfter = remember(reelRows,exoConfig,exoConsent,sponsorEligibleReels,savedReels,directReel,selectedReelId) {
                        if(exoConfig.enabled && exoConsent==true && sponsorEligibleReels && !savedReels &&
                            directReel.isBlank() && selectedReelId<=0 && reelRows.size>=exoConfig.minimum)
                            (exoConfig.every until reelRows.size step exoConfig.every).filter { exoEligibleReel(reelRows[it]) }.toSet()
                        else emptySet()
                    }
                    val slots = remember(reelRows.size, campaigns, sponsorInterval,exoAfter) {
                        reelFeedSlots(reelRows.size, if(exoAfter.isEmpty()) campaigns else emptyList(), sponsorInterval,exoAfter)
                    }
                    val initialReelIndex = reelRows.indexOfFirst { it.positiveServerId("id") == selectedReelId }
                    val initialPage = slots.indexOf(ReelFeedSlot.Organic(initialReelIndex)).coerceAtLeast(0)
                    val pager = rememberPagerState(initialPage = initialPage, pageCount = { slots.size })
                    LaunchedEffect(reelRows, slots, selectedReelId, loading) {
                        if(selectedReelId > 0 && loadedRowsScreen == "ريلز" && !loading){
                            val index = reelRows.indexOfFirst { it.positiveServerId("id") == selectedReelId }
                            if (index >= 0) {
                                val pageIndex = slots.indexOf(ReelFeedSlot.Organic(index))
                                if (pageIndex >= 0) pager.scrollToPage(pageIndex)
                            }
                            else notice = "الريل المختار لم يعد ضمن المقترحات الحالية."
                            selectedReelId = 0
                        }
                    }
                    val organicIndex = when (val slot = slots.getOrNull(pager.currentPage)) {
                        is ReelFeedSlot.Organic -> slot.index
                        is ReelFeedSlot.Sponsored -> slot.after - 1
                        is ReelFeedSlot.ExoClick -> slot.after - 1
                        null -> -1
                    }
                    LaunchedEffect(organicIndex,selectedReelId){
                        if (selectedReelId == 0 && organicIndex >= 0 && reelRows.getOrNull(organicIndex)?.positiveServerId("id") != reelResumeId) {
                            reelResumeId = 0; reelResumeMs = 0L
                        }
                    }
                    LaunchedEffect(organicIndex,reelRows.size,nextReels){
                        if(organicIndex>=0 && organicIndex>=reelRows.size-3 && nextReels.isNotBlank() && !moreReels){
                            moreReels=true
                            try{val result=api.request("/api/reels?before="+nextReels+(if(savedReels)"&saved=1"else ""));rows=validReelRows(rows+result.rows());nextReels=result.optString("next_cursor").takeUnless{it=="null"}.orEmpty()}
                            catch(e:CancellationException){throw e}
                            catch(e:Exception){contentError="تعذّر تحميل المزيد من الريلز."}
                            finally{moreReels=false}
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black)) {
                        VerticalPager(state = pager, key = { pageIndex ->
                            when (val slot = slots.getOrNull(pageIndex)) {
                                is ReelFeedSlot.Organic -> "reel:" + (reelRows.getOrNull(slot.index)?.positiveServerId("id") ?: "missing-$pageIndex")
                                is ReelFeedSlot.Sponsored -> "sponsor:${slot.after}:${slot.campaign.id}"
                                is ReelFeedSlot.ExoClick -> "exoclick:${slot.after}"
                                null -> "reel:empty:$pageIndex"
                            }
                        }, modifier = Modifier.fillMaxSize()) { index ->
                            val slot = slots.getOrNull(index) ?: return@VerticalPager
                            if(slot is ReelFeedSlot.ExoClick) {
                                val next = reelRows.getOrNull(slot.after)
                                val nextId=next?.positiveServerId("id") ?: 0
                                var admitted by remember(nextId) { mutableStateOf(false) }
                                val visible=foreground && pager.settledPage==index && !pager.isScrollInProgress
                                val adScope=rememberCoroutineScope()
                                LaunchedEffect(visible, nextId) {
                                    if(visible && next!=null && exoEligibleReel(next)) {
                                        admitted=exoSession.takeReel(nextId, android.os.SystemClock.elapsedRealtime(),exoConfig.cooldownMs)
                                        if(!admitted && pager.settledPage==index) pager.scrollToPage((index+1).coerceAtMost(slots.lastIndex))
                                    } else admitted=false
                                }
                                if(visible && admitted && next!=null) ExoClickReelAd(next.optString("video_url")) {
                                    admitted=false
                                    adScope.launch { if(pager.settledPage==index && !pager.isScrollInProgress) pager.scrollToPage((index+1).coerceAtMost(slots.lastIndex)) }
                                }
                                return@VerticalPager
                            }
                            if (slot is ReelFeedSlot.Sponsored) {
                                ReelSponsorCard(slot.campaign)
                                return@VerticalPager
                            }
                            val row = reelRows.getOrNull((slot as ReelFeedSlot.Organic).index) ?: return@VerticalPager
                            val reelId = row.positiveServerId("id") ?: return@VerticalPager
                            ReelItemView(
                                row = row,
                                active = foreground && pager.currentPage == index,
                                initialPositionMs = if (reelResumeId == reelId) reelResumeMs else 0L,
                                onChat = { row.positiveServerId("owner_id")?.let { startChat(it, row.publicAccountName("owner_name")) } },
                                onCreator = { position ->
                                    val ownerId = row.positiveServerId("owner_id")
                                    if (ownerId == null) notice = "هذا الملف غير متاح حاليًا."
                                    else showCreator(ownerId, ReelProfileReturn(
                                        profile.optInt("id"), reelRows, nextReels, reelId, position,
                                        sponsorEligibleReels, savedReels
                                    ))
                                },
                                api = api,
                                onBookingDone = { open("الحجوزات"); notice = "حُجز المبلغ بانتظار قبول مقدم الخدمة." },
                                onReport = {
                                    val owner=row.positiveServerId("owner_id")
                                    val viewer=profile.positiveServerId("id")
                                    if (owner!=null && viewer!=null && owner!=viewer && api.token!=null) {
                                        reportKind="reel"; reportId=reelId.toString(); reason=""; open("إرسال بلاغ")
                                    }
                                },
                                onHidden = {rows=rows.filterNot{it.optInt("id")==row.optInt("id")}},
                                viewerId = profile.optInt("id"),
                                onUnlocked = { changed ->
                                    rows=rows.map{before->
                                        if(before.optInt("id")==changed.optInt("id"))
                                            JSONObject(before.toString())
                                                .put("locked",false)
                                                .put("video_url",changed.optString("video_url"))
                                        else before
                                    }
                                }
                            )
                        }
                        Text(uiText(com.example.R.string.ui_reels),
                            modifier = Modifier.align(Alignment.TopCenter)
                                .padding(top = 20.dp)
                                .background(Color.Black.copy(alpha = 0.42f), RoundedCornerShape(16.dp))
                                .padding(horizontal = 18.dp, vertical = 8.dp),
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(
                            onClick = { leaveReels() },
                            modifier = Modifier.align(Alignment.TopStart).padding(start=12.dp, top=12.dp)
                                .background(Color(0xDC101D37), CircleShape)
                        ) { Icon(Icons.Rounded.ArrowForward, uiText(com.example.R.string.ui_back), tint=Color.White) }
                    }
                } else PullToRefreshBox(isRefreshing = loading || (screen=="تصفح" && homePhotosLoading), onRefresh = { if (!loading && (screen!="تصفح" || !homePhotosLoading)) revision++ }, modifier = Modifier.weight(1f)) {
                LazyColumn(Modifier.fillMaxSize().then(if (screen == "المحفظة") Modifier.imePadding() else Modifier), state=mainListState, contentPadding = PaddingValues(top = if(screen=="تصفح") 2.dp else 6.dp, bottom = when(screen) {"العرض"->68.dp;"تصفح"->84.dp;else->24.dp}), verticalArrangement = Arrangement.spacedBy(if (screen == "تصفح") 4.dp else 12.dp)) {
                    if ((loading && rows.isEmpty() && screen in listOf("دردشة", "الحجوزات", "المحفوظات", "ريلز")) || (loading && services.isEmpty() && screen == "العرض") || (loading&&notificationRows.isEmpty()&&screen=="الإشعارات")) item { LuxurySkeletonCards() }
                    when (screen) {
                        "تصفح" -> {
                            item(key = "home_live_preview") {
                                RelaxiaActiveHomeStreams(
                                    rooms = livePreview, loading = livePreviewLoading, unavailable = livePreviewError,
                                    onOpenRoom = { room ->
                                        selectedHomeRoomId = room.optString("id")
                                        open("البث المباشر")
                                    },
                                    onBrowse = { selectedHomeRoomId = ""; open("البث المباشر") }
                                )
                            }
                            item(key="suggested_reels"){
                                ServerHomeReelCovers(homeReels, onOpenReel={enterReels(target=it.toString(),preview=it)},
                                    onOpenAll={enterReels()}, following=followingOnly,
                                    loading=homeReelsLoading,unavailable=homeReelsFailed)
                            }
                            if(exoConfig.enabled && foreground) item(key="exo_privacy") {
                                ExoClickPrivacyChoice(exoConsent) { exoConsent=it }
                            }
                            item(key = "home_feed_heading") {
                                Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
                                    Text(uiText(com.example.R.string.ui_community),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                                }
                            }
                            if (homePhotos.isEmpty() && !homePhotosLoading && !homePhotosFailed && !loading && contentError.isBlank()) item(key = "home_empty") {
                                CompactHomeEmpty { showCreationSheet = true }
                            }
                            homePhotos.forEachIndexed { photoIndex,photo ->
                              item(key="feed-photo-"+photo.optInt("id")) {
                                val id=photo.optInt("id")
                                Column(Modifier.fillMaxWidth().padding(horizontal=10.dp)) {
                                    CreatorContentCard(api, photo,
                                        photo.optInt("owner_id")==profile.optInt("id"),
                                        onChanged={updated->homePhotos=homePhotos.map {
                                            if(it.optInt("id")==id) JSONObject(updated.toString()).put("kind","photo") else it
                                        }},
                                        onDeleted={homePhotos=homePhotos.filterNot { it.optInt("id")==id }},
                                        onPlayReel={ reelId->enterReels(reelId.toString()) },
                                        onOpenService={ offer->showService(offer) }, homePresentation=true, communityPhoto=true,
                                        onOwner={ photo.positiveServerId("owner_id")?.let { showCreator(it) } })
                                }
                            }
                            if(exoConfig.enabled && exoConsent==true && foreground && homePhotos.size>=4 && photoIndex==2) item(key="exo_native_home") {
                                val visible by remember(mainListState) { derivedStateOf {
                                    mainListState.layoutInfo.visibleItemsInfo.any{ it.key=="exo_native_home" &&
                                        it.offset>=mainListState.layoutInfo.viewportStartOffset &&
                                        it.offset+it.size<=mainListState.layoutInfo.viewportEndOffset }
                                }}
                                var admitted by remember { mutableStateOf(false) }
                                LaunchedEffect(visible) { if(visible) admitted=exoSession.takeHome() else admitted=false }
                                if(admitted && visible) ExoClickHomeAd()
                                else if(!exoSession.homeAttempted) Spacer(Modifier.height(280.dp))
                            }
                            }
                            if (homePhotosFailed || homePhotosCursor.isNotBlank()) item(key="more-home-photos") {
                                TextButton(enabled=!homePhotosLoading,onClick={
                                    if(homePhotosFailed) revision++ else homePhotosBefore=homePhotosCursor
                                }) { Text(if(homePhotosFailed) uiText(com.example.R.string.ui_reload_photos) else "تحميل صور أقدم") }
                            }
                        }
                        "المنشور" -> {
                            sharedPhoto?.takeIf{sharedPhotoAccount==profile.optInt("id")}?.let { photo ->
                                item(key="shared-photo-${photo.optInt("id")}") {
                                    Column(Modifier.fillMaxWidth().padding(horizontal=14.dp)){
                                        CreatorContentCard(api,photo,photo.optInt("owner_id")==profile.optInt("id"),
                                            onChanged={sharedPhoto=JSONObject(it.toString()).put("kind","photo")},
                                            onDeleted={sharedPhoto=null;back();revision++},
                                            onPlayReel={enterReels(target=it.toString())},
                                            onOpenService={showService(it)},homePresentation=true,
                                            onOwner={photo.positiveServerId("owner_id")?.let{showCreator(it)}})
                                    }
                                }
                            }
                        }
                        "العرض", "المحفوظات" -> {
                            item { SearchField(query, { query = it }, uiText(com.example.R.string.ui_search_services)) }
                            item { LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(listOf("الكل", "خدمة", "منتج", "جلسة")) { label -> FilterChip(category == label, onClick = { category = label }, label = { Text(label) }) }
                            } }
                            val visible = (if (screen == "المحفوظات") rows else services).filter { (category == "الكل" || it.optString("category") == category) && (screen!="المحفوظات" || (it.optString("title")+it.optString("description")).contains(query, true)) }
                            if (visible.isEmpty() && !loading && contentError.isBlank()) item { ReferenceEmpty(Icons.Rounded.Storefront, uiText(com.example.R.string.ui_no_offers), uiText(com.example.R.string.ui_empty_offers_detail)) }
                            items(visible.chunked(marketplaceColumns), key = { it.first().optInt("id") }) { pair -> Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                pair.forEach { service -> Box(Modifier.weight(1f)) { OfferCard(service) { showService(service) } } }
                                if (pair.size == 1 && marketplaceColumns == 2) Spacer(Modifier.weight(1f))
                            } }
                        }
                        "تفاصيل العرض" -> {
                            item { OpenableFittedPhoto(selected.optString("image_url"), Modifier.fillMaxWidth().height(290.dp), fittedInline = true) }
                            item { Column(Modifier.padding(horizontal = 22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                Text(selected.optString("category", "خدمة"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(selected.optString("title"), style = MaterialTheme.typography.headlineLarge)
                                Text(usd(selected.optLong("price_cents")), fontSize = 25.sp, fontWeight = FontWeight.Bold)
                                Text(selected.optString("description"), style = MaterialTheme.typography.bodyLarge)
                                ReferenceRow(Icons.Rounded.PersonOutline, selected.publicAccountName("owner_name"), "عرض الملف الشخصي") { showCreator(selected.optInt("owner_id")) }
                                ServiceBookingButton(api,selected){open("الحجوزات");notice="حُجز المبلغ بانتظار قبول مقدم الخدمة."}
                                OutlinedButton(onClick = { reportKind = "service"; reportId = selected.optInt("id").toString(); open("إرسال بلاغ") }, modifier = Modifier.fillMaxWidth()) { Text(uiText(com.example.R.string.ui_report_offer)) }
                            } }
                        }
                        "دردشة" -> {
                            val authorizedConversations = rows.takeIf { loadedRowsScreen=="دردشة" && conversationRowsOwner>0 && conversationRowsOwner==profile.optInt("id") && conversationRowsInbox==conversationInbox }.orEmpty()
                            val matchingConversations = authorizedConversations.filter { conversationMatches(it, conversationSearch) }
                            if(requestsSupported)item(key="conversation-inboxes"){
                                ConversationInboxSelector(conversationInbox, requestsUnread) {
                                    if(it!=conversationInbox){conversationInbox=it;conversationSearch=""}
                                }
                            }
                            item {
                                ConversationSearchField(conversationSearch, {conversationSearch=it.take(120)})
                                if(conversationSearch.isNotBlank() && nextConversations.isNotBlank())
                                    Text(uiText(com.example.R.string.ui_loaded_chat_search),Modifier.padding(horizontal=RelaxiaLayout.pageInset),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            item { Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(uiText(com.example.R.string.ui_chat_list), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(uiText(com.example.R.string.ui_chat_count_fmt, matchingConversations.size), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                            } }
                            item { Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(onClick = { open("محادثة جديدة") }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(16.dp)) { Icon(Icons.Rounded.AddComment, null, Modifier.size(19.dp)); Spacer(Modifier.width(6.dp)); Text(uiText(com.example.R.string.ui_new_message)) }
                                OutlinedButton(onClick = { message = ""; open("الدعم وخدمة العملاء") }, shape = RoundedCornerShape(16.dp)) { Text(uiText(com.example.R.string.ui_support_short)) }
                            } }
                            if (authorizedConversations.isEmpty() && conversationSearch.isBlank() && !loading && contentError.isBlank())
                                item { ReferenceEmpty(Icons.Rounded.ChatBubbleOutline,
                                    when(conversationInbox){"requests"->"لا توجد طلبات رسائل";"ignored"->"لا توجد طلبات مخفية";else->"ابدأ حديثًا جديدًا"},
                                    when(conversationInbox){"requests"->"الرسائل من أشخاص جدد تظهر هنا بهدوء."; "ignored"->"يمكنك مراجعة ما تجاهلته أو رفضته.";else->"اختر حسابًا وابدأ برسالة أو صورة أو تسجيل صوتي."}) }
                            if(conversationSearch.isNotBlank() && matchingConversations.isEmpty() && !loading && contentError.isBlank())
                                item { ReferenceEmpty(Icons.Rounded.Search, uiText(com.example.R.string.ui_messages_no_match),
                                    if(nextConversations.isNotBlank()) "البحث في المحادثات المحمّلة. اضغط تحميل المزيد للبحث في الأقدم." else "جرّب اسمًا ظاهرًا أو رقم الحساب.") }
                            items(matchingConversations, key = { it.optInt("id") }) { person -> Box(Modifier.padding(horizontal = 20.dp)) { ConversationTile(person) { startChat(person.optInt("id"), person.publicAccountName()) } } }
                        }
                        "محادثة جديدة" -> {
                            item { ConversationSearchField(query) { query = it } }
                            if(query.trim().length>=2 && accountMatches.isEmpty() && !searchLoading && contentError.isBlank())
                                item { Text(uiText(com.example.R.string.ui_no_matching_accounts),Modifier.padding(horizontal=20.dp),color=MaterialTheme.colorScheme.onSurfaceVariant) }
                            items(if(searchLoading) emptyList() else accountMatches,key={it.optInt("id")}){person->Box(Modifier.padding(horizontal=20.dp)){
                                Surface(onClick={startChat(person.optInt("id"),person.publicAccountName())},shape=RoundedCornerShape(17.dp),color=MaterialTheme.colorScheme.surface){
                                    Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                        ReferenceAvatar(person.publicAccountName(),person.optInt("selected_frame"),48,person.optString("avatar_url"))
                                        Column(Modifier.weight(1f)){
                                            Text(person.publicAccountName(),fontWeight=FontWeight.SemiBold,maxLines=1)
                                            Text("ID: "+person.optString("public_id"),color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=12.sp)
                                        }
                                        Icon(Icons.Rounded.ChatBubbleOutline, uiText(com.example.R.string.ui_chat_open))
                                    }
                                }
                            }}
                            item { FormColumn {
                                Text(uiText(com.example.R.string.ui_chat_account_id), style = MaterialTheme.typography.titleMedium)
                                Field(publicIdInput, { if(it.length<=5) publicIdInput=it }, "رقم حساب المستلم", numeric = true)
                                ReferencePrimary(uiText(com.example.R.string.ui_open_account_number), normalizeTypedPublicId(publicIdInput).isNotBlank() && !submitting) { openChatByPublicId(publicIdInput) }
                            } }
                        }
                        "محادثة", "الدعم وخدمة العملاء" -> {
                            if (rows.isEmpty() && !loading && contentError.isBlank()) item { ReferenceEmpty(if (screen == "محادثة") Icons.Rounded.ChatBubbleOutline else Icons.Rounded.SupportAgent, "هنا تبدأ المحادثة", "الرسائل تُرسل إلى الخادم. لا توجد ردود تلقائية أو حسابات تجريبية.") }
                            items(rows.asReversed()) { row -> Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                val mine = screen != "محادثة" || row.optInt("sender_id") == profile.optInt("id")
                                Surface(shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = if (mine) 4.dp else 18.dp, bottomEnd = if (mine) 18.dp else 4.dp), color = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface, modifier = Modifier.align(if (mine) Alignment.Start else Alignment.End).widthIn(max = 300.dp)) { Text(row.optString("body"), Modifier.padding(14.dp)) }
                                if (row.optString("reply").isNotBlank()) Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(18.dp), modifier = Modifier.align(Alignment.End).widthIn(max = 300.dp)) { Text(row.optString("reply"), Modifier.padding(14.dp)) }
                            } }
                            item { FormColumn {
                                Field(message, { message = it }, "اكتب رسالتك", lines = 4)
                                ReferencePrimary(uiText(com.example.R.string.ui_send), !submitting && message.isNotBlank()) { perform {
                                    api.request(if (screen == "محادثة") "/api/messages/$peerId" else "/api/support", "POST", JSONObject().put("body", message))
                                    message = ""; revision++
                                } }
                            } }
                        }
                        "حسابي", "صفحة المذيعة" -> {
                            val own = screen == "حسابي"
                            val person = if (own) profile else creator
                            if (own && page == "حسابي" && reelProfileReturn != null) item(key = "back_to_reel") {
                                TextButton(onClick = { back() }) { Text(uiText(com.example.R.string.ui_reels_return)) }
                            }
                            item { ProfileHero(person, own, { if (own) open("الإعدادات") else back() }, { if (own) editProfile() else startChat(person.optInt("id"), person.publicAccountName()) }, {
                                if (own) open("إطاراتي") else perform {
                                    creator = api.request("/api/creators/${person.optInt("id")}/follow", "POST", JSONObject().put("enabled", !person.optBoolean("following")&&!person.optBoolean("follow_pending")))
                                    creators = creators.map { if (it.optInt("id") == creator.optInt("id")) creator else it }
                                }
                            }, onBlock = if (own) null else ({ showBlockConfirmation = true }),
                                onReport = if (own) null else ({ showReportConfirmation = true }),
                                followEnabled = !submitting && person.optInt("id")>0 && person.has("following"),
                                onPeople={kind->peopleTarget=person.optInt("id") to kind}) }
                            if (own) item { Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) { WalletSummary(if(walletAccountId == profile.optInt("id") && wallet.has("available_cents")) wallet.optLong("available_cents") else null, walletLoading, walletError, { buyCredits() }, { open("المحفظة") }, { revision++ }) } }
                            item { Box(Modifier.padding(horizontal = 20.dp)) { ReferenceCard {
                                ReferenceRow(Icons.Rounded.ChatBubbleOutline, if (own) "سعر التحدث معي" else "سعر المحادثة", if (person.optInt("chat_price_cents") == 0) "محادثة مجانية" else "${usd(person.optLong("chat_price_cents"))} · تتطلب التحقق من الدفع") { if (own) editProfile() else startChat(person.optInt("id"), person.publicAccountName()) }
                            } } }
                            if (own) item(key = "profile_shortcuts") {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(uiText(com.example.R.string.ui_quick_access), style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        RelaxiaProfileShortcut("حجوزاتي", "الطلبات والمواعيد",
                                            Icons.Rounded.ShoppingBag, Modifier.weight(1f)) { open("الحجوزات") }
                                        RelaxiaProfileShortcut("البث", "الغرف المباشرة",
                                            Icons.Rounded.Sensors, Modifier.weight(1f)) { open("البث المباشر") }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        RelaxiaProfileShortcut("الريلز المحفوظة", "مقاطع محفوظة",
                                            Icons.Rounded.BookmarkBorder, Modifier.weight(1f)) {
                                            savedReels = true; page = ""; tab = 1; revision++
                                        }
                                        RelaxiaProfileShortcut("إطاراتي", "مظهر حسابك",
                                            Icons.Rounded.WorkspacePremium, Modifier.weight(1f)) { open("إطاراتي") }
                                    }
                                }
                            }
                            if (own) item(key = "profile_management") {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(uiText(com.example.R.string.ui_account_management), style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold)
                                    ReferenceCard {
                                        Column(Modifier.padding(8.dp).animateContentSize()) {
                                            if (profile.optBoolean("is_admin")) ReferenceRow(
                                                Icons.Rounded.Settings, "لوحة الإدارة") { open("لوحة الإدارة") }
                                            ReferenceRow(Icons.Rounded.Notifications, uiText(com.example.R.string.ui_notifications_appeals)) { open("التنبيهات") }
                                            ReferenceRow(Icons.Rounded.Lock, uiText(com.example.R.string.ui_account_security)) {
                                                securityDialog = true
                                            }
                                            ReferenceRow(Icons.Rounded.Insights, uiText(com.example.R.string.ui_content_stats)) {
                                                perform { insights = api.request("/api/creator/insights") }
                                            }
                                            ReferenceRow(
                                                if (moreAccountActions) Icons.Rounded.ExpandLess
                                                else Icons.Rounded.ExpandMore,
                                                if (moreAccountActions) "إخفاء الخيارات" else "المزيد من الخيارات"
                                            ) { moreAccountActions = !moreAccountActions }
                                            AnimatedVisibility(visible = moreAccountActions) {
                                                Column {
                                                    ReferenceRow(Icons.Rounded.ShoppingBag, uiText(com.example.R.string.ui_my_activity),
                                                        "الحجوزات والبث وسجل العمليات") { open("نشاطي") }
                                                    ReferenceRow(Icons.Rounded.Notifications, uiText(com.example.R.string.ui_phone_notification_settings)) {
                                                        context.startActivity(
                                                            Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                                                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,
                                                                    context.packageName)
                                                        )
                                                    }
                                                    ReferenceRow(Icons.Rounded.Settings, uiText(com.example.R.string.ui_settings_help)) { open("الإعدادات") }
                                                    Text(uiText(com.example.R.string.ui_version_prefix) + com.example.BuildConfig.VERSION_NAME,
                                                        Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            item {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(uiText(com.example.R.string.ui_content_likes),
                                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                    if (own) TextButton(onClick = { showCreationSheet = true }) {
                                        Icon(Icons.Rounded.Add, null)
                                        Spacer(Modifier.width(6.dp))
                                        Text(uiText(com.example.R.string.ui_create))
                                    }
                                }
                            }
                            if(creatorContent.isEmpty()&&!loading)item{
                                ReferenceEmpty(Icons.Rounded.Storefront, uiText(com.example.R.string.ui_no_published_content),"ستظهر الصور والريلز والخدمات هنا.")
                            }
                            items(creatorContent.filter { it.positiveServerId("id") != null }.distinctBy { it.optString("kind") to it.positiveServerId("id") },key={it.optString("kind")+":"+it.optInt("id")}){content->
                                Column(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=5.dp)){
                                    CreatorContentCard(
                                        api=api,item=content,mine=own,
                                        onChanged={updated->
                                            creatorContent=creatorContent.map{
                                                if(it.optString("kind")==updated.optString("kind")
                                                    &&it.optInt("id")==updated.optInt("id"))updated else it
                                            }
                                            revision++
                                        },
                                        onDeleted={
                                            creatorContent=creatorContent.filterNot{
                                                it.optString("kind")==content.optString("kind")
                                                    &&it.optInt("id")==content.optInt("id")
                                            }
                                            revision++
                                        },
                                        onPlayReel = { id -> enterReels(id.toString()) },
                                        onOpenService={offer->showService(offer)}
                                    )
                                    if(content.optBoolean("comments_allowed",true))PublicationComments(api,content.optString("kind"),content.optInt("id"))
                                }
                            }


                        }
                        "تعديل الملف" -> item { FormColumn {
                            var advanced by rememberSaveable { mutableStateOf(false) }
                            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                ReferenceAvatar(displayName, profile.optInt("selected_frame"), 142, avatarUrl)
                                Button(
                                    onClick = {
                                        avatarPickerOwner=profile.optInt("id");avatarPickerSession=api.token
                                        if(avatarScopeCurrent(avatarPickerOwner,avatarPickerSession)) avatarPicker.launch("image/*")
                                    },
                                    enabled = !submitting,
                                    shape = RoundedCornerShape(24.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                                ) { Icon(Icons.Rounded.CameraAlt, null); Spacer(Modifier.width(8.dp)); Text(uiText(com.example.R.string.ui_change_avatar)) }
                                if (avatarUrl.isNotBlank()) TextButton(
                                    onClick = { confirmAvatarDeletion=true }, enabled = !submitting
                                ) { Text(uiText(com.example.R.string.ui_remove_avatar)) }
                                avatarCandidate?.let { candidate -> LocalAvatarReviewDialog(candidate, onCancel={avatarCandidate=null},onConfirm={applyAvatar(candidate)}) }
                                if(confirmAvatarDeletion)ProfilePhotoDecisionDialog(deleting=true,ready=true,
                                    onCancel={confirmAvatarDeletion=false},onConfirm={
                                        val owner=profile.optInt("id");val session=api.token
                                        confirmAvatarDeletion=false
                                        if(avatarScopeCurrent(owner,session))perform{
                                            val updated=api.request("/api/me","PATCH",JSONObject().put("avatar_url",""))
                                            if(avatarScopeCurrent(owner,session)&&updated.positiveServerId("id")==owner){
                                                profile=updated;avatarUrl=updated.optString("avatar_url");notice="تم حذف صورة الملف."
                                            }
                                        }
                                    })
                                if (submitting) LuxuryLoadingStatus(uiText(com.example.R.string.ui_loading))
                            }
                            Field(displayName, { displayName = it.take(100) }, "الاسم الظاهر")
                            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant) {
                                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Rounded.Badge, null)
                                    Column { Text("رقم الحساب: ${profile.optString("public_id", "—")}",
                                        fontWeight = FontWeight.SemiBold)
                                        Text(uiText(com.example.R.string.ui_profile_number), fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            GenderChoice(profileGender, { profileGender = it })
                            Field(bio, { bio = it.take(150) }, uiText(com.example.R.string.ui_bio_fmt, bio.length), lines = 3)
                            TextButton(onClick = { advanced = !advanced }) {
                                Icon(if (advanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                                Spacer(Modifier.width(6.dp))
                                Text(uiText(com.example.R.string.ui_profile_advanced))
                            }
                            if (advanced) {
                                Field(profileEmail, { profileEmail = it }, "البريد الإلكتروني لتسجيل الدخول")
                                if(profileEmail.trim()!=profile.optString("email"))OutlinedTextField(emailPassword,{emailPassword=it},label={Text(uiText(com.example.R.string.ui_confirm_email_password))},visualTransformation=PasswordVisualTransformation())
                                if (profile.optBoolean("publishing_allowed"))
                                    Field(chatPrice, { chatPrice = it }, "رسوم المحادثة بالكوينز · 0 للمجانية", numeric = true)
                            }
                            ReferencePrimary(uiText(com.example.R.string.ui_profile_save), !submitting) { perform {
                                val body = JSONObject().put("bio", bio.trim()).put("avatar_url", avatarUrl)
                                if (displayName.isNotBlank()) body.put("display_name", displayName.trim())
                                if (profileGender.isNotBlank()) body.put("gender", profileGender)
                                if (advanced) {
                                    body.put("email", profileEmail.trim()).put("current_password",emailPassword)
                                    if (profile.optBoolean("publishing_allowed")) body.put("chat_price_cents", chatPrice.trim().toInt().also { require(it >= 0) })
                                }
                                profile = api.request("/api/me", "PATCH", body)
                                emailPassword="";page = ""; tab = 4; notice = "تم حفظ التعديلات."
                            } }
                        } }
                        "إطاراتي" -> item {
                            val frameArray = profile.optJSONArray("owned_frames")
                            val owned = if (frameArray == null) setOf(0)
                                else (0 until frameArray.length()).map { frameArray.optInt(it) }.toSet()
                            RelaxiaFramePicker(profile.optInt("selected_frame"),
                                profile.publicAccountName(), profile.optString("avatar_url"),
                                profile.optInt("level"), owned) { frame -> perform {
                                profile = api.request("/api/me", "PATCH", JSONObject().put("selected_frame", frame))
                                notice = "تم تجهيز الإطار."
                            } }
                        }
                        "نشاطي" -> item { FormColumn {
                            ReferenceRow(Icons.Rounded.Sensors, uiText(com.example.R.string.ui_live_stream)){open("البث المباشر")}
                            ReferenceRow(Icons.Rounded.ShoppingBag, uiText(com.example.R.string.ui_my_bookings)){open("الحجوزات")}
                            ReferenceRow(Icons.Rounded.ReceiptLong, uiText(com.example.R.string.ui_transactions)){open("سجل العمليات")}
                            ReferenceRow(Icons.Rounded.BookmarkBorder, uiText(com.example.R.string.ui_saved)){open("المحفوظات")}
                            ReferenceRow(Icons.Rounded.Casino, uiText(com.example.R.string.ui_wheel_name)){open("يا نصيب")}
                        } }
                        "الإعدادات" -> item { FormColumn {
                            RelaxiaLanguageSelector { changeLanguage(it) }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(uiText(R.string.ui_dark_mode), Modifier.weight(1f)); Switch(dark, { dark = it; prefs.edit().putBoolean("dark", it).apply() }) }
                            ReferenceRow(Icons.Rounded.SupportAgent,uiText(R.string.ui_support)){message="";open("الدعم وخدمة العملاء")}
                            ReferenceRow(Icons.Rounded.Block,uiText(R.string.ui_blocked)){open("الحسابات المحظورة")}
                            ReferenceRow(Icons.Rounded.Info,uiText(R.string.ui_about)){open("من نحن")}
                            OfficialWebsiteRow()
                            ReferenceRow(Icons.Rounded.PersonOutline, uiText(R.string.ui_edit_profile)) { editProfile() }
                            ReferenceRow(Icons.Rounded.Shield, uiText(R.string.ui_privacy)) { open("سياسة الخصوصية") }
                            ReferenceRow(Icons.Rounded.Flag, uiText(R.string.ui_report)) { open("إرسال بلاغ") }
                            ReferenceRow(Icons.Rounded.Logout, uiText(R.string.ui_logout)) { perform { api.request("/api/logout", "POST", JSONObject().put("push_token",context.getSharedPreferences("relaxia_push",0).getString("token",""))); signedIn = false; reelProfileReturn = null; reelResumeId = 0; reelResumeMs = 0L; services = emptyList(); creators = emptyList(); rows = emptyList(); profile = JSONObject(); page = "" } }
                        } }
                        "من نحن", "سياسة الخصوصية" -> item { FormColumn {
                            if (screen == "من نحن") {
                                Text("Relaxia", style = MaterialTheme.typography.headlineLarge)
                                Text(uiText(R.string.privacy_about_description),style=MaterialTheme.typography.bodyLarge)
                                OfficialWebsiteRow()
                            } else {
                                val permissionError = uiText(R.string.privacy_permissions_unavailable)
                                RelaxiaPrivacyPanel(
                                    adsChoice = exoConsent,
                                    onStopSessionAds = { exoConsent=false },
                                    onBlocked = { open("الحسابات المحظورة") },
                                    onAccount = { securityDialog=true },
                                    onReport = { reportKind="reel"; reportId=""; reason=""; open("إرسال بلاغ") },
                                    onSupport = { message=""; open("الدعم وخدمة العملاء") },
                                    onPermissions = {
                                        runCatching {
                                            context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.parse("package:"+context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        }.onFailure { notice = permissionError }
                                    }
                                )
                            }
                        } }
                        "الحجوزات" -> {
                            if (rows.isEmpty() && !loading && contentError.isBlank()) item { ReferenceEmpty(Icons.Rounded.ShoppingBag, uiText(com.example.R.string.ui_no_booking), uiText(com.example.R.string.ui_empty_booking_detail)); Box(Modifier.padding(horizontal = 24.dp)) { ReferencePrimary(uiText(com.example.R.string.ui_explore_services)) { tab = 2; back() } } }
                            items(rows) { row -> Box(Modifier.padding(horizontal = 18.dp)) { ReferenceCard { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(row.optString("service__title", "حجز #${row.optString("id").take(8)}"), style = MaterialTheme.typography.titleMedium)
                                Text(usd(row.optLong("price_cents")), fontWeight = FontWeight.Bold)
                                Text(if (row.optString("status") == "awaiting_payment") uiText(com.example.R.string.ui_booking_await_payment) else row.optString("status"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } } } }
                        }

                        "المحفظة" -> {
                            item { FormColumn {
                                val ownWallet = walletAccountId == withdrawalAccountId && withdrawalAccountId > 0
                                val withdrawable = walletWithdrawableCoins(wallet)
                                val balanceReady = ownWallet && !walletLoading && walletError.isBlank() && withdrawable!=null
                                val walletValuesReady=ownWallet && !walletLoading && walletError.isBlank()
                                RoyalWalletBalanceCard(
                                    available=if(walletValuesReady)wallet.optLong("available_cents",-1).takeIf{it>=0}else null,
                                    reserved=if(walletValuesReady)wallet.optLong("reserved_cents",-1).takeIf{it>=0}else null,
                                    promotional=if(walletValuesReady)wallet.optLong("promotional_points",-1).takeIf{it>=0}else null,
                                    loading=walletLoading
                                )
                                WithdrawalForm(
                                    withdrawable = if (balanceReady) withdrawable else null,
                                    balanceReady = balanceReady,
                                    eligible = balanceReady && walletWithdrawalEligible(wallet, profile.optBoolean("publishing_allowed")),
                                    amount = withdrawalAmount,
                                    onAmountChange = { withdrawalAmount = it; requestKey = UUID.randomUUID().toString() },
                                    network = withdrawalNetwork,
                                    onNetworkChange = { next ->
                                        if (next != withdrawalNetwork) {
                                            withdrawalNetwork = next; destination = ""; requestKey = UUID.randomUUID().toString()
                                        }
                                    },
                                    address = destination,
                                    onAddressChange = { destination = it.trim(); requestKey = UUID.randomUUID().toString() },
                                    busy = submitting || walletLoading,
                                    retryBalance = { revision++ }
                                ) { draft -> perform {
                                    val result = api.request("/api/withdrawals", "POST",
                                        JSONObject().put("amount_cents", draft.cents)
                                            .put("destination", draft.address)
                                            .put("network", draft.network)
                                            .put("request_key", requestKey))
                                    withdrawalAmount = ""; destination = ""; requestKey = UUID.randomUUID().toString()
                                    revision++
                                    notice = if (result.optString("status") == "pending")
                                        "سُجّل الطلب للمراجعة. لم تُرسل الأموال بعد."
                                    else withdrawalStatusLabel(result.optString("status"))
                                } }
                            } }
                            item { Text(uiText(com.example.R.string.ui_withdrawals), Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
                            if (withdrawalHistory.isEmpty()) item {
                                Box(Modifier.padding(horizontal = 20.dp)) {
                                    Text(when {
                                        contentError.isNotBlank() -> "تعذّر تحديث طلبات السحب."
                                        !withdrawalHistoryLoaded || loading -> "جارٍ تحميل الطلبات…"
                                        else -> "لا توجد طلبات سحب."
                                    }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            items(withdrawalHistory, key = { "withdrawal-" + it.optString("id") }) { row ->
                                Box(Modifier.padding(horizontal = 18.dp)) { WithdrawalHistoryCard(row) }
                            }
                            item { FormColumn {
                                ReferencePrimary(uiText(com.example.R.string.ui_add_balance), !submitting) { buyCredits() }
                                RewardedPromoSection(api, profile.optInt("id"))
                                ReferenceRow(Icons.Rounded.ReceiptLong, uiText(com.example.R.string.ui_transaction_history)) { open("سجل العمليات") }
                                Text(uiText(com.example.R.string.ui_recent_transactions), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                if (recentTransactionsError)
                                    Text(uiText(com.example.R.string.ui_transactions_error), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                else if (recentTransactions.isEmpty() && !loading)
                                    Text(uiText(com.example.R.string.ui_no_transactions), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } }
                            items(recentTransactions) { row ->
                                Box(Modifier.padding(horizontal = 18.dp)) { ReferenceCard {
                                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Column(Modifier.weight(1f)) {
                                            Text(when(row.optString("kind")) {
                                                "withdrawal" -> "سحب USDT"
                                                "topup" -> "إيداع رصيد"
                                                else -> "حركة مالية"
                                            }, fontWeight = FontWeight.SemiBold)
                                            val status = row.optString("status")
                                            Text(if (row.optString("kind") == "withdrawal") withdrawalStatusLabel(status) else operationLabel(status),
                                                style = MaterialTheme.typography.bodySmall)
                                        }
                                        if (row.has("amount_cents") && !row.isNull("amount_cents"))
                                            Text(usd(row.optLong("amount_cents")), fontWeight = FontWeight.Bold)
                                    }
                                } }
                            }
                        }
                        "الإشعارات" -> {
                            item(key="follow_requests_entry") {
                                OutlinedCard(onClick={peopleTarget=profile.optInt("id") to "requests"},
                                    modifier=Modifier.fillMaxWidth().padding(horizontal=18.dp),
                                    shape=MaterialTheme.shapes.large) {
                                    Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,
                                        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                        Icon(Icons.Rounded.PersonAdd,null,tint=MaterialTheme.colorScheme.primary)
                                        Column(Modifier.weight(1f)) {
                                            Text(uiText(com.example.R.string.ui_follow_requests),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                                            Text(uiText(com.example.R.string.ui_follow_requests_desc),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Icon(Icons.Rounded.ChevronLeft, uiText(com.example.R.string.ui_open_requests))
                                    }
                                }
                            }
                            if(notificationRows.isEmpty() && notificationLoaded && !loading && contentError.isBlank()) item {
                                ReferenceEmpty(Icons.Rounded.NotificationsNone, uiText(com.example.R.string.ui_no_notification),
                                    "ستظهر هنا إشعاراتك ودعوات البث.")
                            }
                            items(notificationRows,key={it.notificationRowId() ?: 0L}) { row -> Box(Modifier.padding(horizontal = 18.dp)) {
                                ReferenceCard { Column(Modifier.padding(RelaxiaLayout.rowInset),verticalArrangement=Arrangement.spacedBy(RelaxiaLayout.tightGap)) {
                                    val target = row.optString("reference")
                                    val actor = row.optJSONObject("actor")?.takeIf {
                                        row.optString("kind")=="follow" && it.optInt("user_id")>0 &&
                                            it.optInt("user_id").toString()==target
                                    }
                                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                                        horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                        if(actor!=null)ReferenceAvatar(actor.publicAccountName("name"),actor.optInt("selected_frame"),46,actor.optString("avatar_url"))
                                        Column(Modifier.weight(1f)){
                                            Text(row.optString("title"),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                                            Text(actor?.publicAccountName("name") ?: if (row.optString("kind") == "follow") publicAccountName(row.optString("body")) else row.optString("body"),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                            notificationTimestampLabel(row).takeIf{it.isNotBlank()}?.let{Text(it,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                                        }
                                        if(row.has("read_at")&&row.isNull("read_at"))Surface(shape=MaterialTheme.shapes.small,color=MaterialTheme.colorScheme.primaryContainer,contentColor=MaterialTheme.colorScheme.onPrimaryContainer){
                                            Text(uiText(com.example.R.string.ui_new),Modifier.padding(horizontal=8.dp,vertical=3.dp),style=MaterialTheme.typography.labelSmall,fontWeight=FontWeight.Bold)
                                        }
                                    }
                                    when (row.optString("kind")) {
                                        "follow_request" -> TextButton(onClick={peopleTarget=profile.optInt("id") to "requests"}) { Text(uiText(com.example.R.string.ui_review_request)) }
                                        "follow_accepted" -> target.toIntOrNull()?.let { id -> TextButton(onClick={showCreator(id)}) { Text(uiText(com.example.R.string.ui_view_profile)) } }
                                        "follow" -> if(actor!=null){
                                            val id=actor.optInt("user_id")
                                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                                TextButton(onClick={showCreator(id)},enabled=!submitting,modifier=Modifier.weight(1f)){Text(uiText(com.example.R.string.ui_view_profile))}
                                                if(actor.has("following")&&id!=profile.optInt("id"))OutlinedButton(
                                                    onClick={perform {
                                                        val ownerId=profile.optInt("id");val session=api.token
                                                        if(!notificationScopeCurrent(ownerId,session,true))return@perform
                                                        val updated=api.request("/api/creators/$id/follow","POST",JSONObject().put("enabled",!actor.optBoolean("following")))
                                                        if(notificationScopeCurrent(ownerId,session,true)&&updated.opt("following") is Boolean)notificationRows=notificationRows.map{current->
                                                            if(current.optJSONObject("actor")?.optInt("user_id")==id)
                                                                JSONObject(current.toString()).put("actor",JSONObject(current.getJSONObject("actor").toString())
                                                                    .put("following",updated.optBoolean("following"))) else current
                                                        }
                                                    }},enabled=!submitting){
                                                    Text(if(actor.optBoolean("following"))uiText(com.example.R.string.ui_following)else uiText(com.example.R.string.ui_follow))
                                                }
                                            }
                                        }
                                        "live_invite", "live_gift" -> TextButton(onClick = {
                                            selectedHomeRoomId = target
                                            open("البث المباشر")
                                        }) { Text(uiText(com.example.R.string.ui_view_stream)) }
                                        "published" -> if (target.startsWith("reel:")) {
                                            target.substringAfter(':').toIntOrNull()?.let { id ->
                                                TextButton(onClick = { directReel = id.toString(); page = ""; tab = 1; revision++ }) { Text(uiText(com.example.R.string.ui_view_reel)) }
                                            }
                                        } else if (target.startsWith("photo:") || target.startsWith("service:")) {
                                            TextButton(onClick = { open("حسابي") }) { Text(uiText(com.example.R.string.ui_view_my_posts)) }
                                        }
                                    }
                                    if (row.has("read_at")&&row.isNull("read_at")) TextButton(enabled=!loading&&!submitting,onClick = { perform {
                                        val ownerId=profile.optInt("id")
                                        val session=api.token ?: return@perform
                                        val rowId=row.notificationRowId() ?: return@perform
                                        if(!notificationScopeCurrent(ownerId,session,true))return@perform
                                        noticeReadEpoch++
                                        try{
                                            val ack=api.request("/api/notifications","POST",
                                                JSONObject().put("ids",org.json.JSONArray().put(rowId)))
                                            if(!notificationScopeCurrent(ownerId,session,true))return@perform
                                            val serverCount=ack.notificationUnreadCount()
                                            if(!notificationReadAcknowledged(ack,1)||serverCount==null)throw IllegalStateException("notification_read_unacknowledged")
                                            notificationRows=notificationRows.map{current->if(current.notificationRowId()==rowId)
                                                JSONObject(current.toString()).put("read_at",java.time.Instant.now().toString())else current}
                                            unreadNotifications=serverCount
                                        }finally{noticeReadEpoch++}
                                    } }) { Text(uiText(com.example.R.string.ui_mark_read)) }
                                } }
                            } }
                            if (noticeCursor.isNotEmpty()) item {
                                TextButton(enabled = !loading && requestedNoticeCursor.isEmpty(), onClick = { requestedNoticeCursor = noticeCursor }) {
                                    Text(if (requestedNoticeCursor.isEmpty()) uiText(com.example.R.string.ui_older_notifications) else "جارٍ التحميل…")
                                }
                            }
                        }
                        "إرسال بلاغ" -> item { FormColumn {
                            ReportKindSelector(reportKind) { reportKind = it }
                            Field(reportId, { reportId = it.filter(Char::isDigit) }, "رقم العنصر", numeric = true)
                            Field(reason, { reason = it }, "سبب البلاغ", lines = 4)
                            ReferencePrimary(uiText(com.example.R.string.ui_send_report), !submitting && reportId.toIntOrNull() != null) { perform {
                                api.request("/api/reports", "POST", JSONObject().put("target_type", reportKind).put("target_id", reportId.toInt()).put("reason", reason)); reason = ""; notice = "وصل البلاغ إلى الإدارة."
                            } }
                        } }
                        "ريلز" -> if (!loading && contentError.isBlank()) item { ReferenceEmpty(Icons.Rounded.SmartDisplay, uiText(com.example.R.string.ui_reels_watch_moments), "الريلز المنشورة ستظهر هنا فور رفعها.") }
                    }
                        if(screen in listOf("تصفح","العرض","دردشة") && (if(screen=="دردشة")nextConversations.takeIf{conversationRowsOwner>0&&conversationRowsOwner==profile.optInt("id")&&conversationRowsInbox==conversationInbox}.orEmpty() else nextServices).isNotBlank())item(key="more-content"){
                        TextButton(enabled=!pagingBusy,onClick={scope.launch{
                            pagingBusy=true
                            try{
                                if(screen=="دردشة"){
                                    val owner=profile.optInt("id");val session=api.token
                                    val cursor=nextConversations;val inboxMode=conversationInbox
                                    if(session==null||owner<=0||conversationRowsOwner!=owner||conversationRowsInbox!=inboxMode)return@launch
                                    val result=api.request("/api/conversations?inbox=$inboxMode&before=$cursor")
                                    if(api.token!=session||profile.optInt("id")!=owner||loadedRowsScreen!="دردشة"||conversationRowsOwner!=owner||conversationInbox!=inboxMode||conversationRowsInbox!=inboxMode)return@launch
                                    val count=strictNonnegativeCount(result.opt("requests_unread"))
                                    if(result.has("requests_unread")&&count==null)throw IllegalStateException("invalid_conversation_response")
                                    if(count!=null)requestsUnread=count
                                    rows=(rows+result.rows()).distinctBy{it.optInt("id")}
                                    nextConversations=result.optString("next_cursor").takeUnless{it=="null"}.orEmpty()
                                }
                                else{val result=api.request("/api/services?before=$nextServices&q="+java.net.URLEncoder.encode(query,"UTF-8")+(if(screen=="تصفح" && followingOnly)"&following=1"else ""));services=(services+result.rows()).distinctBy{it.optInt("id")};nextServices=result.optString("next_cursor").takeUnless{it=="null"}.orEmpty()}
                            }catch(e:Exception){contentError="تعذّر تحميل المزيد."}finally{pagingBusy=false}
                        }}){Text(if(pagingBusy)"تحميل…"else"تحميل المزيد")}
                    }
                }
            }
        }
        }
        if (showCreationSheet) {
            ModalBottomSheet(
                onDismissRequest = { showCreationSheet = false },
                containerColor = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
                dragHandle = { BottomSheetDefaults.DragHandle() }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding().verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(uiText(com.example.R.string.ui_new_content),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(uiText(com.example.R.string.ui_choose_content),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        onClick = {
                            showCreationSheet = false
                            open("نشر ريلز")
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF194C9F).copy(alpha = 0.15f),
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.SmartDisplay, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(uiText(com.example.R.string.ui_publish_reel), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                Text(uiText(com.example.R.string.ui_share_short_video), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                            }
                            Icon(Icons.Rounded.ArrowBack, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        }
                    }
                    Surface(
                        onClick = {
                            showCreationSheet = false
                            open("إضافة عرض")
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFFD7AD72).copy(alpha = 0.18f),
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Storefront, null, tint = Color(0xFFD7AD72), modifier = Modifier.size(22.dp))
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(uiText(com.example.R.string.ui_sell), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                Text(uiText(com.example.R.string.ui_new_offer_detail), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                            }
                            Icon(Icons.Rounded.ArrowBack, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        }
                    }
                    Surface(
                        onClick = {
                            showCreationSheet = false
                            open("البث المباشر")
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFFE53935).copy(alpha = 0.15f),
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Sensors, null, tint = Color(0xFFE53935), modifier = Modifier.size(22.dp))
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(uiText(com.example.R.string.ui_start_broadcast), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                Text(uiText(com.example.R.string.ui_start_live_detail), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                            }
                            Icon(Icons.Rounded.ArrowBack, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
    }
}

@Composable
private fun FormColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal=RelaxiaLayout.pageInset,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(RelaxiaLayout.gap),content=content)
}
@Composable
internal fun Field(value: String, change: (String) -> Unit, label: String, lines: Int = 1, numeric: Boolean = false) {
    OutlinedTextField(value, change, label = { Text(profileUiLabel(label)) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(RelaxiaLayout.fieldRadius), minLines = lines, maxLines = if (lines == 1) 1 else 6, keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text), colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow, focusedContainerColor = MaterialTheme.colorScheme.surface, unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant, focusedBorderColor = MaterialTheme.colorScheme.primary))
}
@Composable
private fun SearchField(value: String, change: (String) -> Unit, hint: String) {
    OutlinedTextField(value, change, placeholder = { Text(hint, style = MaterialTheme.typography.bodyMedium) }, leadingIcon = { Icon(Icons.Rounded.Search, null) }, modifier = Modifier.fillMaxWidth().padding(horizontal=RelaxiaLayout.pageInset),singleLine=true,shape=RoundedCornerShape(RelaxiaLayout.fieldRadius),colors=OutlinedTextFieldDefaults.colors(unfocusedContainerColor=MaterialTheme.colorScheme.surfaceContainerLow,focusedContainerColor=MaterialTheme.colorScheme.surface,unfocusedBorderColor=MaterialTheme.colorScheme.outlineVariant))
}
@Composable
private fun Story(name: String, frame: Int, imageUrl: String = "", click: () -> Unit) {
    Column(Modifier.width(68.dp).clickable(onClick = click).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ReferenceAvatar(name, frame, 56, imageUrl)
        Text(name.substringBefore(' '), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
    }
}
@Composable
private fun FeedCard(service: JSONObject, owner: () -> Unit, details: () -> Unit, react: (String) -> Unit, chat: () -> Unit) {
    Box(Modifier.padding(horizontal = 16.dp)) { ReferenceCard {
        Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=12.dp).clickable(onClick = owner), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ReferenceAvatar(service.publicAccountName("owner_name"), service.optInt("owner_frame"), 44, service.optString("owner_avatar_url"))
            Column(Modifier.weight(1f)) { Text(service.publicAccountName("owner_name"), fontWeight = FontWeight.SemiBold); Text(service.optString("category", "خدمة"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            IconButton(onClick = { react("save") }) { Icon(if (service.optBoolean("saved")) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, "حفظ العرض") }
        }
        ReferenceImage(service.optString("image_url"), Modifier.fillMaxWidth().aspectRatio(1.55f).clip(RoundedCornerShape(15.dp)).clickable(onClick = details))
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { react("like") }) { Icon(if (service.optBoolean("liked")) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "إعجاب", tint = if (service.optBoolean("liked")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) }
            Text(service.optInt("like_count").toString(), fontSize = 12.sp)
            IconButton(onClick = chat) { Icon(Icons.Rounded.ChatBubbleOutline, uiText(com.example.R.string.ui_chat_owner)) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = details) { Text(uiText(com.example.R.string.ui_details)) }
        }
        Text(service.optString("title"), Modifier.padding(horizontal = 14.dp), fontWeight = FontWeight.SemiBold)
        Text(service.optString("description"), Modifier.padding(start = 14.dp, end = 14.dp, bottom = 16.dp, top = 7.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } }
}
@Composable
private fun OfferCard(service: JSONObject, click: () -> Unit) {
    ReferenceCard(onClick = click) {
        ReferenceImage(service.optString("image_url"), Modifier.fillMaxWidth().aspectRatio(1.65f))
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(service.optString("category", "خدمة"), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(service.optString("title"), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(usd(service.optLong("price_cents")), fontSize = 17.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
internal fun ProfileHero(
    person: JSONObject, own: Boolean,
    settings: () -> Unit, editOrChat: () -> Unit, frameOrFollow: () -> Unit,
    onBlock: (() -> Unit)? = null, onReport: (() -> Unit)? = null,
    followEnabled:Boolean = true,
    onPeople: ((String)->Unit)? = null
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val name = person.publicAccountName()
    val publicId = person.optString("public_id").ifBlank { "—" }
    var showActions by remember(person.optInt("id")) { mutableStateOf(false) }
    var bioExpanded by rememberSaveable(person.optInt("id")) { mutableStateOf(false) }

    Column(
        Modifier.fillMaxWidth()
            .background(colors.surface, RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (!own) IconButton(onClick = settings) { Icon(if (relaxiaLayoutDirection(LocalRelaxiaLanguage.current)==androidx.compose.ui.unit.LayoutDirection.Rtl) Icons.Rounded.ArrowForward else Icons.Rounded.ArrowBack, uiText(R.string.ui_back)) }
            Text(
                uiText(if (own) R.string.ui_profile else R.string.ui_user_account),
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            if (own) IconButton(onClick = settings) { Icon(Icons.Rounded.Settings, uiText(R.string.ui_settings)) }
            else if (onBlock != null && onReport != null) Box {
                IconButton(onClick = { showActions = true }) { Icon(Icons.Rounded.MoreVert, uiText(com.example.R.string.ui_account_options)) }
                DropdownMenu(expanded = showActions, onDismissRequest = { showActions = false }) {
                    DropdownMenuItem(text = { Text(uiText(com.example.R.string.ui_block_account)) },
                        onClick = { showActions = false; onBlock() })
                    DropdownMenuItem(text = { Text(uiText(com.example.R.string.ui_report_short)) },
                        onClick = { showActions = false; onReport() })
                }
            }
        }
        Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            ReferenceAvatar(name, person.optInt("selected_frame"), 84, person.optString("avatar_url"))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                val genderMark = when (person.optString("gender")) {
                    "male" -> "♂"; "female" -> "♀"; else -> ""
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (publicId != "—") Surface(
                        onClick = {
                            val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                as android.content.ClipboardManager
                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Relaxia ID", publicId))
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                        color = colors.surfaceContainerLow, shape = MaterialTheme.shapes.extraSmall
                    ) {
                        Row(Modifier.padding(horizontal = 9.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("ID: " + publicId, style = MaterialTheme.typography.labelMedium)
                            Icon(Icons.Rounded.ContentCopy, uiText(com.example.R.string.ui_copy_account_id), Modifier.size(16.dp), tint = colors.primary)
                        }
                    }
                    if (genderMark.isNotBlank()) Text(genderMark, color = colors.primary)
                }
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    person.optInt("level").takeIf { it > 0 }?.let { RelaxiaLevelBadge(it) }
                    val vip = person.optInt("vip_tier")
                    if (vip > 0) Text("VIP " + vip,
                        color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (person.optBoolean("identity_verified")) {
            Text(uiText(com.example.R.string.ui_verified_tick), color = colors.primary, fontSize = 12.sp)
        }
        val bio = person.optString("bio")
        if (bio.isNotBlank()) {
            var bioOverflows by remember(bio) { mutableStateOf(false) }
            Text(bio, color = colors.onSurfaceVariant, maxLines = if (bioExpanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                onTextLayout = { if (!bioExpanded) bioOverflows = it.hasVisualOverflow })
            if (bioOverflows || bioExpanded) TextButton(onClick = { bioExpanded = !bioExpanded }) {
                Text(if (bioExpanded) uiText(com.example.R.string.ui_less) else uiText(com.example.R.string.ui_show_more))
            }
        }
        Surface(
            color = colors.surfaceContainerLow,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 11.dp)) {
                listOf(
                    "الريلز" to "reel_count",
                    "العروض" to "service_count",
                    "المتابعون" to "followers_count",
                    "أتابع" to "following_count"
                ).forEach { (label, field) ->
                    Column(
                        Modifier.weight(1f).then(
                            if(onPeople!=null && field in setOf("followers_count","following_count"))
                                Modifier.clickable { onPeople?.invoke(if(field=="followers_count")"followers" else "following") }
                            else Modifier),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(if (person.has(field)) person.optInt(field).toString() else "—",
                            fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(label, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = editOrChat,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = RoundedCornerShape(18.dp)
            ) {
                Icon(if (own) Icons.Rounded.Edit else Icons.Rounded.ChatBubbleOutline,
                    null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (own) uiText(com.example.R.string.ui_edit_profile_short) else "مراسلة", fontSize = 13.sp, maxLines = 1)
            }
            OutlinedButton(
                onClick = frameOrFollow,
                enabled = own || followEnabled,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = RoundedCornerShape(18.dp)
            ) {
                Icon(if (own) Icons.Rounded.WorkspacePremium else Icons.Rounded.PersonAdd,
                    null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (own) uiText(com.example.R.string.ui_my_frames) else if (person.optBoolean("following"))
                    "تتابعه" else if(person.optBoolean("follow_pending")) "إلغاء الطلب" else "متابعة", fontSize = 13.sp, maxLines = 1)
            }
        }
        if (own && person.has("xp_points")) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(uiText(com.example.R.string.ui_level_progress), color = colors.onSurfaceVariant, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Text(person.optLong("xp_points").toString() + " XP",
                    color = colors.primary, fontSize = 12.sp)
            }
            val nextLevelXp = person.optLong("next_level_xp")
            val startXp = person.optLong("level_start_xp", -1)
            if (startXp >= 0 && nextLevelXp > startXp) {
                LinearProgressIndicator(
                    progress = { ((person.optLong("xp_points") - startXp).toFloat() / (nextLevelXp - startXp).toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(5.dp)
                )
            }
        }
    }
}

@Composable
internal fun ReferenceLogin(register: Boolean, busy: Boolean, notice: String, username: String, password: String, email: String, adultConfirmed: Boolean, onUsername: (String) -> Unit, onPassword: (String) -> Unit, onEmail: (String) -> Unit, onAdultConfirmed: (Boolean) -> Unit, toggle: () -> Unit, submit: () -> Unit, gender:String="", onGender:(String)->Unit={},onForgot:()->Unit={},onLanguageChange:((String)->Unit)?=null) {
    var showPassword by remember { mutableStateOf(false) }
    // The same email/password form serves all users. The server decides role;
    // administrator-only verification happens after successful sign-in.
    val validEmail=android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    val ready=!busy && validEmail && password.isNotBlank() && (!register||(username.trim().length>=2&&password.length>=8&&adultConfirmed&&gender in listOf("male","female")))
    Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
        LazyColumn(Modifier.fillMaxSize().imePadding(),contentPadding=PaddingValues(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(RelaxiaLayout.gap)){
            item{Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart=28.dp,bottomEnd=28.dp))
                .background(Brush.linearGradient(listOf(WisalInk, Color(0xFF213F88))))
                .statusBarsPadding().padding(horizontal=20.dp,vertical=14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Image(painterResource(R.drawable.relaxia_logo),uiText(R.string.ui_logo),Modifier.size(48.dp).clip(RoundedCornerShape(18.dp)));Spacer(Modifier.weight(1f));Text("18+",color=Color.White.copy(alpha=.8f))}
                Text("Relaxia",color=Color.White,fontSize=30.sp,fontWeight=FontWeight.Bold)
                Text(uiText(R.string.ui_tagline),color=Color.White.copy(alpha=.85f),fontSize=16.sp)
            }}
            item{Column(Modifier.fillMaxWidth().padding(horizontal=RelaxiaLayout.pageInset),verticalArrangement=Arrangement.spacedBy(RelaxiaLayout.gap)){
                onLanguageChange?.let { RelaxiaLanguageSelector(it) }
                Text(if(register)uiText(R.string.ui_register_title)else uiText(R.string.ui_login_title),style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold)
                Text(if(register)uiText(R.string.ui_register_desc)else uiText(R.string.ui_login_desc),color=MaterialTheme.colorScheme.onSurfaceVariant)
                if (register) {
                    val completed = listOf(
                        username.trim().length >= 2,
                        validEmail,
                        password.length >= 8,
                        gender in listOf("male", "female"),
                        adultConfirmed
                    ).count { it }
                    LinearProgressIndicator(
                        progress = { completed / 5f },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(16.dp))
                    )
                    Text(uiText(R.string.ui_progress, completed),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if(notice.isNotBlank())ReferenceStatusBanner(notice)
                if(register)OutlinedTextField(username,onUsername,label={Text(uiText(R.string.ui_display_name))},modifier=Modifier.fillMaxWidth(),singleLine=true,shape=RoundedCornerShape(RelaxiaLayout.fieldRadius),enabled=!busy,keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next))
                OutlinedTextField(email,onEmail,label={Text(uiText(R.string.ui_email))},modifier=Modifier.fillMaxWidth(),singleLine=true,shape=RoundedCornerShape(RelaxiaLayout.fieldRadius),enabled=!busy,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Email,imeAction=ImeAction.Next))
                OutlinedTextField(password,onPassword,label={Text(uiText(R.string.ui_password))},visualTransformation=if(showPassword)VisualTransformation.None else PasswordVisualTransformation(),trailingIcon={IconButton({showPassword=!showPassword}){Icon(if(showPassword)Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,if(showPassword)uiText(R.string.ui_hide_password)else uiText(R.string.ui_show_password))}},modifier=Modifier.fillMaxWidth(),singleLine=true,shape=RoundedCornerShape(RelaxiaLayout.fieldRadius),enabled=!busy,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password,imeAction=ImeAction.Done),keyboardActions=KeyboardActions(onDone={if(ready)submit()}))
                if(register){
                    GenderChoice(gender,onGender)
                    Text(uiText(R.string.ui_password_hint),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Checkbox(adultConfirmed,onAdultConfirmed);Text(uiText(R.string.ui_age_confirmation),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)}
                }
                if(busy)LuxuryLoadingStatus(if(register)uiText(R.string.ui_creating_account)else uiText(R.string.ui_signing_in))
                if(!register)TextButton(onClick=onForgot,enabled=!busy){Text(uiText(R.string.ui_forgot))}
                ReferencePrimary(if(register)uiText(R.string.ui_create_account)else uiText(R.string.ui_sign_in),ready){submit()}
                TextButton(toggle,enabled=!busy,modifier=Modifier.align(Alignment.CenterHorizontally)){Text(if(register)uiText(R.string.ui_existing_account)else uiText(R.string.ui_new_account))}
            }}
        }
    }
}

private fun officialWebsiteHost() = relaxiaWebsiteHost(com.example.BuildConfig.RELAXIA_WEBSITE_VERIFIED)

// A closed allowlist, exact path, no query, fragment, port, userinfo or Intent extras.
internal fun externalDepositIntent(raw: String, apiDomainVerified: Boolean = com.example.BuildConfig.RELAXIA_API_DOMAIN_VERIFIED): Intent? {
    val allowed = raw in setOf("https://relaxia.space/deposit/", "https://relaxia-mobile-production.up.railway.app/deposit/") ||
        (apiDomainVerified && raw == "$RelaxiaBrandedApiOrigin/deposit/")
    if (!allowed) return null
    return Intent(Intent.ACTION_VIEW, Uri.parse(raw)).addCategory(Intent.CATEGORY_BROWSABLE)
}

internal fun officialWebsiteIntent(verified: Boolean = com.example.BuildConfig.RELAXIA_WEBSITE_VERIFIED): Intent =
    Intent(Intent.ACTION_VIEW, Uri.Builder().scheme("https").authority(relaxiaWebsiteHost(verified)).build())
        .addCategory(Intent.CATEGORY_BROWSABLE)

@Composable
internal fun OfficialWebsiteRow(onOpen: ((Intent) -> Unit)? = null) {
    val context = LocalContext.current
    ReferenceRow(Icons.Rounded.Language, uiText(R.string.ui_official_website), officialWebsiteHost()) {
        try {
            val intent = officialWebsiteIntent()
            if (onOpen == null) context.startActivity(intent) else onOpen(intent)
        } catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(context, "لا يوجد متصفح متاح لفتح الموقع.", android.widget.Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            android.widget.Toast.makeText(context, "تعذّر فتح الموقع في المتصفح.", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
private fun ReelSponsorCard(campaign: ReelSponsor) {
    val context = LocalContext.current
    val reportLinkFailure = "تعذّر فتح رابط الإعلان."
    Box(
        modifier = Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF162951), Color(0xFF080F22)))
        ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(shape = RoundedCornerShape(20.dp), color = Color(0xFF2751A4)) {
                Text(uiText(com.example.R.string.ui_sponsored), Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = Color.White)
            }
            campaign.image?.let { image ->
                AsyncImage(model = image, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 210.dp).clip(RoundedCornerShape(22.dp)))
            }
            Text(campaign.title, color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (campaign.description.isNotBlank()) {
                Text(campaign.description, color = Color(0xFFD8E4FF), maxLines = 5, overflow = TextOverflow.Ellipsis)
            }
            campaign.landing?.let { landing ->
                Button(onClick = {
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(landing)).addCategory(Intent.CATEGORY_BROWSABLE)
                        context.startActivity(intent)
                    } catch (_: android.content.ActivityNotFoundException) {
                        android.widget.Toast.makeText(context, reportLinkFailure, android.widget.Toast.LENGTH_SHORT).show()
                    } catch (_: SecurityException) {
                        android.widget.Toast.makeText(context, reportLinkFailure, android.widget.Toast.LENGTH_SHORT).show()
                    }
                }) { Text(uiText(com.example.R.string.ui_visit_advertiser)) }
            }
            Text(uiText(com.example.R.string.ui_swipe_continue), color = Color(0xFFD8E4FF), fontSize = 13.sp)
        }
    }
}

private fun formatReelTime(ms: Long): String {
    val seconds = (ms.coerceAtLeast(0L) / 1000)
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReelItemView(
    row: JSONObject,
    active: Boolean,
    onChat: () -> Unit,
    onCreator: (Long) -> Unit,
    initialPositionMs: Long = 0L,
    api: LayaliApi,
    viewerId: Int,
    onHidden: () -> Unit = {},
    onBookingDone: () -> Unit = {},
    onReport: () -> Unit = {},
    onUnlocked: (JSONObject) -> Unit = {}
) {
    val locked = row.optBoolean("locked")
    val sourceUrl = row.optString("video_url")
    val reelId = row.positiveServerId("id")
    val context = LocalContext.current
    var refreshedUrl by remember(reelId, sourceUrl, locked) { mutableStateOf<String?>(null) }
    val url = refreshedUrl ?: sourceUrl
    var isPlaying by remember(url) { mutableStateOf(active) }
    var retryKey by remember(reelId, sourceUrl) { mutableIntStateOf(0) }
    var handledRetry by remember(reelId, sourceUrl) { mutableIntStateOf(0) }
    var refreshing by remember(reelId, sourceUrl) { mutableStateOf(false) }
    var refreshError by remember(reelId, sourceUrl) { mutableStateOf<String?>(null) }
    var retryPositionMs by remember(reelId, sourceUrl) { mutableLongStateOf(initialPositionMs) }
    var playbackError by remember(url, active, locked, retryKey) { mutableStateOf<String?>(null) }
    var buffering by remember(url, active, locked, retryKey) { mutableStateOf(true) }
    var muted by remember(url) { mutableStateOf(false) }
    var durationMs by remember(url) { mutableLongStateOf(0L) }
    var positionMs by remember(url) { mutableLongStateOf(0L) }
    var seekPreview by remember(url, active, retryKey) { mutableStateOf<Float?>(null) }
    var following by remember(row.optInt("owner_id")) { mutableStateOf(row.optBoolean("following")) }
    var followBusy by remember(row.optInt("owner_id")) { mutableStateOf(false) }
    var followError by remember(row.optInt("owner_id")) { mutableStateOf("") }
    LaunchedEffect(row.optInt("owner_id"),row.optBoolean("following")){
        if(!followBusy&&row.has("following"))following=row.optBoolean("following")
    }
    var liked by remember(row.optInt("id")) { mutableStateOf(row.optBoolean("liked")) }
    var likeCount by remember(row.optInt("id")) { mutableIntStateOf(row.optInt("like_count")) }
    var likeBusy by remember(row.optInt("id")) { mutableStateOf(false) }
    var likeError by remember(row.optInt("id")) { mutableStateOf("") }

    val scope = rememberCoroutineScope()
    var bookingDetail by remember(reelId, viewerId) { mutableStateOf<JSONObject?>(null) }
    var bookingBusy by remember(reelId, viewerId) { mutableStateOf(false) }
    var bookingError by remember(reelId, viewerId) { mutableStateOf("") }
    var bookingUnavailable by remember(reelId, viewerId) { mutableStateOf(false) }
    var resumeAfterBooking by remember(reelId, viewerId) { mutableStateOf(false) }
    val currentActive by rememberUpdatedState(active)
    val bookingOffer = reelBookingOffer(row, viewerId).takeUnless { bookingUnavailable }
    LaunchedEffect(active) { if (!active) bookingDetail = null }
    bookingDetail?.let { detail ->
        ModalBottomSheet(onDismissRequest = {
            bookingDetail = null
            if (currentActive) isPlaying = resumeAfterBooking
        }) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .navigationBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(detail.optString("category"), style = MaterialTheme.typography.labelLarge)
                Text(detail.optString("title"), style = MaterialTheme.typography.titleLarge)
                Text(detail.optString("description"))
                ServiceBookingButton(api, detail) {
                    bookingDetail = null
                    onBookingDone()
                }
            }
        }
    }
    var heartPulse by remember { mutableIntStateOf(0) }
    var showHeart by remember { mutableStateOf(false) }
    fun setLike(enabled: Boolean) {
        if (likeBusy || (enabled && liked)) return
        if (row.optInt("owner_id") == viewerId) return
        likeBusy = true; likeError = ""
        scope.launch {
            try {
                val result = api.request("/api/reels/${row.optInt("id")}/like", "POST", JSONObject().put("enabled", enabled))
                liked = result.optBoolean("liked"); likeCount = result.optInt("like_count")
                if (liked) heartPulse++
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { likeError = "تعذّر تسجيل الإعجاب. أعد المحاولة." }
            finally { likeBusy = false }
        }
    }
    LaunchedEffect(heartPulse) {
        if (heartPulse > 0) { showHeart = true; delay(700); showHeart = false }
    }
    var unlockDialog by remember(row.optInt("id")) { mutableStateOf(false) }
    var unlockBusy by remember(row.optInt("id")) { mutableStateOf(false) }
    var unlockError by remember(row.optInt("id")) { mutableStateOf("") }
    val unlockKey = remember(row.optInt("id")) { java.util.UUID.randomUUID().toString() }
    if(unlockDialog)AlertDialog(
        onDismissRequest={unlockDialog=false},
        title={Text(uiText(com.example.R.string.ui_confirm_reel_unlock))},
        text={Text(uiText(com.example.R.string.ui_unlock_reel_charge,row.optInt("price_cents")))},
        confirmButton={TextButton(onClick={
            unlockDialog=false
            if(!unlockBusy){
                unlockBusy=true;unlockError=""
                scope.launch{
                    try{
                        val result=api.request("/api/content/reel/"+row.optInt("id")+"/unlock",
                            "POST",JSONObject()
                                .put("price_cents",row.optInt("price_cents"))
                                .put("request_key",unlockKey))
                        onUnlocked(result.getJSONObject("item"))
                    }catch(e:CancellationException){throw e}
                    catch(e:Exception){unlockError=e.message?:"تعذّر الدفع"}
                    finally{unlockBusy=false}
                }
            }
        }){Text(uiText(com.example.R.string.ui_payment_confirm))}},
        dismissButton={TextButton(onClick={unlockDialog=false}){Text(uiText(com.example.R.string.ui_cancel))}}
    )
    var actions by remember(reelId) { mutableStateOf(false) }
    var saved by remember(reelId) { mutableStateOf(row.optBoolean("saved")) }
    var actionBusy by remember(reelId) { mutableStateOf(false) }
    var actionError by remember(reelId) { mutableStateOf("") }
    LaunchedEffect(reelId,row.optBoolean("saved")) {
        if (!actionBusy && row.has("saved")) saved=row.optBoolean("saved")
    }
    val shareReference=reelShareReference(row,api.origin)
    fun shareReel() {
        val safe=shareReference ?: return
        try {
            val shareIntent=Intent(Intent.ACTION_SEND).apply {
                type="text/plain"
                putExtra(Intent.EXTRA_TEXT,safe)
            }
            context.startActivity(Intent.createChooser(shareIntent,"مشاركة"))
        } catch (_:Exception) { likeError="تعذّرت مشاركة الرابط." }
    }
    fun preference(action:String,enabled:Boolean){
        val id=reelId ?: return
        if(actionBusy || action !in setOf("saved","hidden"))return
        actionBusy=true;actionError=""
        scope.launch {
            try {
                val response=api.request("/api/reels/$id/action","POST",
                    JSONObject().put("action",action).put("enabled",enabled))
                // Both save and hide must be confirmed by the authoritative
                // server boolean, not inferred from a successful HTTP status.
                if(response.opt(action) != enabled) {
                    actionError="لم يؤكد الخادم اختيارك. أعد المحاولة."
                } else if(action=="hidden" && enabled) {
                    actions=false;onHidden()
                } else {
                    saved=enabled;actions=false
                }
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { actionError="تعذّر حفظ اختيارك. أعد المحاولة." }
            finally { actionBusy=false }
        }
    }
    if(actions) {
        val sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true,
            confirmValueChange={target -> target!=SheetValue.Hidden || !actionBusy})
        ModalBottomSheet(onDismissRequest={if(!actionBusy)actions=false},sheetState=sheetState) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .navigationBarsPadding().padding(horizontal=20.dp,vertical=8.dp),
                verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Text(uiText(com.example.R.string.ui_reel_options),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                ReelOptionsAction(if(saved)Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    if(saved)"إزالة من المحفوظات" else "حفظ الريل",
                    if(saved)"أزل الفيديو من قائمتك الخاصة" else "شاهد الفيديو لاحقًا من المحفوظات",
                    !actionBusy && reelId!=null){preference("saved",!saved)}
                ReelOptionsAction(Icons.Rounded.VisibilityOff,"غير مهتم بهذا الريل",
                    "أخفِ هذا الفيديو من مقترحاتك",!actionBusy && reelId!=null){preference("hidden",true)}
                if(shareReference!=null)ReelOptionsAction(Icons.Rounded.Share,"مشاركة الريل",
                    "مشاركة الرابط العام الآمن",!actionBusy){actions=false;shareReel()}
                if(viewerId>0 && reelId!=null && row.positiveServerId("owner_id")?.let{it!=viewerId}==true)
                    ReelOptionsAction(Icons.Rounded.Flag,"الإبلاغ عن الريل",
                        "افتح نموذج البلاغ قبل الإرسال",!actionBusy){actions=false;onReport()}
                if(actionBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if(actionError.isNotBlank())Text(actionError,color=MaterialTheme.colorScheme.error)
                OutlinedButton({actions=false},enabled=!actionBusy,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){
                    Text(uiText(com.example.R.string.ui_close))
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }


    LaunchedEffect(active) { isPlaying = active }
    // Grants expire. Retry must ask the authenticated feed for this exact reel,
    // not re-use a stale grant or call the coin-unlock endpoint.
    LaunchedEffect(active, retryKey, reelId, sourceUrl, locked) {
        if (!active || locked || reelId == null) {
            refreshing = false
            return@LaunchedEffect
        }
        if (retryKey == handledRetry) return@LaunchedEffect
        handledRetry = retryKey
        refreshing = true
        refreshedUrl = "" // discard old grant before asking; never fall back on denial
        refreshError = null
        try {
            val response = api.request("/api/reels?reel_id=$reelId")
            val fresh = freshReelPlaybackUrl(response, reelId, api.origin, sourceUrl)
            if (fresh == null) refreshError = "هذا الريل غير متاح حاليًا."
            else refreshedUrl = fresh
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            refreshError = "تعذّر تحديث رابط الفيديو. أعد المحاولة."
        } finally {
            refreshing = false
        }
    }
    // A player is owned by the current page only. Swiping releases its decoder.
    val holder = remember { arrayOfNulls<PlayerView>(1) }
    val player = remember(url, active, locked, refreshing) {
        if (active && !locked && !refreshing && url.startsWith("https://")) {
            ExoPlayer.Builder(context).build().apply {
                repeatMode = Player.REPEAT_MODE_ONE
                setMediaItem(MediaItem.fromUri(url))
                if (retryPositionMs > 0L) seekTo(retryPositionMs)
                prepare()
            }
        } else null
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                playbackError = "تعذّر تشغيل الفيديو (رمز ${error.errorCode})."
                buffering = false
            }
            override fun onRenderedFirstFrame() { buffering = false }
        }
        player?.addListener(listener)
        onDispose {
            // Detach the surface first, including when navigation tears the
            // entire pager down. Never detach a newer player's view.
            val boundView = holder[0]
            if (boundView?.player === player) boundView?.player = null
            player?.removeListener(listener)
            player?.release()
        }
    }
    LaunchedEffect(player, active, isPlaying, muted) {
        player?.playWhenReady = active && isPlaying && playbackError == null
        player?.volume = if (muted) 0f else 1f
    }
    // All timing shown in the UI comes from the actual decoder timeline.
    LaunchedEffect(player, active) {
        while (active && player != null) {
            val length = player.duration
            durationMs = if (length > 0 && length < 24 * 60 * 60 * 1000L) length else 0L
            positionMs = player.currentPosition.coerceAtLeast(0L)
            delay(250)
        }
    }
    LaunchedEffect(player, retryKey, active) {
        if (player != null && active) {
            delay(15000)
            if (buffering && playbackError == null) {
                playbackError = "تأخر ظهور الفيديو. تأكد من الشبكة وأعد المحاولة."
                player.pause()
            }
        }
    }

    LaunchedEffect(active,player){
        var watched=0;var lastReported=0
        while(active && watched<180){
            delay(1000)
            if(player?.isPlaying==true)watched++
            if(watched>lastReported && (watched==3 || (watched>0 && watched%15==0))){lastReported=watched;runCatching{api.request("/api/reels/${row.optInt("id")}/action","POST",JSONObject().put("action","watch").put("seconds",watched))}}
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (player != null) {
            AndroidView(
                factory = { viewContext ->
                    LayoutInflater.from(viewContext).inflate(
                        R.layout.reel_video_player, null, false
                    ) as PlayerView
                },
                modifier = Modifier.fillMaxSize(),
                onReset = null,
                onRelease = { view ->
                    view.player = null
                    if (holder[0] === view) holder[0] = null
                },
                update = { view -> holder[0] = view; view.player = player }
            )
        }
        // TextureView, not SurfaceView: Compose actions stay in front of the video.
        Box(Modifier.fillMaxSize().pointerInput(liked, likeBusy, playbackError, isPlaying) {
            detectTapGestures(
                onTap = { if (playbackError == null) isPlaying = !isPlaying },
                onDoubleTap = { if (liked) heartPulse++ else setLike(true) }
            )
        })

        if(locked || (buffering && row.optInt("price_cents", -1) == 0)){
            val cover=row.optString("preview_url")
            if(cover.startsWith("https://") && (!locked || row.optBoolean("preview_safe")))ReferenceImage(cover,Modifier.fillMaxSize(),OpenedMediaScale)
            if(locked) Box(Modifier.fillMaxSize().background(Color(0x77051530)))
        }
        // Gradient scrims
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0x9E0A1429),
                            Color.Transparent,
                            Color.Transparent,
                            Color(0x99101D37),
                            Color(0xF00B1528)
                        )
                    )
                )
        )

        if(locked){
            Column(Modifier.align(Alignment.Center).padding(25.dp),
                horizontalAlignment=Alignment.CenterHorizontally,
                verticalArrangement=Arrangement.spacedBy(14.dp)){
                Icon(Icons.Rounded.Lock, uiText(com.example.R.string.ui_paid_reel),Modifier.size(50.dp),tint=Color.White)
                Text(uiText(com.example.R.string.ui_paid_reel_preview),color=Color.White,
                    fontWeight=FontWeight.Bold,fontSize=19.sp)
                Text(uiText(com.example.R.string.ui_unlock_price_prefix)+row.optInt("price_cents")+" كوين",color=Color(0xFFD9E6FA))
                Button(onClick={unlockDialog=true},enabled=!unlockBusy,
                    colors=ButtonDefaults.buttonColors(containerColor=Color(0xFF1D4F92))){
                    Text(uiText(com.example.R.string.ui_unlock_reel))
                }
                if(unlockError.isNotBlank())Text(unlockError,color=Color(0xFFFFC1C1))
                if(unlockBusy)CircularProgressIndicator(color=Color.White)
            }
        }
        if(active && !locked && !refreshing && (refreshError != null || playbackError != null || !url.startsWith("https://"))) {
            Column(
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(Icons.Rounded.ErrorOutline, uiText(com.example.R.string.ui_playback_error), tint = Color.White, modifier = Modifier.size(36.dp))
                Text(
                    refreshError ?: playbackError ?: "رابط الفيديو غير صالح.",
                    color = Color.White, fontSize = 15.sp
                )
                if(reelId != null) Button(onClick = {
                    if (!refreshing) {
                        retryPositionMs = player?.currentPosition?.coerceAtLeast(0L) ?: retryPositionMs
                        refreshing = true
                        retryKey++
                    }
                }) { Text(uiText(R.string.ui_retry)) }
            }
        } else if(active && !locked && (refreshing || buffering)) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = Color.White
            )
        }

        if (showHeart) Icon(Icons.Rounded.Favorite, null, tint = Color(0xFFFF6B80),
            modifier = Modifier.align(Alignment.Center).size(92.dp))

        // Center Play icon when paused
        if (!isPlaying && !locked) {
            Surface(
                color = Color(0x66000000),
                shape = CircleShape,
                modifier = Modifier
                    .size(60.dp)
                    .align(Alignment.Center)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = uiText(com.example.R.string.reel_control_play),
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
        }

        // One measured bottom stack: metadata and actions occupy disjoint
        // widths, and the decoder transport uses its own measured row.
        // No 88/90dp assumptions can overlap expanded translated controls.
        ReelOverlayStack(
            modifier=Modifier.align(Alignment.BottomCenter),
            transportVisible=active && !locked && !refreshing && refreshError == null && playbackError == null && !buffering,
            metadata={
            val ownerProfileDescription=uiText(com.example.R.string.reel_control_owner_profile)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.heightIn(min = 48.dp)
                    .semantics { contentDescription = ownerProfileDescription }
                    .clickable { onCreator(runCatching { player?.currentPosition }.getOrNull()?.coerceAtLeast(0L) ?: positionMs) }
            ) {
                ReferenceAvatar(
                    row.publicAccountName("owner_name"),
                    row.optInt("selected_frame"),
                    36,
                    row.optString("avatar_url")
                )
                if (row.optBoolean("identity_verified")) {
                    Icon(Icons.Rounded.Verified, uiText(com.example.R.string.ui_verified), tint = Color(0xFFDCE8FD), modifier = Modifier.size(17.dp))
                }
            }
            val caption = (row.opt("caption") as? String)?.trim().orEmpty()
            val title = bookingOffer?.optString("title") ?: caption
            Text(bookingOffer?.optString("category") ?: uiText(com.example.R.string.ui_video),
                color = Color(0xFFD7E5FA), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            if (title.isNotBlank()) Text(title, color = Color.White, fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (bookingOffer != null && active && reelId != null) {
                Button(enabled = !bookingBusy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF244DB3), contentColor = Color.White),
                    onClick = {
                    val serviceId = bookingOffer.positiveServerId("id")
                    val ownerId = row.positiveServerId("owner_id")
                    val session = api.token
                    if (!bookingBusy && serviceId != null && ownerId != null && session != null) {
                        bookingBusy = true; bookingError = ""
                        scope.launch {
                            try {
                                val response = api.request("/api/reels?reel_id=$reelId")
                                if (!currentActive || api.token != session || actions) return@launch
                                val detail = exactReelBookingDetail(response, reelId, serviceId, ownerId, viewerId)
                                if (detail == null) {
                                    bookingUnavailable = true
                                    bookingError = "الخدمة غير متاحة حاليًا."
                                } else {
                                    resumeAfterBooking = isPlaying
                                    isPlaying = false
                                    bookingDetail = detail
                                }
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { bookingError = "تعذّر التحقق من الخدمة. أعد المحاولة." }
                            finally { bookingBusy = false }
                        }
                    }
                }) {
                    Icon(Icons.Rounded.EventAvailable, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (bookingBusy) uiText(com.example.R.string.ui_checking) else uiText(com.example.R.string.ui_book_now), fontWeight = FontWeight.SemiBold)
                }
            }
            if (bookingError.isNotBlank()) Text(localizedAppNotice(bookingError), color = Color(0xFFFFC5C5), fontSize = 12.sp)
            // Keep the avatar profile action without showing names over the video.
            if (viewerId > 0 && row.has("following") && row.optInt("owner_id") != viewerId && row.optInt("owner_id") > 0) {
                OutlinedButton(
                    onClick = {
                        if (!followBusy) {
                            followBusy = true
                            followError = ""
                            scope.launch {
                                try {
                                    val result = api.request(
                                        "/api/creators/${row.optInt("owner_id")}/follow",
                                        "POST",
                                        JSONObject().put("enabled", !following)
                                    )
                                    following = result.optBoolean("following")
                                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (e: Exception) { followError = "تعذّرت المتابعة" }
                                finally { followBusy = false }
                            }
                        }
                    },
                    enabled = !followBusy,
                    contentPadding = PaddingValues(horizontal = 15.dp, vertical = 3.dp)
                ) { Text(if (following) uiText(com.example.R.string.ui_following) else uiText(com.example.R.string.ui_follow), color = Color.White, fontSize = 12.sp) }
            }
            if (followError.isNotBlank()) Text(localizedAppNotice(followError), color = Color(0xFFFFC5C5), fontSize = 11.sp)
            },
            actions={
            var commentCount by remember(row.optInt("id")) {
                mutableStateOf(row.optLong("comment_count",-1).takeIf { it >= 0 })
            }
            if(row.optBoolean("comments_allowed",true))PublicationComments(api,"reel",row.optInt("id"),
                count=commentCount,onCount={commentCount=it},stacked=true,darkOverlay=true)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = { setLike(!liked) },
                    enabled = !likeBusy && row.optInt("owner_id") != viewerId,
                    modifier = Modifier.size(48.dp).background(Color(0xDC101D37), CircleShape)
                ) {
                    Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        if(row.optInt("owner_id")==viewerId) uiText(com.example.R.string.reel_control_own_likes) else uiText(com.example.R.string.reel_control_like), tint = if (liked) Color(0xFFFF6B80) else Color.White)
                }
                Text(likeCount.toString(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(if (row.optInt("owner_id") == viewerId) uiText(com.example.R.string.ui_likes) else uiText(com.example.R.string.ui_like), color = Color(0xFFE2EAFE), fontSize = 10.sp)
                if (likeError.isNotBlank()) Text(likeError, color = Color(0xFFFFB3BA), fontSize = 9.sp)
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.clickable(onClick = onChat)
            ) {
                Surface(
                    color = Color(0xDC101D37),
                    shape = CircleShape,
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.ChatBubbleOutline,
                            uiText(com.example.R.string.ui_chat),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(uiText(com.example.R.string.ui_chat), color = Color.White, fontSize = 10.sp)
            }

            if(shareReference!=null)Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.clickable(onClick = { shareReel() })
            ) {
                Surface(color=Color(0xDC101D37),shape=CircleShape,modifier=Modifier.size(48.dp)){
                    Box(contentAlignment=Alignment.Center){Icon(Icons.Rounded.Share, uiText(com.example.R.string.ui_share),tint=Color.White,modifier=Modifier.size(20.dp))}
                }
                Spacer(Modifier.height(2.dp))
                Text(uiText(com.example.R.string.ui_share),color=Color.White,fontSize=10.sp)
            }
            },
            transport={
                // Preview a scrub visually and seek once on release.
            val fraction = seekPreview ?: if (durationMs > 0)
                (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
            val displayedMs = seekPreview?.let { (durationMs * it).toLong() } ?: positionMs
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xC00C1932)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { isPlaying = !isPlaying }) {
                    Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (isPlaying) uiText(com.example.R.string.reel_control_pause) else uiText(com.example.R.string.reel_control_play), tint = Color.White)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Slider(
                        value = fraction,
                        onValueChange = { seekPreview = it },
                        onValueChangeFinished = {
                            val target = seekPreview?.let { (durationMs * it).toLong() }
                            if (target != null && durationMs > 0) {
                                player?.seekTo(target)
                                positionMs = target
                            }
                            seekPreview = null
                        },
                        enabled = durationMs > 0,
                        modifier = Modifier.fillMaxWidth(),
                        thumb = { Box(Modifier.size(8.dp).background(Color.White, CircleShape)) },
                        track = { sliderState ->
                            Box(Modifier.fillMaxWidth().height(2.dp).background(Color(0x556C93CF))) {
                                Box(Modifier.fillMaxWidth(sliderState.value.coerceIn(0f, 1f))
                                    .height(2.dp).background(Color(0xFFB2D1FF)))
                            }
                        }
                    )
                    if (durationMs > 0) Text(
                        "${formatReelTime(displayedMs)} / ${formatReelTime(durationMs)}",
                        Modifier.padding(bottom = 4.dp), color = Color(0xFFD7E5FA), fontSize = 10.sp
                    )
                }
                IconButton(onClick = { muted = !muted }) {
                    Icon(if (muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                        if (muted) uiText(com.example.R.string.reel_control_sound_on) else uiText(com.example.R.string.reel_control_sound_off), tint = Color.White)
                }
            }
            }
        )
        IconButton(onClick={if(active && bookingDetail==null){actions=true;actionError=""}},modifier=Modifier.align(Alignment.TopEnd).padding(top=12.dp,end=12.dp).size(48.dp).background(Color(0xDC101D37), CircleShape)){Icon(Icons.Rounded.MoreVert, uiText(com.example.R.string.ui_reel_options),tint=Color.White)}

    }
}

@Composable
private fun ReelOptionsAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title:String, description:String, enabled:Boolean, onClick:()->Unit
) {
    Surface(onClick=onClick,enabled=enabled,shape=RoundedCornerShape(16.dp),
        color=MaterialTheme.colorScheme.surfaceVariant,modifier=Modifier.fillMaxWidth().heightIn(min=56.dp)) {
        Row(Modifier.padding(horizontal=14.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Icon(icon,null,tint=MaterialTheme.colorScheme.primary,modifier=Modifier.size(23.dp))
            Column(Modifier.weight(1f)) {
                Text(title,fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.bodyMedium)
                Text(description,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun friendlyError(code: String?): String = when (code) {
    "notification_read_unacknowledged" -> "تعذّر تأكيد تعليم الإشعار كمقروء. أعد المحاولة."
    "authentication_required", "invalid_session" -> "انتهت جلسة الدخول. أدخل بريدك الإلكتروني وكلمة المرور للمتابعة."
    "invalid_credentials" -> "البريد الإلكتروني أو كلمة المرور غير صحيحين. إذا لم تُنشئ حسابًا بعد، اضغط «أنشئ حسابًا»."
    "invalid_username" -> "اسم المستخدم يبدأ بحرف إنجليزي ويحتوي 3–30 خانة من الحروف والأرقام والنقطة أو الشرطة السفلية."
    "invalid_password" -> "اختر كلمة مرور من 8 خانات أو أكثر. لا يلزم رمز خاص أو أحرف كبيرة."
    "password_too_common" -> "كلمة المرور شائعة جدًا. اختر كلمة مختلفة يسهل عليك تذكّرها."
    "invalid_display_name" -> "أدخل اسمًا ظاهرًا من حرفين على الأقل."
    "email_unavailable" -> "هذا البريد مرتبط بحساب آخر. استخدم بريدًا مختلفًا أو سجّل الدخول."
    "protected_username" -> "اسم مستخدم المالك محجوز ولا يمكن تغييره."
    "invalid_email" -> "البريد الإلكتروني إلزامي. أدخل عنوانًا صحيحًا مثل name@example.com."
    "invalid_input" -> "إحدى البيانات غير صحيحة. راجع الحقول ثم حاول مجددًا."
    "app_update_required" -> "يلزم تثبيت أحدث إصدار من Relaxia للمتابعة."
    "content_policy_rejected" -> "لم يُنشر المحتوى لأنه لا يتوافق مع سياسة المجتمع."
    "content_review_unavailable" -> "فحص المحتوى غير متاح مؤقتًا. لم يُنشر المحتوى؛ حاول لاحقًا."
    "moderation_upload_required" -> "يرجى رفع الصورة داخل Relaxia حتى يمكن فحصها قبل النشر."
    "server_update_required" -> "يلزم تحديث خادم Relaxia لتفعيل الاسم والبريد الإلزاميين والميزات الجديدة."
    "server_unavailable" -> "الخادم غير متاح الآن. حاول بعد قليل؛ لا تغيّر كلمة المرور."
    "adult_policy_required" -> "فعّل تأكيد 18+ والموافقة على ضوابط المحتوى."
    "verified_creator_required", "creator_account_required" -> "صلاحية النشر موقوفة لهذا الحساب. تواصل مع الدعم."
    "identity_verification_required" -> "خادم التطبيق ما زال بالنسخة القديمة. حدّثه لتفعيل عرض الريلز للجميع."
    "paid_chat_requires_verified_payment" -> "المحادثة مدفوعة. الدفع غير مفعّل بعد، ولم تُرسل الرسالة."
    "invalid_withdrawal_network_or_address" -> "عنوان المحفظة لا يطابق شبكة السحب المختارة."
    "invalid_amount_cents" -> "المبلغ خارج الحد المدعوم. راجع قيمة السحب."
    "idempotency_conflict" -> "لم يُؤكّد هذا الطلب. راجع الطلبات السابقة قبل إرسال طلب آخر."
    "withdrawal_earnings_eligibility_required" -> "السحب غير متاح لهذا الحساب حاليًا. تحقّق من أهلية الأرباح وقيود السحب."
    "insufficient_withdrawable_earnings" -> "المبلغ يتجاوز أرباح الدعم والحجوزات المتاحة للسحب."
    "bank_exchange_rate_unavailable" -> "تعذّر جلب سعر الليرة التركية. أعد المحاولة بعد قليل."
    "insufficient_funds" -> "رصيدك المتاح لا يكفي لطلب السحب."
    "too_many_attempts" -> "محاولات كثيرة. حاول بعد 15 دقيقة."
    "username_unavailable" -> "اسم المستخدم مستخدم بالفعل أو محجوز. اختر اسمًا آخر."
    "conflict" -> "الطلب موجود بالفعل. حدّث الصفحة قبل إعادة المحاولة."
    "invalid_chat_price" -> "أدخل سعر محادثة صحيحًا، أو صفرًا للمحادثة المجانية."
    "invalid_image_url" -> "أدخل رابط صورة صحيحًا يبدأ بـ https://."
    "avatar_update_required" -> "الخادم لا يدعم رفع صورة الملف بعد. يلزم تحديث الخادم المطابق للتطبيق."
    "invalid_avatar" -> "تعذر إرفاق الصورة بهذا الحساب. أعد رفعها من المعرض."
    "invalid_media" -> "اختر ملف فيديو MP4 صالحًا مع بيانات الفيديو كاملة."
    "file_too_large" -> "حجم الملف كبير. الحد الأقصى للريلز 20 ميغابايت."
    "storage_limit" -> "بلغ الحساب حد التخزين المسموح. احذف المحتوى غير المطلوب."
    "reel_publish_unconfirmed" -> "رُفع الفيديو، لكن تأكيد النشر لم يصل. تحقق من قائمة الريلز."
    "invalid_gender" -> "اختر الجنس: ذكر أو أنثى."
    "recipient_unavailable", "creator_unavailable" -> "الحساب غير متاح حاليًا."
    else -> "تعذّر الاتصال بالخادم. تحقق من الإنترنت ثم أعد المحاولة."
}

internal fun genderLabel(value:String)=when(value){"male"->"ذكر";"female"->"أنثى";else->"غير محدد"}
@Composable
internal fun GenderChoice(value: String, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(uiText(R.string.ui_gender))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf("male", "female").forEach { choice ->
                FilterChip(selected = value == choice, onClick = { onChange(choice) }, label = { Text(uiText(if (choice == "male") R.string.ui_male else R.string.ui_female)) })
            }
        }
    }
}

@Composable
internal fun RelaxiaLiveNow(
    rooms:List<JSONObject>,
    loading:Boolean,
    unavailable:Boolean,
    openAudio:()->Unit,
    openVideo:()->Unit
){
    Column(
        Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=4.dp),
        verticalArrangement=Arrangement.spacedBy(9.dp)
    ){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Icon(Icons.Rounded.Sensors, uiText(com.example.R.string.ui_live_now_accessibility),Modifier.size(19.dp),tint=MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(7.dp))
            Text(uiText(com.example.R.string.ui_live_now),fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f))
            if(loading && rooms.isEmpty() && !unavailable) CircularProgressIndicator(Modifier.size(16.dp),strokeWidth=2.dp)
            else if(!unavailable) Text(uiText(com.example.R.string.ui_rooms_active_fmt, rooms.size),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if(unavailable){
            Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=RoundedCornerShape(18.dp)){
                Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically){
                    Text(uiText(com.example.R.string.ui_rooms_unavailable),Modifier.weight(1f),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick=openAudio){Text(uiText(com.example.R.string.ui_diagnose))}
                }
            }
        }else if(!loading && rooms.isEmpty()){
            Text(uiText(com.example.R.string.ui_no_active_rooms),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }else if(rooms.isNotEmpty()){
            LazyRow(
                horizontalArrangement=Arrangement.spacedBy(9.dp),
                contentPadding=PaddingValues(end=5.dp)
            ){
                items(rooms.take(8),key={it.optString("id")} ){room->
                    val audio=room.optString("mode")=="audio"
                    Surface(
                        onClick=if(audio)openAudio else openVideo,
                        shape=RoundedCornerShape(15.dp),
                        color=MaterialTheme.colorScheme.surfaceVariant,
                        modifier=Modifier.width(185.dp)
                    ){
                        Column(Modifier.padding(13.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                Icon(if(audio)Icons.Rounded.Mic else Icons.Rounded.Videocam,null,Modifier.size(17.dp),tint=MaterialTheme.colorScheme.primary)
                                Text(if(audio)uiText(com.example.R.string.ui_audio_room) else uiText(com.example.R.string.ui_video_broadcast),fontSize=12.sp,fontWeight=FontWeight.SemiBold)
                            }
                            Text(room.optString("title").ifBlank{"غرفة مباشرة"},fontSize=14.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                            Text(uiText(com.example.R.string.ui_room_viewer_fmt, room.publicAccountName("owner_name"), room.optInt("viewers")),fontSize=11.sp,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RelaxiaQuickShortcuts(
    onLive:()->Unit,
    onAudioRooms:()->Unit,
    onCoinStore:()->Unit,
    onLottery:()->Unit,
    onServices:()->Unit
){
    val actions=listOf(
        Triple("بث مباشر",Icons.Rounded.Sensors,onLive),
        Triple("غرف صوتية",Icons.Rounded.Mic,onAudioRooms),
        Triple("كوينز",Icons.Rounded.AccountBalanceWallet,onCoinStore),
        Triple("يا نصيب",Icons.Rounded.Casino,onLottery),
        Triple("الخدمات",Icons.Rounded.ShoppingBag,onServices)
    )
    LazyRow(
        contentPadding=PaddingValues(horizontal=16.dp),
        horizontalArrangement=Arrangement.spacedBy(8.dp),
        modifier=Modifier.fillMaxWidth().padding(vertical=4.dp)
    ){
        items(actions){ (title,icon,action)->
            Surface(
                onClick=action,
                shape=RoundedCornerShape(15.dp),
                color=MaterialTheme.colorScheme.surfaceVariant,
                border=androidx.compose.foundation.BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant)
            ){
                Row(
                    Modifier.padding(horizontal=12.dp,vertical=11.dp),
                    verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(7.dp)
                ){
                    Icon(icon,title,Modifier.size(18.dp),tint=MaterialTheme.colorScheme.primary)
                    Text(title,fontSize=13.sp,fontWeight=FontWeight.SemiBold,maxLines=1)
                }
            }
        }
    }
}

@Composable
internal fun HomeToolbarActions(create:()->Unit,wallet:()->Unit,saved:()->Unit,refresh:()->Unit,support:()->Unit){
    var expanded by remember{mutableStateOf(false)}

    Box {
        IconButton({expanded=true}){Icon(Icons.Rounded.MoreVert, uiText(com.example.R.string.ui_browsing_options))}
        DropdownMenu(expanded,{expanded=false}){
            DropdownMenuItem(text={Text(uiText(com.example.R.string.ui_create))},onClick={expanded=false;create()})
            DropdownMenuItem(text={Text(uiText(com.example.R.string.ui_wallet_balance_title))},onClick={expanded=false;wallet()})
            DropdownMenuItem(text={Text(uiText(com.example.R.string.ui_saved))},onClick={expanded=false;saved()})
            DropdownMenuItem(text={Text(uiText(com.example.R.string.ui_refresh_content))},onClick={expanded=false;refresh()})
            DropdownMenuItem(text={Text(uiText(com.example.R.string.ui_support_help))},onClick={expanded=false;support()})
        }
    }
}
