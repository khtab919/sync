package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.layout.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.nativeCanvas
import com.example.data.api.LayaliApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import org.json.JSONObject
import java.math.BigDecimal

internal fun commerceError(e: Exception): String = when(e.message) {
    "recipient_unavailable" -> "هذا الحساب غير متاح للمراسلة حاليًا. قد يكون معطلًا أو محذوفًا؛ ارجع إلى المحادثات."
    "message_request_conflict" -> "تعذّر تأكيد الرسالة بسبب تعارض في الطلب. لا تعِد دفع أي مبلغ قبل التحقق من سجل المحادثة."
    "invalid_body" -> "اكتب رسالة صالحة ثم أعد المحاولة."
    "server_unavailable" -> "تعذّر الاتصال بخادم Relaxia. تحقق من الإنترنت وحالة الخادم ثم حاول مجددًا."
    "server_error_401" -> "انتهت جلسة الحساب؛ سجّل الدخول مجددًا."
    "server_error_403" -> "لا تملك صلاحية تنفيذ هذا الإجراء."
    "server_error_404" -> "الصفحة أو الحساب المطلوب غير متاح حاليًا."
    "invalid_upload_offset","invalid_offset" -> "تعذّر استئناف الرفع. أعد المحاولة لاحقًا."
    "processing_pending" -> "الفيديو ما زال قيد المعالجة. احتفظ بالمسودة وأعد المحاولة بعد قليل."
    "server_update_required" -> "يحتاج خادم Relaxia للتحديث لدعم تجهيز هذا الفيديو."
    "invalid_clip" -> "حدود القص غير صالحة. اختر مقطعًا ضمن أول 600 ثانية."
    "draft_save_failed" -> "تعذّر حفظ المسودة بأمان. لم يُرسل طلب النشر."
    "file_too_large" -> "الحد الأقصى للصورة أو الصوت 8MB، وللريلز 96MB."
    "invalid_image", "invalid_file", "invalid_media" -> "الملف غير مدعوم. اختر صورة JPG/PNG/WEBP أو فيديو MP4."
    "creator_account_required" -> "صلاحية النشر موقوفة لهذا الحساب. تواصل مع الدعم."
    "purchase_already_submitted" -> "تم تقديم هذا الطلب بالفعل. افتح طلباتي لمتابعة حالته."
    "frame_locked" -> "هذا الإطار مقفل. تابع تقدم مستواك لفتحه."
    "invalid_frame" -> "حدّث الخادم لتفعيل مجموعة الإطارات الجديدة."
    "transaction_already_submitted" -> "هذا التحويل مستخدم في طلب سابق."
    "invalid_transaction_hash" -> "أدخل رقم المعاملة TxID الكامل المكوّن من 64 خانة."
    "seller_request_pending" -> "طلب تفعيل البائع موجود بالفعل وقيد المراجعة."
    "already_seller" -> "حسابك مفعّل كبائع بالفعل."
    "live_not_configured", "live_server_unavailable" -> "خادم البث غير جاهز. تحقق من نشر التحديث."
    "invalid_booking_action" -> "تغيّرت حالة الطلب؛ حدّث الصفحة."
    "reel_booking_service_unavailable" -> "تغيّرت أهلية الخدمة. حدّث قائمة الخدمات أو اختر فيديو عاديًا."
    "financial_review_required" -> "تحتاج هذه العملية مراجعة الإدارة."
    "paid_booking_required" -> "يلزم حجز جلسة وقبولها قبل بدء الاتصال المدفوع."
    "paid_price_changed" -> "تغيّر السعر؛ حدّث المحادثة وأكّد السعر الجديد."
    "message_unavailable" -> "المرفق غير متاح لهذا الحساب."
    "insufficient_balance", "insufficient_funds" -> "الرصيد المتاح لا يكفي."
    "nowpayments_not_configured" -> "بوابة NOWPayments تنتظر إعداد مفاتيح حساب التاجر."
    "invoice_creation_pending", "payment_creation_pending", "invoice_already_created" -> "هذه الفاتورة قيد التحقق. لا تنشئ تحويلًا جديدًا قبل مراجعة طلباتي أو الدعم."
    "invalid_payment_network", "invalid_payment_address", "invalid_payment_amount" -> "تعذّر التحقق من تفاصيل الدفع على شبكة Tron. لم يتم إنشاء تعليمات تحويل."
    "quote_expired" -> "انتهت مهلة هذا الطلب. أنشئ طلب شراء جديدًا."
    "provider_check_pending" -> "التحقق من البوابة لم يكتمل بعد. حاول لاحقًا."
    "update_app_for_wheel_rules" -> "حدّث التطبيق لعرض قواعد العجلة الجديدة قبل الدفع."
    "shamcash_not_configured" -> "بيانات استلام شام كاش غير مفعلة بعد."
    "syriatelcash_not_configured" -> "سيريتيل كاش لم يُفعّل بعد. يجب أن تضبط الإدارة سعر الصرف أولاً."
    "payment_quote_required" -> "أنشئ فاتورة من التطبيق قبل إرسال إثبات تحويل سيريتيل كاش."
    "invalid_transaction_reference" -> "أدخل رقم إشعار الدفع الصحيح."
    "wheel_configuration_changed" -> "تغيّر سعر اللفة أو قواعدها. حدّث الصفحة قبل الدفع."
    "wheel_unavailable" -> "العجلة غير مفعّلة حاليًا."
    else -> "تعذّر تنفيذ الطلب. تحقق من البيانات والاتصال وتحديث الخادم."
}

@Composable
internal fun CommerceScreen(api: LayaliApi, kind: String, back: () -> Unit) {
    if(kind == "شحن الرصيد") { RelaxiaTopupMethodsScreen(api, back); return }
    val isWheel = kind == "العجلة" || kind == "يا نصيب"
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf(JSONObject()) }
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("10") }
    var tx by remember { mutableStateOf("") }
    var receipt by remember { mutableStateOf("") }
    var receiptUrl by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var wheelKey by remember { mutableStateOf(java.util.UUID.randomUUID().toString()) }
    var wheelRotation by remember { mutableFloatStateOf(0f) }
    var showRules by remember { mutableStateOf(false) }
    var confirmSpin by remember { mutableStateOf(false) }
    suspend fun refresh() {
        val result = api.request(if(kind == "شحن الرصيد") "/api/topups" else "/api/seller-requests")
        val a = result.optJSONArray("items")
        rows = if(a == null) emptyList() else (0 until a.length()).map { a.getJSONObject(it) }
    }
    fun perform(block: suspend () -> Unit) {
        if(busy) return
        busy = true; note = ""
        scope.launch { try { block() } catch(e: CancellationException) { throw e } catch(e: Exception) { note = commerceError(e) } finally { busy = false } }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if(uri != null) perform { val result = api.upload(context, uri, "receipt"); receipt = result.getString("id"); receiptUrl = result.getString("url"); note = "تم رفع صورة الإيصال." }
    }
    LaunchedEffect(kind) {
        busy = true
        try { info = api.request(if(isWheel) "/api/promotion/wheel" else "/api/payment-info"); if(!isWheel) refresh() }
        catch(e: CancellationException) { throw e }
        catch(e: Exception) { note = commerceError(e) }
        finally { busy = false }
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            TextButton(back, enabled = !busy) { Text(uiText(com.example.R.string.ui_back)) }
            Text(if(isWheel) uiText(com.example.R.string.ui_wheel_name) else kind, style = MaterialTheme.typography.headlineLarge)
            if(busy) LuxuryLoadingStatus(uiText(com.example.R.string.ui_loading))
            if(note.isNotBlank()) Text(localizedAppNotice(note), color = MaterialTheme.colorScheme.primary)
            if(kind == "شحن الرصيد") {
                Text(uiText(com.example.R.string.ui_bep20_title), style = MaterialTheme.typography.titleLarge)
                Text(uiText(com.example.R.string.ui_topup_offers))
                Text(uiText(com.example.R.string.ui_topup_manual_notice))
                ReferenceImage(info.optString("qr_url"), Modifier.fillMaxWidth().height(245.dp))
                Text(info.optString("address"), style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = { (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("USDT BEP20", info.optString("address"))); note = "تم نسخ عنوان المحفظة." }, enabled = info.has("address")) { Text(uiText(com.example.R.string.ui_copy_address)) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("10", "25", "50").forEach { p -> FilterChip(price == p, { price = p }, label = { Text("$p USDT") }) } }
                OutlinedTextField(price, { price = it }, label = { Text(uiText(com.example.R.string.ui_usdt_amount_transferred)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(tx, { tx = it.trim() }, label = { Text(uiText(com.example.R.string.ui_transaction_id)) }, modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = { picker.launch("image/*") }, enabled = !busy) { Text(if(receipt.isBlank()) uiText(com.example.R.string.ui_payment_proof) else uiText(com.example.R.string.ui_replace_receipt)) }
                if(receiptUrl.isNotBlank()) ReferenceImage(receiptUrl, Modifier.fillMaxWidth().height(160.dp))
                Button(onClick = { perform {
                    val value = BigDecimal(price.trim()).movePointRight(2).intValueExact()
                    api.request("/api/topups", "POST", JSONObject().put("amount_cents", value).put("transaction_hash", tx).put("receipt_id", receipt))
                    receipt = ""; receiptUrl = ""; tx = ""; refresh(); note = "أُرسل طلب الشحن إلى الإدارة. لم يُعتمد الرصيد بعد."
                } }, enabled = !busy && receipt.isNotBlank() && tx.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text(uiText(com.example.R.string.ui_submit_payment_review)) }
            } else if(kind == "تفعيل البائع") {
                Text(uiText(com.example.R.string.ui_seller_request_explain))
                OutlinedTextField(description, { description = it.take(1000) }, label = { Text(uiText(com.example.R.string.ui_seller_content_kind)) }, minLines = 5, modifier = Modifier.fillMaxWidth())
                Button(onClick = { perform { api.request("/api/seller-requests", "POST", JSONObject().put("description", description)); description = ""; refresh(); note = "تم تقديم طلبك للمراجعة." } }, enabled = !busy && description.trim().length >= 10) { Text(uiText(com.example.R.string.ui_seller_activation_request)) }
            } else {
                RewardWheel(info.optJSONArray("prizes"), wheelRotation)
                Text(uiText(com.example.R.string.ui_wheel_payment_notice))
                if(info.optBoolean("enabled")) {
                    Text("سعر اللفة: ${info.optLong("cost_cents")} كوين")
                    if(info.optBoolean("first_spin_guaranteed")) Text("أول لفة: جائزة ${info.optLong("first_reward_cents")} كوين مضمونة.")
                    if(info.optLong("price_step_cents") > 0L) Text("يزيد سعر اللفة ${info.optLong("price_step_cents")} كوين حتى ${info.optLong("maximum_cost_cents")} كوين.",style=MaterialTheme.typography.bodySmall)
                    else Text("سعر اللفة ثابت: ${info.optLong("cost_cents")} كوين.",style=MaterialTheme.typography.bodySmall)
                    if(info.optLong("grand_unlock_spend_cents") > 0L && !info.optBoolean("grand_unlocked")) Text("بعض الجوائز تُفتح بعد إنفاق ${info.optLong("grand_unlock_spend_cents")} كوين. إنفاقك: ${info.optLong("spent_cents")} كوين.",style=MaterialTheme.typography.bodySmall)
                    TextButton({ showRules = !showRules }) { Text(uiText(com.example.R.string.ui_wheel_rules)) }
                    val prizes = info.optJSONArray("prizes")
                    if(showRules && prizes != null) for(i in 0 until prizes.length()) { val p = prizes.getJSONObject(i); Text("${if(p.optLong("amount_cents")==0L) "بدون جائزة · حاول مجددًا" else "${p.optLong("amount_cents")} كوين"} · احتمال ${p.optString("chance_percent")}%") }
                    Button(onClick = { confirmSpin = true }, enabled = !busy) { Text(uiText(com.example.R.string.ui_wheel_spin)) }
                } else Text(uiText(com.example.R.string.ui_wheel_disabled))
            }
            if(!isWheel) {
                Text(uiText(com.example.R.string.ui_my_orders), style = MaterialTheme.typography.titleLarge)
                rows.forEach { r -> Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) {
                    Text(when(r.optString("status")) { "pending" -> uiText(com.example.R.string.ui_status_pending); "approved" -> uiText(com.example.R.string.ui_status_approved); "rejected" -> uiText(com.example.R.string.ui_status_rejected); else -> r.optString("status") })
                    if(r.has("amount_cents")) Text("${r.optLong("amount_cents")} كوين")
                    if(r.optString("review_note").isNotBlank()) Text(r.optString("review_note"))
                } } }
            }
        }
        if(confirmSpin) AlertDialog(onDismissRequest = { confirmSpin = false }, title = { Text(uiText(com.example.R.string.ui_wheel_confirm)) }, text = { Text(if(info.optBoolean("first_spin_guaranteed")) "سعر هذه اللفة ${info.optLong("cost_cents")} كوين وجائزتها المضمونة ${info.optLong("first_reward_cents")} كوين." else "سيُخصم ${info.optLong("cost_cents")} كوين من رصيدك. قد لا تحصل على جائزة؛ راجع احتمالات الجوائز قبل التأكيد.") }, confirmButton = { TextButton(onClick = { confirmSpin = false; perform {
            val result = api.request("/api/promotion/wheel", "POST", JSONObject().put("request_key", wheelKey).put("rules_version",2).put("config_version", info.optString("config_version")))
            val prizes = info.optJSONArray("prizes")
            var accumulated = 0f
            var center = 0f
            if(prizes != null) for(i in 0 until prizes.length()) {
                val prize = prizes.getJSONObject(i)
                val sweep = prize.optString("chance_percent").toFloatOrNull()?.times(3.6f) ?: 0f
                if(prize.optLong("amount_cents") == result.optLong("prize_cents")) { center = accumulated + sweep / 2f; break }
                accumulated += sweep
            }
            wheelRotation += 1800f + ((360f - center - wheelRotation % 360f + 360f) % 360f)
            wheelKey = java.util.UUID.randomUUID().toString()
            info = api.request("/api/promotion/wheel")
            note = if(result.optLong("prize_cents")==0L) "بدون جائزة · حاول مجددًا" else "الجائزة: ${result.optLong("prize_cents")} كوين · الرصيد: ${result.optLong("balance_cents")} كوين"
        } }) { Text(uiText(com.example.R.string.ui_wheel_confirm_charge)) } }, dismissButton = { TextButton({ confirmSpin = false }) { Text(uiText(com.example.R.string.ui_cancel)) } })
    }
}


/**
 * One real publishing workflow for both entry points. The two drafts and uploaded
 * media IDs stay separate when switching tabs, preventing an image from being
 * submitted as a reel (or vice versa).
 */
@Composable
internal fun SellerPublishScreen(api: LayaliApi, initialReel:Boolean=false, initialPhoto:Boolean=false, returnToRoom:(()->Unit)?=null, accountId:Int=0, onHome:()->Unit={}, onView:(Boolean,JSONObject)->Unit={_,_->}, back:()->Unit) {
    var mode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(if(initialPhoto)"photo" else if(initialReel)"reel" else "service") }
    key(mode,accountId){ PublicationEditor(api,mode,accountId,returnToRoom,{mode=it},onHome,onView,back) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PublicationEditor(api:LayaliApi, mode:String, accountId:Int, returnToRoom:(()->Unit)?, changeMode:(String)->Unit, onHome:()->Unit, onView:(Boolean,JSONObject)->Unit, back:()->Unit) {
    val photo=mode=="photo"
    val reel=mode=="reel"
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drafts=remember(accountId){context.getSharedPreferences("publish_draft_"+accountId+"_"+mode,Context.MODE_PRIVATE)}
    var publishedJson by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var privatePost by remember { mutableStateOf(drafts.getBoolean("private",false)) }
    var allowComments by remember { mutableStateOf(drafts.getBoolean("comments",true)) }
    var coverId by remember { mutableStateOf(drafts.getString("cover","").orEmpty()) }
    var clipStart by remember { mutableStateOf(drafts.getString("start","").orEmpty()) }
    var clipEnd by remember { mutableStateOf(drafts.getString("end","").orEmpty()) }
    var captureUri by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var publishKey by remember { mutableStateOf(drafts.getString("publishKey",null)?:java.util.UUID.randomUUID().toString()) }
    var showPhoto by remember { mutableStateOf(false) }
    LaunchedEffect(privatePost,allowComments,coverId,clipStart,clipEnd,publishKey){
        drafts.edit().putBoolean("private",privatePost).putBoolean("comments",allowComments).putString("cover",coverId)
            .putString("start",clipStart).putString("end",clipEnd).putString("publishKey",publishKey).apply()
    }
    var previewVideo by remember { mutableStateOf(false) }
    var trimDialog by remember { mutableStateOf(false) }
    var coverDialog by remember { mutableStateOf(false) }
    var leaveDialog by remember { mutableStateOf(false) }
    var modeTarget by remember { mutableStateOf<String?>(null) }
    var stage by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(1) }
    var coverSecond by androidx.compose.runtime.saveable.rememberSaveable {
        mutableFloatStateOf(((drafts.all["coverSecond"] as? Number)?.toFloat()?:.5f).takeIf{it.isFinite()&&it>=0f}?:.5f)
    }
    var legacyCoverUri by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(drafts.getString("coverUri","").orEmpty()) }
    var viewerDialog by remember { mutableStateOf(false) }
    var pendingCreate by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(drafts.getString("pendingCreate","").orEmpty()) }
    val createLocked=pendingCreate.isNotBlank()
    LaunchedEffect(createLocked){if(createLocked)stage=2}
    LaunchedEffect(coverSecond){drafts.edit().putFloat("coverSecond",coverSecond).apply()}
    var videoSource by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(drafts.getString("videoSource","").orEmpty()) }
    var title by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(drafts.getString("title","").orEmpty()) }
    var description by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(drafts.getString("description","").orEmpty()) }
    var caption by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(drafts.getString("caption","").orEmpty()) }
    var reelPaid by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(drafts.getBoolean("reelPaid",false)) }
    var reelPrice by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(drafts.getString("reelPrice","").orEmpty()) }
    // Ordinary remains the default. A booking reel needs a fresh, explicitly
    // reviewed service belonging to this account, never just a typed link.
    var bookingMode by androidx.compose.runtime.saveable.rememberSaveable(accountId) { mutableStateOf(drafts.getBoolean("bookingMode",false)) }
    var bookingServiceId by androidx.compose.runtime.saveable.rememberSaveable(accountId) { mutableIntStateOf(drafts.getInt("bookingServiceId",0)) }
    LaunchedEffect(bookingMode,bookingServiceId){drafts.edit().putBoolean("bookingMode",bookingMode).putInt("bookingServiceId",bookingServiceId).apply()}
    var bookingChoices by remember(accountId) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var bookingChoicesReady by remember(accountId) { mutableStateOf(false) }
    var bookingChoicesLoading by remember(accountId) { mutableStateOf(false) }
    var bookingChoicesError by remember(accountId) { mutableStateOf("") }
    var bookingChoiceRevision by remember(accountId) { mutableIntStateOf(0) }
    LaunchedEffect(reel,accountId,bookingMode,bookingChoiceRevision) {
        if (!reel || !bookingMode) return@LaunchedEffect
        bookingChoicesReady=false; bookingChoicesLoading=true; bookingChoicesError=""; bookingChoices=emptyList()
        try {
            val result=api.request("/api/reels?booking_choices=1")
            if (result.optInt("booking_choices_version") != 1 || result.opt("enabled") != true) {
                bookingChoicesError="الحجز من الريلز غير متاح حاليًا."
                bookingServiceId=0
                return@LaunchedEffect
            }
            val items=result.optJSONArray("items")
            bookingChoices=(0 until (items?.length() ?: 0)).mapNotNull { items?.optJSONObject(it) }
                .filter { item -> item.positiveServerId("id") != null &&
                    item.positiveServerId("owner_id")==accountId &&
                    item.optString("title").isNotBlank() && item.optString("category") in setOf("خدمة","جلسة") &&
                    item.optLong("price_cents",-1)>0 && item.optInt("duration_minutes",0) in 1..1440 }
                .distinctBy { it.positiveServerId("id") }
            if (bookingChoices.none { it.positiveServerId("id")==bookingServiceId }) bookingServiceId=0
            bookingChoicesReady=true
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { bookingChoicesError="تعذّر تحميل خدماتك. أعد المحاولة."; bookingServiceId=0 }
        finally { bookingChoicesLoading=false }
    }
    val bookingSelectionValid = !reel || !bookingMode || (bookingChoicesReady && !bookingChoicesLoading &&
        bookingServiceId>0 && bookingChoices.any { it.positiveServerId("id")==bookingServiceId } && !reelPaid && !privatePost)

    var duration by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(drafts.getString("duration","30").orEmpty()) }
    var terms by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(drafts.getString("terms","").orEmpty()) }
    var price by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(drafts.getString("price","").orEmpty()) }
    var category by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(drafts.getString("category","خدمة").orEmpty()) }
    var offerJson by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(drafts.getString("offerJson","{}").orEmpty()) }
    val offerMedia = remember(offerJson) { publicationDraftMedia(offerJson) }
    var offerUri by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(drafts.getString("offerUri","").orEmpty()) }
    var reelJson by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(drafts.getString("reelJson","{}").orEmpty()) }
    val reelMedia = remember(reelJson) { publicationDraftMedia(reelJson) }
    var reelUri by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(drafts.getString("reelUri","").orEmpty()) }

    var busy by remember { mutableStateOf(false) }
    var operation by remember { mutableStateOf(PublicationWork.PUBLISH) }
    var mediaFailure by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var uploadProgress by remember { mutableFloatStateOf(-1f) }
    var note by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var noteIsError by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var importing by remember { mutableStateOf(false) }
    var inspecting by remember { mutableStateOf(false) }
    var cancelRequested by remember { mutableStateOf(false) }
    val localSource=if(reel)videoSource.ifBlank{reelUri} else offerUri
    val mediaInfo by produceState<StudioMedia?>(null,localSource,reel) {
        value=null;inspecting=localSource.isNotBlank()
        try{if(localSource.isNotBlank())value=inspectStudioFile(context,android.net.Uri.parse(localSource),reel)}finally{inspecting=false}
    }
    val frame by produceState<android.graphics.Bitmap?>(null,localSource,mediaInfo,coverSecond,clipStart,clipEnd) {
        value=null
        if(reel && mediaInfo!=null) value=studioFrame(context,android.net.Uri.parse(localSource),
            studioCoverSecond(mediaInfo!!.seconds,clipStart.toIntOrNull()?:0,clipEnd.toIntOrNull()?:0,coverSecond))
    }
    fun saveDraft():Boolean {
        return drafts.edit().putString("title",title).putString("description",description).putString("caption",caption)
            .putString("reelPrice",reelPrice).putString("duration",duration).putString("terms",terms)
            .putString("price",price).putString("category",category).putString("offerJson",offerJson)
            .putString("reelJson",reelJson).putString("reelUri",reelUri).putString("offerUri",offerUri)
            .putString("videoSource",videoSource).putBoolean("reelPaid",reelPaid).putBoolean("private",privatePost)
            .putBoolean("comments",allowComments).putString("cover",coverId).putString("start",clipStart)
            .putString("end",clipEnd).putFloat("coverSecond",coverSecond).putString("coverUri",legacyCoverUri).putString("publishKey",publishKey)
            .putBoolean("bookingMode",bookingMode).putInt("bookingServiceId",bookingServiceId).putString("pendingCreate",pendingCreate).commit()
    }
    fun importMedia(uri:android.net.Uri){
        if (busy||importing||createLocked)return
        importing=true;cancelRequested=false;note="";noteIsError=false;mediaFailure=false
        activeJob=scope.launch {
            try{
                val imported=importStudioFile(context,accountId,mode,uri)
                val previousSource=localSource
                if(reel){videoSource=imported.uri;reelUri=imported.uri;reelJson="{}"; coverId="";legacyCoverUri="";clipStart="";clipEnd="";coverSecond=.5f}
                else{offerUri=imported.uri;offerJson="{}"}
                if(saveDraft()){
                    discardStudioFile(context,accountId,mode,previousSource)
                    // Only the app's own camera capture provider may be cleaned;
                    // never delete a user's original gallery file.
                    if(uri.authority==context.packageName+".publish.files")runCatching{context.contentResolver.delete(uri,null,null)}
                }else{note="تعذّر حفظ المسودة. احفظها مجددًا قبل الخروج.";noteIsError=true}
            }catch(e:CancellationException){throw e}
            catch(e:Exception){note=commerceError(e);noteIsError=true}
            finally{importing=false;cancelRequested=false;activeJob=null}
        }
    }
    fun perform(work:PublicationWork=PublicationWork.MEDIA, block:suspend()->Unit){
        if(busy||importing)return
        operation=work;busy=true;cancelRequested=false;note="";noteIsError=false;mediaFailure=false;uploadProgress=-1f
        activeJob=scope.launch {
            try { block() }
            catch(e:CancellationException){note="تم إيقاف المتابعة. مسودتك محفوظة.";noteIsError=false;throw e}
            catch(e:Exception){
                if(operation==PublicationWork.PUBLISH && e is com.example.data.api.ApiException &&
                    e.code in setOf("invalid_media","invalid_paid_photo","invalid_price_cents","invalid_caption","invalid_cover","invalid_duration","invalid_category","invalid_terms","invalid_image","invalid_publication_options","invalid_title","invalid_description","reel_booking_service_unavailable")){
                    pendingCreate="";saveDraft()
                }
                note=if(pendingCreate.isNotBlank())"لم يتأكد النشر. أعد محاولة نفس الطلب دون تغيير محتواه." else commerceError(e)
                noteIsError=true;mediaFailure=operation!=PublicationWork.PUBLISH
            }
            finally{saveDraft();uploadProgress=-1f;busy=false;cancelRequested=false;activeJob=null}
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()){uri->if(uri!=null)importMedia(uri)}
    fun captured(ok:Boolean){
        if(ok && captureUri.isNotBlank())importMedia(android.net.Uri.parse(captureUri))
    }
    val captureVideo=rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()){captured(it)}
    val capturePhoto=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){captured(it)}
    fun launchCamera(){
        runCatching {
            val directory=java.io.File(context.cacheDir,"publish-camera").apply{mkdirs()}
            val file=java.io.File.createTempFile("capture-",if(reel)".mp4" else ".jpg",directory)
            val uri=androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".publish.files",file)
            captureUri=uri.toString()
            if(reel)captureVideo.launch(uri) else capturePhoto.launch(uri)
        }.onFailure{note="تعذّر فتح الكاميرا. يمكنك اختيار ملف من المعرض.";noteIsError=true}
    }
    val cameraPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        if(granted)launchCamera() else {note="يلزم إذن الكاميرا للتصوير.";noteIsError=true}
    }
    LaunchedEffect(title,description,caption,reelPaid,reelPrice,duration,terms,price,category,offerJson,reelJson,reelUri,offerUri,videoSource){
        drafts.edit().putString("title",title).putString("description",description).putString("caption",caption).putString("reelPrice",reelPrice).putString("duration",duration).putString("terms",terms).putString("price",price).putString("category",category).putString("offerJson",offerJson).putString("reelJson",reelJson).putString("reelUri",reelUri).putString("offerUri",offerUri).putString("videoSource",videoSource).putBoolean("reelPaid",reelPaid).apply()
    }
    if(previewVideo && localSource.isNotBlank()){
        AlertDialog(onDismissRequest={previewVideo=false}, title={Text(uiText(com.example.R.string.ui_preview_video))},text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                StudioVideoPlayer(localSource,clipStart.toIntOrNull()?:0,clipEnd.toIntOrNull()?:0,
                    Modifier.fillMaxWidth().height(260.dp))
                Text(uiText(com.example.R.string.ui_preview_local),style=MaterialTheme.typography.bodySmall)
            }
        },confirmButton={TextButton({previewVideo=false}){Text(uiText(com.example.R.string.ui_close))}})
    }
    if(trimDialog && mediaInfo!=null){
        val info=mediaInfo!!
        val maximum=minOf(info.seconds,600L).toFloat().coerceAtLeast(1f)
        val initialStart=(clipStart.toFloatOrNull()?:0f).coerceIn(0f,(maximum-1f).coerceAtLeast(0f))
        val initialEnd=(clipEnd.toFloatOrNull()?.takeIf{it>0f}?:maximum).coerceIn((initialStart+1f).coerceAtMost(maximum),maximum)
        var range by remember(info.uri,clipStart,clipEnd){mutableStateOf(initialStart..initialEnd)}
        AlertDialog(onDismissRequest={trimDialog=false},title={Text(uiText(com.example.R.string.ui_trim_clip))},text={
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text(uiText(com.example.R.string.ui_trim_precision),style=MaterialTheme.typography.bodySmall)
                if(info.seconds>600)Text(uiText(com.example.R.string.ui_trim_limits))
                StudioLocalMedia(localSource,true,frame,Modifier.fillMaxWidth().height(132.dp))
                RangeSlider(value=range,onValueChange={next->
                    val a=next.start.coerceIn(0f,(maximum-1f).coerceAtLeast(0f))
                    val b=next.endInclusive.coerceIn((a+1f).coerceAtMost(maximum),maximum)
                    range=a..b
                },valueRange=0f..maximum,enabled=maximum>=2f)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    Text(uiText(com.example.R.string.ui_trim_start_prefix)+studioTime(range.start.toLong()))
                    Text(uiText(com.example.R.string.ui_trim_end_prefix)+studioTime(range.endInclusive.toLong()))
                }
                Text(uiText(com.example.R.string.ui_trim_duration_prefix)+studioTime((range.endInclusive-range.start).toLong()),style=MaterialTheme.typography.bodyMedium)
                TextButton({clipStart="";clipEnd="";reelJson="{}";reelUri=localSource;coverId="";legacyCoverUri="";trimDialog=false;saveDraft()}){
                    Text(uiText(com.example.R.string.ui_restore_video))
                }
            }
        },confirmButton={TextButton({
            val a=range.start.toInt();val b=range.endInclusive.toInt()
            if(studioTrimSeconds(info.seconds,a,b)!=null){
                clipStart=a.toString();clipEnd=b.toString();reelJson="{}";reelUri=localSource
                coverId="";legacyCoverUri="";coverSecond=studioCoverSecond(info.seconds,a,b,coverSecond);trimDialog=false;saveDraft()
            }
        },enabled=maximum>=2f && range.endInclusive.toInt()>range.start.toInt()){Text(uiText(com.example.R.string.ui_save_trim))}},
            dismissButton={TextButton({trimDialog=false}){Text(uiText(com.example.R.string.ui_cancel))}})
    }
    if(coverDialog && mediaInfo!=null){
        val duration=mediaInfo!!.seconds.toFloat()
        val a=(clipStart.toFloatOrNull()?:0f).coerceIn(0f,(duration-.1f).coerceAtLeast(0f))
        val b=(clipEnd.toFloatOrNull()?.takeIf{it>0f}?:duration).coerceIn(a+.01f,duration.coerceAtLeast(a+.01f))
        var chosen by remember(localSource){mutableFloatStateOf(coverSecond.coerceIn(a,b))}
        val chosenFrame by produceState<android.graphics.Bitmap?>(null,localSource,chosen){
            kotlinx.coroutines.delay(100L)
            value=studioFrame(context,android.net.Uri.parse(localSource),studioCoverSecond(mediaInfo!!.seconds,a.toInt(),clipEnd.toIntOrNull()?:0,chosen))
        }
        AlertDialog(onDismissRequest={coverDialog=false},title={Text(uiText(com.example.R.string.ui_select_cover))},text={
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                StudioLocalMedia(localSource,true,chosenFrame,Modifier.fillMaxWidth().height(210.dp))
                Slider(value=chosen,onValueChange={chosen=it},valueRange=a..b)
                Text(uiText(com.example.R.string.ui_selected_frame_prefix)+studioTime(chosen.toLong()))
                Text(uiText(com.example.R.string.ui_cover_restriction),style=MaterialTheme.typography.bodySmall)
            }
        },confirmButton={TextButton({
            coverSecond=studioCoverSecond(mediaInfo!!.seconds,a.toInt(),clipEnd.toIntOrNull()?:0,chosen)
            coverId="";legacyCoverUri="";coverDialog=false;saveDraft()
        },enabled=chosenFrame!=null){Text(uiText(com.example.R.string.ui_apply_cover))}},dismissButton={TextButton({coverDialog=false}){Text(uiText(com.example.R.string.ui_cancel))}})
    }
    fun goBack(){
        if(busy||importing)return
        if(stage==2&&!createLocked){stage=1;return}
        if(localSource.isNotBlank()||publicationMediaReady(if(reel)reelMedia else offerMedia)||caption.isNotBlank()||title.isNotBlank()||createLocked)leaveDialog=true
        else back()
    }
    BackHandler { goBack() }
    if(leaveDialog)AlertDialog(onDismissRequest={leaveDialog=false},title={Text(uiText(com.example.R.string.ui_save_draft_question))},
        text={Text(uiText(com.example.R.string.ui_save_draft_desc))},
        confirmButton={TextButton({saveDraft();leaveDialog=false;back()}){Text(uiText(com.example.R.string.ui_save_exit))}},
        dismissButton={TextButton({leaveDialog=false}){Text(uiText(com.example.R.string.ui_continue_edit))}})
    modeTarget?.let{target->AlertDialog(onDismissRequest={modeTarget=null},title={Text(uiText(com.example.R.string.ui_change_type_question))},
        text={Text(uiText(com.example.R.string.ui_change_type_desc))},
        confirmButton={TextButton({saveDraft();modeTarget=null;changeMode(target)}){Text(uiText(com.example.R.string.ui_change_type))}},
        dismissButton={TextButton({modeTarget=null}){Text(uiText(com.example.R.string.ui_cancel))}})}
    if(publishedJson.isNotEmpty()){
        val result = remember(publishedJson) { publicationDraftMedia(publishedJson) }
        if(showPhoto && photo) FullFittedPhotoDialog(result.optJSONObject("item")?.optString("media_url").orEmpty()) { showPhoto=false }
        PublicationSuccess(
            mode = mode, privatePost = privatePost, canView = if(photo)
                result.optJSONObject("item")?.optString("media_url").orEmpty().isNotBlank() else result.optInt("id") > 0,
            onView = { if(photo) showPhoto=true else onView(reel,result) },
            onHome=onHome, onNew={ publishedJson="";note="" }
        )
        return
    }
    val selectedMedia=if(reel)reelMedia else offerMedia
    val readyMedia=publicationMediaReady(selectedMedia)||mediaInfo!=null
    val validClip=!reel||publicationMediaReady(selectedMedia)||(mediaInfo?.let{
        studioTrimSeconds(it.seconds,clipStart.toIntOrNull()?:0,clipEnd.toIntOrNull()?:0)!=null
    }==true)
    val validMoney=price.trim().toIntOrNull() in 1..1000000
    val validOffer=title.trim().length>=3 && description.trim().length>=10 &&
        (category=="منتج"||duration.toIntOrNull() in 1..1440) && validMoney
    val validReelPrice=!reelPaid||reelPrice.toIntOrNull() in 1..1000000
    val fieldsEnabled=!busy&&!importing&&!createLocked
    val retainedBody=publicationDraftMedia(pendingCreate)
    val retainedValid=createLocked&&studioPendingCreateValid(mode,retainedBody)
    val publishEnabled=!busy&&!importing&&(
        retainedValid || (!createLocked && readyMedia && validClip && bookingSelectionValid && (if(reel||photo)validReelPrice else validOffer))
    )
    val readinessHint=when{
        createLocked&&!retainedValid->"مسودة الطلب غير صالحة. راجع الدعم لتجنب تكرار منشور."
        createLocked->"أعد إرسال الطلب نفسه لتأكيد نتيجته دون تكرار."
        inspecting->"جارٍ قراءة الملف…"
        !readyMedia&&localSource.isNotBlank()->"تعذّر قراءة الملف المحفوظ. استبدله بملف صالح."
        !readyMedia->if(reel)"أضف فيديو MP4 للمتابعة." else "أضف صورة للمتابعة."
        stage==1->""
        !validClip->"أعد تحديد حدود القص في مرحلة إضافة المحتوى."
        reel&&bookingMode&&!bookingSelectionValid->if(reelPaid||privatePost)"ريلز الحجز يجب أن يكون مجانيًا ومتاحًا للجميع." else "اختر خدمة مراجَعة ومتاحة للحجز."
        (reel||photo)&&!validReelPrice->"أدخل سعر فتح صالحًا بالكوينز."
        !reel&&!photo&&title.trim().length<3->"العنوان يحتاج إلى 3 أحرف على الأقل."
        !reel&&!photo&&description.trim().length<10->"الوصف يحتاج إلى 10 أحرف على الأقل."
        !reel&&!photo&&category!="منتج"&&duration.toIntOrNull() !in 1..1440->"أدخل مدة من دقيقة إلى 1440 دقيقة."
        !reel&&!photo&&!validMoney->"أدخل سعرًا من 1 إلى 1,000,000 كوين."
        else->""
    }
    fun publish(){
        perform(PublicationWork.MEDIA){
            if(pendingCreate.isBlank()){
                var media=selectedMedia
                if(!publicationMediaReady(media)){
                    val source=mediaInfo?:throw com.example.data.api.ApiException("invalid_media")
                    val trim=if(reel)studioTrimSeconds(source.seconds,clipStart.toIntOrNull()?:0,clipEnd.toIntOrNull()?:0)
                        ?:throw com.example.data.api.ApiException("invalid_clip") else 0 to 0
                    media=api.upload(context,android.net.Uri.parse(source.uri),if(reel)"reel" else if(photo)"paid_photo" else "offer",trim.first,trim.second){uploadProgress=it}
                    if(!publicationMediaReady(media))throw com.example.data.api.ApiException("invalid_media")
                    if(reel){reelJson=media.toString();reelUri=""}else offerJson=media.toString()
                    saveDraft()
                }
                coroutineContext.ensureActive()
                // Never transmit an unblurred source frame for paid or owner-only content.
                if(reel&&!reelPaid&&!privatePost && coverId.isBlank() &&
                    (legacyCoverUri.isNotBlank() || localSource.isNotBlank()&&mediaInfo!=null)){
                    operation=PublicationWork.COVER;uploadProgress=-1f
                    var temporaryCover:java.io.File?=null
                    try{
                        // Preserve a cover explicitly chosen in the prior installed version.
                        // New selections come from the video itself, never from paid/private media.
                        val coverSource=if(legacyCoverUri.isNotBlank())android.net.Uri.parse(legacyCoverUri)else{
                            val file=writeStudioCover(context,android.net.Uri.parse(localSource),
                                studioCoverSecond(mediaInfo!!.seconds,clipStart.toIntOrNull()?:0,clipEnd.toIntOrNull()?:0,coverSecond))
                            temporaryCover=file;android.net.Uri.fromFile(file)
                        }
                        val result=api.upload(context,coverSource,"offer"){uploadProgress=it}
                        if(!publicationMediaReady(result))throw com.example.data.api.ApiException("invalid_media")
                        coverId=result.getString("id");saveDraft()
                    }finally{temporaryCover?.delete()}
                }
                coroutineContext.ensureActive()
                val body=if(reel||photo)JSONObject().put("media_id",media.getString("id")).put("owner_only",privatePost)
                    .put("comments_allowed",allowComments).put("cover_id",if(reel&&!reelPaid&&!privatePost)coverId else "")
                    .put("caption",caption.trim()).put("price_cents",if(reelPaid)reelPrice.toInt() else 0)
                    .apply{if(reel&&bookingMode)put("booking_service_id",bookingServiceId)}
                else JSONObject().put("publish_key",publishKey).put("owner_only",privatePost).put("comments_allowed",allowComments)
                    .put("title",title.trim()).put("description",description.trim()).put("price_cents",price.trim().toInt())
                    .put("category",category).put("image_id",media.getString("id"))
                    .put("duration_minutes",if(category=="منتج")30 else duration.toInt()).put("terms",terms.trim())
                // Commit the exact create body before any network attempt. Retrying after a
                // lost response must use the same media id / publish key and options.
                pendingCreate=body.toString()
                if(!saveDraft()){pendingCreate="";throw com.example.data.api.ApiException("draft_save_failed")}
                if(!studioPendingCreateValid(mode,body)){pendingCreate="";saveDraft();throw com.example.data.api.ApiException("invalid_publication_options")}
            }
            coroutineContext.ensureActive()
            operation=PublicationWork.PUBLISH;uploadProgress=-1f
            val response=api.request(if(reel)"/api/reels" else if(photo)"/api/paid-posts" else "/api/services",
                "POST",JSONObject(pendingCreate))
            if(publicationConfirmed(response)){
                publishedJson=response.toString();showPhoto=false;pendingCreate=""
                discardStudioFile(context,accountId,mode,localSource)
                publishKey=java.util.UUID.randomUUID().toString();coverId="";legacyCoverUri="";clipStart="";clipEnd="";coverSecond=.5f
                if(reel||photo){caption="";reelPaid=false;reelPrice=""}
                if(reel){videoSource="";reelUri="";reelJson="{}";bookingMode=false;bookingServiceId=0}
                else{offerJson="{}";offerUri="";title="";description="";price="";duration="30";terms=""}
                stage=1;note="";saveDraft()
            }else{noteIsError=true;note="تم إرسال الطلب، لكن النشر لم يتأكد. أعد المحاولة بنفس الطلب."}
        }
    }

    val addition=when{reel&&bookingMode->"booking";reelPaid->"paid";else->"normal"}
    fun chooseAddition(value:String){
        when(value){
            "booking"->if(reel){bookingMode=true;reelPaid=false;privatePost=false;bookingChoicesReady=false;bookingChoiceRevision++}
            "paid"->{bookingMode=false;bookingServiceId=0;reelPaid=true}
            else->{bookingMode=false;bookingServiceId=0;reelPaid=false}
        }
        saveDraft()
    }
    if(viewerDialog){
        val selectedService=bookingChoices.firstOrNull{it.positiveServerId("id")==bookingServiceId}
        AlertDialog(onDismissRequest={viewerDialog=false},title={Text(uiText(com.example.R.string.ui_viewer_preview))},text={
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                if(privatePost||((reel||photo)&&reelPaid)){
                    Surface(Modifier.fillMaxWidth().height(180.dp),shape=RoundedCornerShape(20.dp),color=MaterialTheme.colorScheme.primaryContainer){
                        Column(Modifier.fillMaxSize().padding(12.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                            Icon(Icons.Rounded.Lock,null,Modifier.size(38.dp),tint=MaterialTheme.colorScheme.onPrimaryContainer)
                            Text(if(privatePost)uiText(com.example.R.string.ui_private_content) else uiText(com.example.R.string.ui_paid_content_title),fontWeight=FontWeight.Bold)
                            if(!privatePost)Text(if(validReelPrice)"فتح المحتوى · "+reelPrice+" كوينز" else "حدد السعر أولًا")
                            Text(uiText(com.example.R.string.ui_protected_preview),style=MaterialTheme.typography.bodySmall,textAlign=TextAlign.Center)
                        }
                    }
                }else StudioLocalMedia(localSource,reel,frame,Modifier.fillMaxWidth().height(190.dp))
                Text(if(reel||photo)caption.ifBlank{uiText(com.example.R.string.ui_content_desc)}else title.ifBlank{uiText(com.example.R.string.ui_offer_title)},maxLines=3,overflow=TextOverflow.Ellipsis)
                if(reel&&bookingMode&&selectedService!=null&&bookingSelectionValid){
                    Surface(shape=RoundedCornerShape(16.dp),color=MaterialTheme.colorScheme.surfaceVariant){
                        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                            Text(selectedService.optString("title"),fontWeight=FontWeight.Bold)
                            Text(uiText(com.example.R.string.ui_booking_preview),style=MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },confirmButton={TextButton({viewerDialog=false}){Text(uiText(com.example.R.string.ui_close_preview))}})
    }
    CompositionLocalProvider(LocalLayoutDirection provides relaxiaLayoutDirection(LocalRelaxiaLanguage.current)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().imePadding()
                    .padding(horizontal = 12.dp)
            ) {
                if(returnToRoom!=null) TextButton({saveDraft();returnToRoom()},enabled=!busy&&!importing,modifier=Modifier.heightIn(min=44.dp)){Text(uiText(com.example.R.string.ui_back_audio_room),fontSize=12.sp)}
                Row(Modifier.fillMaxWidth().heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    IconButton({goBack()},enabled=!busy&&!importing){Icon(Icons.AutoMirrored.Rounded.ArrowBack, uiText(com.example.R.string.ui_back))}
                    Text(uiText(com.example.R.string.ui_create),Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                    TextButton({if(saveDraft()){note="تم حفظ المسودة";noteIsError=false}},enabled=!busy&&!importing){Text(uiText(com.example.R.string.ui_draft))}
                }
                if(!createLocked && stage==1) Surface(shape=RoundedCornerShape(17.dp),color=MaterialTheme.colorScheme.surfaceVariant){
                Row(
                    Modifier.fillMaxWidth().padding(4.dp).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    PublishSegment("ريلز", reel, fieldsEnabled, Modifier.weight(1f)) {
                        if(!reel){if(readyMedia)modeTarget="reel" else {saveDraft();changeMode("reel")}}
                    }
                    PublishSegment("صورة", photo, fieldsEnabled, Modifier.weight(1f)){
                        if(!photo){if(readyMedia)modeTarget="photo" else {saveDraft();changeMode("photo")}}
                    }
                    PublishSegment("عرض", !reel&&!photo, fieldsEnabled, Modifier.weight(1f)) {
                        if(mode!="service"){if(readyMedia)modeTarget="service" else {saveDraft();changeMode("service")}}
                    }
                }

                }
                Row(Modifier.fillMaxWidth().padding(vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                    StudioStep("1","إضافة المحتوى",stage==1,Modifier.weight(1f))
                    StudioStep("2","تفاصيل النشر",stage==2,Modifier.weight(1f))
                }
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(remember(stage){androidx.compose.foundation.ScrollState(0)}).testTag("publicationFields"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if(note.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if(noteIsError) MaterialTheme.colorScheme.errorContainer
                                else MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                localizedAppNotice(note), Modifier.fillMaxWidth().padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                                color = if(noteIsError) MaterialTheme.colorScheme.onErrorContainer
                                    else MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    if(stage==1){
                        Text(if(reel)uiText(com.example.R.string.ui_add_video) else if(photo)uiText(com.example.R.string.ui_add_photo) else uiText(com.example.R.string.ui_add_offer_photo),
                            style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                        Text(if(reel)uiText(com.example.R.string.ui_pick_video) else uiText(com.example.R.string.ui_pick_photo),color=MaterialTheme.colorScheme.onSurfaceVariant)
                        PublishMediaPanel(selected=readyMedia,pending=importing,isReel=reel,enabled=fieldsEnabled,
                            preparing=importing,failed=mediaFailure,imageUrl=if(reel)"" else offerMedia.optString("url"),
                            onPick={picker.launch(PickVisualMediaRequest(if(reel)ActivityResultContracts.PickVisualMedia.SingleMimeType("video/mp4") else ActivityResultContracts.PickVisualMedia.ImageOnly))},
                            onCamera={cameraPermission.launch(android.Manifest.permission.CAMERA)},
                            onRemove={
                                discardStudioFile(context,accountId,mode,localSource)
                                if(reel){videoSource="";reelJson="{}";reelUri="";coverId="";legacyCoverUri="";clipStart="";clipEnd="";coverSecond=.5f}
                                else{offerJson="{}";offerUri=""}
                                note="";noteIsError=false;mediaFailure=false;saveDraft()
                            },localUri=localSource,frame=frame,meta=studioFileMeta(mediaInfo),
                            onPreview=if(reel&&mediaInfo!=null)({previewVideo=true})else null)
                        if(reel&&legacyCoverUri.isNotBlank()){
                            TextButton({legacyCoverUri="";coverId="";saveDraft()},enabled=fieldsEnabled){Text(uiText(com.example.R.string.ui_restore_auto_cover))}
                        }
                        if(reel&&mediaInfo!=null){
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                OutlinedButton({trimDialog=true},enabled=fieldsEnabled,modifier=Modifier.weight(1f),contentPadding=PaddingValues(4.dp)){Text(uiText(com.example.R.string.ui_trim_clip))}
                                OutlinedButton({coverDialog=true},enabled=fieldsEnabled,modifier=Modifier.weight(1f),contentPadding=PaddingValues(4.dp)){Text(uiText(com.example.R.string.ui_cover))}
                                OutlinedButton({previewVideo=true},enabled=fieldsEnabled,modifier=Modifier.weight(1f),contentPadding=PaddingValues(4.dp)){Text(uiText(com.example.R.string.ui_preview))}
                            }
                            if(clipStart.isNotBlank()||clipEnd.isNotBlank())Text(uiText(com.example.R.string.ui_trim_prefix)+studioTime(clipStart.toLongOrNull()?:0L)+" – "+studioTime(clipEnd.toLongOrNull()?.takeIf{it>0}?:mediaInfo!!.seconds),style=MaterialTheme.typography.bodySmall)
                            Text(if(legacyCoverUri.isNotBlank())"غلاف سابق محفوظ. اختر إطارًا جديدًا لتغييره." else "يُجهّز الفيديو والغلاف تلقائيًا عند النشر.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }else{
                        Text(uiText(com.example.R.string.ui_publish_details),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                        Surface(shape=RoundedCornerShape(20.dp),color=MaterialTheme.colorScheme.surfaceContainerLow,
                            border=BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant)){
                            Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                if(!reel&&mediaInfo==null&&offerMedia.optString("url").isNotBlank())ReferenceImage(offerMedia.optString("url"),Modifier.size(70.dp),ContentScale.Fit)
                                else StudioLocalMedia(localSource,reel,frame,Modifier.size(70.dp))
                                Column(Modifier.weight(1f)){Text(if(reel)uiText(com.example.R.string.ui_new_reel) else if(photo)uiText(com.example.R.string.ui_photo_post) else uiText(com.example.R.string.ui_new_offer),fontWeight=FontWeight.Bold)
                                    Text(studioFileMeta(mediaInfo).ifBlank{if(publicationMediaReady(selectedMedia))"ملف جاهز" else "الملف غير متاح"},style=MaterialTheme.typography.bodySmall)}
                                TextButton({stage=1},enabled=fieldsEnabled){Text(uiText(com.example.R.string.ui_edit))}
                            }
                        }
                    if(reel||photo) {
                        PublishInput(value=caption,onChange={caption=it.take(500)},label="وصف المحتوى",hint="اكتب وصفاً لمحتواك…",
                            modifier=Modifier.fillMaxWidth(),lines=2,enabled=fieldsEnabled,counter="${caption.length} / 500")
                        PublicationAdditions(reel,addition,fieldsEnabled,reelPrice,{reelPrice=it.filter(Char::isDigit).take(7)},
                            ::chooseAddition,bookingMode,bookingChoicesLoading,bookingChoicesReady,bookingChoicesError,bookingChoices,
                            bookingServiceId,{bookingServiceId=it;saveDraft()},{bookingChoicesReady=false;bookingChoiceRevision++},
                            {saveDraft();changeMode("service")})
                    } else {
                        PublicationSection("نوع العرض"){
                        PublishInput(
                            value = title, onChange = { title = it.take(150) },
                            label = "عنوان العرض",
                            modifier = Modifier.fillMaxWidth(), enabled = fieldsEnabled
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if(category!="منتج")PublishInput(
                                value = duration,
                                onChange = { duration = it.filter(Char::isDigit).take(4) },
                                label = "المدة (دقيقة)", numeric = true,
                                modifier = Modifier.weight(1f), enabled = fieldsEnabled
                            )
                            PublishInput(
                                value = price,
                                onChange = { price = it.filter(Char::isDigit).take(7) },
                                label = "السعر بالكوينز", numeric = true,
                                modifier = Modifier.weight(1f), enabled = fieldsEnabled
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth().selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("خدمة", "جلسة", "منتج").forEach { kind ->
                                PublishSegment(
                                    kind, category == kind, fieldsEnabled, Modifier.weight(1f)
                                ) { category = kind }
                            }
                        }
                        PublishInput(
                            value = description, onChange = { description = it.take(600) },
                            label = "وصف العرض", lines = 3,
                            modifier = Modifier.fillMaxWidth(), enabled = fieldsEnabled
                        )
                        PublishInput(
                            value = terms, onChange = { terms = it.take(600) },
                            label = "شروط الخدمة والإلغاء", lines = 2,
                            modifier = Modifier.fillMaxWidth(), enabled = fieldsEnabled
                        )
                        }
                    }
                    PublicationSection("إعدادات النشر"){
                            Text(uiText(com.example.R.string.ui_view_audience),fontWeight=FontWeight.Medium,style=MaterialTheme.typography.titleSmall)
                            Row(Modifier.fillMaxWidth().selectableGroup(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                PublishSegment("الجميع",!privatePost,fieldsEnabled,Modifier.weight(1f)){privatePost=false}
                                PublishSegment("أنا فقط",privatePost,fieldsEnabled&&!bookingMode,Modifier.weight(1f)){privatePost=true}
                            }
                            HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                            PublicationToggle("السماح بالتعليقات","",allowComments,fieldsEnabled){allowComments=it}
                            OutlinedButton({viewerDialog=true},enabled=!busy&&readyMedia,modifier=Modifier.fillMaxWidth()){Text(uiText(com.example.R.string.ui_preview_like_viewer))}
                    }
                    }
                    Spacer(Modifier.height(6.dp))
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!busy && readinessHint.isNotBlank()) {
                        Text(localizedAppNotice(readinessHint), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier=Modifier.semantics { liveRegion=LiveRegionMode.Polite })
                    }
                    if(busy) {
                        Text(localizedPublicationWorkStatus(operation,uploadProgress),modifier=Modifier.semantics{liveRegion=LiveRegionMode.Polite})
                        if(uploadProgress >= 0f) {
                            LinearProgressIndicator(
                                progress = { uploadProgress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    if((busy && operation!=PublicationWork.PUBLISH)||importing){
                        TextButton({cancelRequested=true;activeJob?.cancel()},enabled=!cancelRequested,modifier=Modifier.fillMaxWidth()){
                            Text(if(cancelRequested)uiText(com.example.R.string.ui_stop_followup) else uiText(com.example.R.string.ui_cancel_save_draft))
                        }
                    }
                    Button(
                        onClick={if(stage==1){saveDraft();stage=2}else publish()},
                        enabled=if(stage==1)readyMedia&&fieldsEnabled else publishEnabled,
                        modifier=Modifier.fillMaxWidth().heightIn(min=52.dp).testTag("publicationSubmit"),
                        shape=RoundedCornerShape(18.dp)
                    ){Text(if(busy)localizedPublicationWorkStatus(operation,uploadProgress) else if(importing)uiText(com.example.R.string.ui_read_file) else if(stage==1)uiText(com.example.R.string.ui_publication_step_next) else if(createLocked)uiText(com.example.R.string.ui_confirm_publication_result) else uiText(com.example.R.string.ui_publish_now),
                        fontWeight=FontWeight.Bold,fontSize=16.sp)}
                }
            }
        }
    }
}

@Composable
private fun PublicationSection(title:String,content:@Composable ColumnScope.()->Unit){
    val colors=MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),color=colors.surface,border=BorderStroke(1.dp,colors.outlineVariant)){
        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
            Text(publishingUiLabel(title),style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun PublicationAdditions(reel:Boolean,selected:String,enabled:Boolean,paidPrice:String,onPaidPrice:(String)->Unit,
    onSelect:(String)->Unit,booking:Boolean,loading:Boolean,ready:Boolean,error:String,services:List<JSONObject>,
    serviceId:Int,onService:(Int)->Unit,onRefresh:()->Unit,onCreateService:()->Unit){
    val colors=MaterialTheme.colorScheme
    PublicationSection("إضافات المحتوى"){
        Row(Modifier.fillMaxWidth().selectableGroup(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            PublicationChoice("مجاني",Icons.Rounded.Public,selected=="normal",enabled,Modifier.weight(1f)){onSelect("normal")}
            PublicationChoice("مدفوع",Icons.Rounded.Lock,selected=="paid",enabled,Modifier.weight(1f)){onSelect("paid")}
            if(reel)PublicationChoice("حجز",Icons.Rounded.DateRange,selected=="booking",enabled,Modifier.weight(1f)){onSelect("booking")}
        }
        if(selected=="paid"){
            PublishInput(paidPrice,onPaidPrice,"سعر فتح المحتوى بالكوينز",Modifier.fillMaxWidth(),numeric=true,enabled=enabled)
            Text(uiText(com.example.R.string.ui_protected_preview_notice),style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
        }
        if(reel&&booking){
            Text(uiText(com.example.R.string.ui_booking_link_notice),style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
            if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(error.isNotBlank())Text(localizedAppNotice(error),color=colors.error,style=MaterialTheme.typography.bodySmall)
            if(ready&&services.isEmpty()){
                Text(uiText(com.example.R.string.ui_no_service_eligible),style=MaterialTheme.typography.bodySmall)
                OutlinedButton(onCreateService,enabled=enabled){Text(uiText(com.example.R.string.ui_create_service_review))}
            }
            services.forEach{s->
                val id=s.positiveServerId("id")?:return@forEach
                val isSelected=id==serviceId
                Surface(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).selectable(isSelected,enabled=enabled,role=Role.RadioButton,onClick={onService(id)}),
                    shape=RoundedCornerShape(14.dp),color=if(isSelected)colors.primaryContainer else colors.surfaceContainerLow,
                    border=BorderStroke(1.dp,if(isSelected)colors.primary else colors.outlineVariant)){
                    Row(Modifier.fillMaxWidth().padding(11.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Column(Modifier.weight(1f)){
                            Text(s.optString("title"),fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                            Text("${s.optInt("duration_minutes")} دقيقة · ${s.optLong("price_cents")} كوينز",style=MaterialTheme.typography.bodySmall)
                        }
                        RadioButton(isSelected,null,enabled=enabled)
                    }
                }
            }
            TextButton(onRefresh,enabled=enabled&&!loading){Text(uiText(com.example.R.string.ui_refresh_services))}
        }
    }
}

@Composable
private fun PublicationChoice(title:String,icon:androidx.compose.ui.graphics.vector.ImageVector,selected:Boolean,enabled:Boolean,modifier:Modifier,onClick:()->Unit){
    val colors=MaterialTheme.colorScheme
    Surface(modifier.heightIn(min=74.dp).clip(RoundedCornerShape(14.dp)).selectable(selected,enabled=enabled,role=Role.RadioButton,onClick=onClick),
        shape=RoundedCornerShape(14.dp),color=if(selected)colors.primaryContainer else colors.surfaceContainerLow,
        border=BorderStroke(1.dp,if(selected)colors.primary else colors.outlineVariant)){
        Column(Modifier.fillMaxWidth().padding(vertical=8.dp,horizontal=3.dp),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(5.dp,Alignment.CenterVertically)){
            Surface(shape=RoundedCornerShape(10.dp),color=if(selected)colors.primary else colors.surfaceVariant){
                Icon(icon,null,Modifier.padding(6.dp).size(20.dp),tint=if(selected)colors.onPrimary else colors.onSurfaceVariant)
            }
            Text(publishingUiLabel(title),fontWeight=FontWeight.Bold,style=MaterialTheme.typography.labelLarge,maxLines=2,textAlign=TextAlign.Center)
        }
    }
}



@Composable
private fun StudioStep(number:String,title:String,active:Boolean,modifier:Modifier=Modifier){
    Surface(modifier,shape=RoundedCornerShape(18.dp),color=if(active)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow){
        Row(Modifier.padding(horizontal=8.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
            Surface(shape=RoundedCornerShape(20.dp),color=if(active)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant){
                Text(number,Modifier.padding(horizontal=9.dp,vertical=4.dp),color=if(active)MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(publishingUiLabel(title),style=MaterialTheme.typography.bodySmall,fontWeight=if(active)FontWeight.Bold else FontWeight.Medium)
        }
    }
}

@Composable
private fun PublishSegment(
    title: String, selected: Boolean, enabled: Boolean,
    modifier: Modifier = Modifier, onClick: () -> Unit
) {
    val shape = MaterialTheme.shapes.small
    Surface(
        modifier = modifier.heightIn(min = 49.dp).clip(shape).selectable(
            selected = selected, enabled = enabled, role = Role.Tab, onClick = onClick
        ),
        shape = shape,
        border = androidx.compose.foundation.BorderStroke(
            1.dp, if(selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        color = if(selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if(selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 49.dp).padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
            if (title == "ريلز" || title == "صورة") {
                Icon(if (title == "ريلز") Icons.Rounded.SmartDisplay else Icons.Rounded.PhotoCamera, null, Modifier.size(16.dp))
                Spacer(Modifier.width(3.dp))
            }
            Text(
                publishingUiLabel(title), fontWeight = if(selected) FontWeight.Bold else FontWeight.Medium,
                style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun PublishInput(
    value: String, onChange: (String) -> Unit,
    label: String, modifier: Modifier,
    hint: String = "", lines: Int = 1, numeric: Boolean = false, enabled: Boolean = true,
    counter: String = ""
) {
    OutlinedTextField(
        value = value, onValueChange = onChange,
        modifier = modifier,
        label = { Text(publishingUiLabel(label), maxLines = 2) },
        placeholder = { if(hint.isNotBlank()) Text(publishingUiLabel(hint)) },
        supportingText = if(counter.isNotBlank()) ({ Text(counter,Modifier.fillMaxWidth(),textAlign=TextAlign.End) }) else null,
        shape = RoundedCornerShape(com.example.ui.theme.RelaxiaLayout.fieldRadius),
        minLines = lines, maxLines = if(lines == 1) 1 else 5,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(
            keyboardType = if(numeric) KeyboardType.Decimal else KeyboardType.Text
        ),
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            focusedBorderColor = MaterialTheme.colorScheme.primary
        )
    )
}

// Damaged or legacy draft preferences must never crash the editor or enable publishing.
internal fun publicationDraftMedia(raw: String): JSONObject =
    runCatching { JSONObject(raw) }.getOrElse { JSONObject() }

internal fun publicationMediaReady(media: JSONObject): Boolean {
    val id = media.opt("id") as? String ?: return false
    return runCatching { java.util.UUID.fromString(id).toString().equals(id, ignoreCase = true) }.getOrDefault(false)
}

internal enum class PublicationWork { MEDIA, COVER, PUBLISH }
internal fun publicationWorkStatus(work:PublicationWork,progress:Float):String = when {
    work==PublicationWork.PUBLISH -> "جارٍ النشر…"
    progress<0f -> if(work==PublicationWork.COVER)"جارٍ قراءة الغلاف…" else "جارٍ قراءة الملف…"
    progress>=1f -> if(work==PublicationWork.COVER)"جارٍ تجهيز الغلاف…" else "جارٍ تجهيز الملف…"
    else -> "رفع ${if(work==PublicationWork.COVER) "الغلاف" else "الملف"} · ${(progress.coerceIn(0f,1f)*100).toInt()}٪"
}

@Composable
private fun localizedPublicationWorkStatus(work: PublicationWork, progress: Float): String = when {
    work == PublicationWork.PUBLISH -> uiText(com.example.R.string.ui_upload_wait)
    progress < 0f -> uiText(if (work == PublicationWork.COVER) com.example.R.string.ui_read_cover else com.example.R.string.ui_read_file)
    progress >= 1f -> uiText(if (work == PublicationWork.COVER) com.example.R.string.ui_prepare_cover else com.example.R.string.ui_prepare_file)
    else -> uiText(if (work == PublicationWork.COVER) com.example.R.string.ui_upload_cover_fmt else com.example.R.string.ui_upload_file_fmt, (progress.coerceIn(0f,1f)*100).toInt())
}

internal fun publicationConfirmed(response: JSONObject): Boolean =
    response.optString("status") == "published" && response.optInt("id") > 0

@Composable
internal fun PublicationSuccess(mode:String,privatePost:Boolean,canView:Boolean,onView:()->Unit,onHome:()->Unit,onNew:()->Unit) {
    val colors=MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(),color=colors.background,contentColor=colors.onBackground) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(horizontal=20.dp,vertical=24.dp),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(14.dp)){
            Spacer(Modifier.height(12.dp))
            Surface(shape=RoundedCornerShape(28.dp),color=colors.primaryContainer,contentColor=colors.onPrimaryContainer,
                modifier=Modifier.size(84.dp)) {
                Box(contentAlignment=Alignment.Center){Icon(Icons.Rounded.CheckCircle,null,Modifier.size(42.dp))}
            }
            Text(uiText(com.example.R.string.ui_publish_success),style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
            Text(uiText(com.example.R.string.ui_publish_server_confirm, when(mode){"photo"->uiText(com.example.R.string.ui_photo_article);"reel"->uiText(com.example.R.string.ui_reel_singular);else->uiText(com.example.R.string.ui_offer_article)}),
                style=MaterialTheme.typography.bodyMedium,color=colors.onSurfaceVariant,textAlign=TextAlign.Center)
            Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp),color=colors.surface,
                contentColor=colors.onSurface,border=BorderStroke(1.dp,colors.outlineVariant)){
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    Text(uiText(com.example.R.string.ui_publish_status),style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold)
                    Text(if(privatePost) uiText(com.example.R.string.ui_published_private) else uiText(com.example.R.string.ui_publish_privacy_status),style=MaterialTheme.typography.bodyMedium)
                    Text(uiText(com.example.R.string.ui_publish_account_notice),style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                }
            }
            Button(onView,enabled=canView,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text(uiText(com.example.R.string.ui_view_post))}
            OutlinedButton(onHome,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text(uiText(com.example.R.string.ui_back_home))}
            TextButton(onNew,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text(uiText(com.example.R.string.ui_new_post))}
        }
    }
}

@Composable
internal fun PublicationToggle(title:String,subtitle:String,checked:Boolean,enabled:Boolean,onChange:(Boolean)->Unit){
    // One semantic switch and a full-width hit area; the child is visual only.
    Row(Modifier.fillMaxWidth().heightIn(min=50.dp)
        .clip(RoundedCornerShape(12.dp))
        .toggleable(value=checked, enabled=enabled, role=Role.Switch, onValueChange=onChange)
        .testTag("publication-toggle"),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Column(Modifier.weight(1f)){
            Text(publishingUiLabel(title),fontWeight=FontWeight.Medium,style=MaterialTheme.typography.bodyMedium)
            if(subtitle.isNotBlank()) Text(subtitle,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked,onCheckedChange=null,enabled=enabled)
    }
}

@Composable
internal fun PublishMediaPanel(selected:Boolean,pending:Boolean,isReel:Boolean,enabled:Boolean,preparing:Boolean,failed:Boolean,imageUrl:String,
    onPick:()->Unit,onCamera:()->Unit,onRemove:()->Unit,localUri:String="",frame:android.graphics.Bitmap?=null,meta:String="",onPreview:(()->Unit)?=null){
    val colors=MaterialTheme.colorScheme
    val hasMedia=selected||pending
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp),color=colors.surface,contentColor=colors.onSurface,
        border=BorderStroke(1.dp,colors.outlineVariant)){
        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(10.dp)){
                Surface(shape=RoundedCornerShape(12.dp),color=colors.primaryContainer,contentColor=colors.onPrimaryContainer){
                    Icon(if(selected)Icons.Rounded.CheckCircle else if(isReel)Icons.Rounded.SmartDisplay else Icons.Rounded.PhotoCamera,
                        null,Modifier.padding(10.dp).size(22.dp))
                }
                Column(Modifier.weight(1f)){
                    Text(if(selected)uiText(com.example.R.string.ui_selected_file_ready) else if(preparing)uiText(com.example.R.string.ui_prepare_file) else if(pending&&failed)uiText(com.example.R.string.ui_file_preparation_failed) else if(pending)uiText(com.example.R.string.ui_file_selected) else if(isReel)uiText(com.example.R.string.ui_add_your_video) else uiText(com.example.R.string.ui_add_photo_to_content),
                        style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold)
                    Text(if(isReel)"MP4 · حتى 96MB" else "JPG / PNG / WEBP · حتى 8MB",
                        style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                }
            }
            if(!hasMedia){
                Box(Modifier.fillMaxWidth().heightIn(min=164.dp).clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainerLow)
                    // The entire dashed media surface is the previously implied gallery action.
                    // It is disabled during a pending write, just like the explicit button.
                    .clickable(enabled=enabled, role=Role.Button, onClick=onPick)
                    .testTag("studio-media-dropzone")
                    .drawBehind { drawRoundRect(colors.outlineVariant,cornerRadius=CornerRadius(18.dp.toPx()),
                        style=Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(12f,8f)))) },
                    contentAlignment=Alignment.Center){
                    Column(Modifier.padding(16.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Icon(if(isReel)Icons.Rounded.SmartDisplay else Icons.Rounded.PhotoCamera,null,Modifier.size(42.dp),tint=colors.primary)
                        Text(if(isReel)uiText(com.example.R.string.ui_choose_video_phone) else uiText(com.example.R.string.ui_choose_photo_phone),fontWeight=FontWeight.Medium,color=colors.onSurface,textAlign=TextAlign.Center)
                        Text(uiText(com.example.R.string.ui_no_upload_until_publish),style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant,textAlign=TextAlign.Center)
                    }
                }
            }
            if(localUri.isNotBlank()&&selected){
                Box(Modifier.fillMaxWidth().height(224.dp)){
                    StudioLocalMedia(localUri,isReel,frame,Modifier.fillMaxSize())
                    if(onPreview!=null)Button(onPreview,modifier=Modifier.align(Alignment.Center),contentPadding=PaddingValues(horizontal=16.dp,vertical=10.dp)){
                        Text(uiText(com.example.R.string.ui_play_preview))
                    }
                }
                if(meta.isNotBlank())Text(meta,style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
            }else if(!isReel && selected && imageUrl.isNotBlank()){
                ReferenceImage(imageUrl,Modifier.fillMaxWidth().height(106.dp).clip(RoundedCornerShape(12.dp)),ContentScale.Fit)
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                OutlinedButton(onPick,enabled=enabled,modifier=Modifier.weight(1f).heightIn(min=48.dp),
                    contentPadding=PaddingValues(horizontal=6.dp,vertical=6.dp)){
                    Text(if(hasMedia)uiText(com.example.R.string.ui_replace_file) else uiText(com.example.R.string.ui_from_gallery),textAlign=TextAlign.Center)
                }
                OutlinedButton(onCamera,enabled=enabled,modifier=Modifier.weight(1f).heightIn(min=48.dp),
                    contentPadding=PaddingValues(horizontal=6.dp,vertical=6.dp)){
                    Text(uiText(com.example.R.string.ui_camera),textAlign=TextAlign.Center)
                }
            }
            if(hasMedia) TextButton(onRemove,enabled=enabled,modifier=Modifier.heightIn(min=48.dp)){Text(uiText(com.example.R.string.ui_remove_file))}
        }
    }
}

@Composable
internal fun SupportFloatingButton() {
    var open by remember { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    FloatingActionButton(onClick = { open = true }) { Text(uiText(com.example.R.string.ui_support_short), Modifier.padding(horizontal = 12.dp)) }
    if(open) AlertDialog(onDismissRequest = { open = false }, title = { Text(uiText(com.example.R.string.ui_contact_support)) }, text = { Text(uiText(com.example.R.string.ui_support_channel_notice)) }, confirmButton = {
        TextButton(onClick = { open = false; runCatching { uri.openUri("https://wa.me/201145781363") } }) { Text(uiText(com.example.R.string.ui_whatsapp)) }
    }, dismissButton = { TextButton(onClick = { open = false; runCatching { uri.openUri("https://t.me/RamaNUR") } }) { Text(uiText(com.example.R.string.ui_telegram)) } })
}


@Composable
private fun RewardWheel(prizes: org.json.JSONArray?, rotation: Float) {
    val animated by androidx.compose.animation.core.animateFloatAsState(rotation, androidx.compose.animation.core.tween(2400, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "wheel")
    val palette = listOf(androidx.compose.ui.graphics.Color(0xFF792D45), androidx.compose.ui.graphics.Color(0xFFA04B63), androidx.compose.ui.graphics.Color(0xFFF0E0E3), androidx.compose.ui.graphics.Color(0xFF4C2037))
    Box(Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.TopCenter) {
        androidx.compose.foundation.Canvas(Modifier.size(280.dp)) {
            val ring = 9.dp.toPx()
            drawCircle(androidx.compose.ui.graphics.Color(0xFFD7AD72))
            val count = prizes?.length()?.takeIf { it > 0 } ?: 6
            var start = -90f + animated
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textSize = 14.dp.toPx(); textAlign = android.graphics.Paint.Align.CENTER; isFakeBoldText = true }
            for(i in 0 until count) {
                val sweep = if(prizes != null && prizes.length() > 0) (prizes.getJSONObject(i).optString("chance_percent").toFloatOrNull() ?: 0f) * 3.6f else 360f / count
                drawArc(palette[i % palette.size], start, sweep, true, topLeft = androidx.compose.ui.geometry.Offset(ring,ring), size = androidx.compose.ui.geometry.Size(size.width - ring*2, size.height - ring*2))
                if(sweep >= 15f) {
                    val angle = Math.toRadians((start + sweep / 2).toDouble())
                    val text = if(prizes != null && prizes.length() > 0) { val amount=prizes.getJSONObject(i).optLong("amount_cents");if(amount==0L)"بدون جائزة"else amount.toString() } else "✦"
                    drawContext.canvas.nativeCanvas.drawText(text, center.x + kotlin.math.cos(angle).toFloat() * size.width * .32f, center.y + kotlin.math.sin(angle).toFloat() * size.height * .32f + 5.dp.toPx(), paint)
                }
                start += sweep
            }
            drawCircle(androidx.compose.ui.graphics.Color(0xFFF5E9D8), radius = size.width * .10f)
        }
        Text("▼", color = androidx.compose.ui.graphics.Color(0xFFD7AD72), style = MaterialTheme.typography.headlineMedium)
    }
}
