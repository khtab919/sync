package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.api.LayaliApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.util.UUID

private fun JSONObject.platformItems():List<JSONObject>{val a=optJSONArray("items")?:return emptyList();return(0 until a.length()).map{a.getJSONObject(it)}}
internal fun operationLabel(status:String) = when(status) {
    "held","paid_reserved" -> "المبلغ محجوز"
    "accepted" -> "قُبل الطلب · بانتظار تنفيذ الخدمة"
    "settled","completed" -> "مكتمل"
    "refunded" -> "أُعيد المبلغ"
    "cancelled" -> "ملغى"
    "awaiting_payment" -> "بانتظار الدفع"
    "paid" -> "تم السحب"
    "pending" -> "قيد المراجعة"
    "approved" -> "معتمد"
    "rejected" -> "مرفوض"
    "dispatching" -> "جارٍ تجهيز التحويل"
    "dispatch_review","verification_required","provider_review" -> "بانتظار تحقق مزود التحويل"
    "processing" -> "التحويل قيد التنفيذ"
    else -> "حالة غير معروفة · حدّث السجل"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlatformPageBar(title: String, refreshing: Boolean, back: () -> Unit, reload: () -> Unit) {
    CenterAlignedTopAppBar(
        title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium) },
        navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, uiText(com.example.R.string.ui_back)) } },
        actions = { IconButton(onClick = reload, enabled = !refreshing) { Icon(Icons.Rounded.Refresh, uiText(com.example.R.string.ui_refresh)) } },
        colors=TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor=MaterialTheme.colorScheme.surface,titleContentColor=MaterialTheme.colorScheme.onSurface)
    )
}

@Composable
internal fun PlatformListStatus(loading: Boolean, error: String, empty: Boolean, emptyText: String, retry: () -> Unit) {
    when {
        error.isNotBlank() -> ReferenceStatusBanner(error,error=true,actionLabel="إعادة المحاولة",onAction=retry,actionEnabled=!loading)
        loading -> LuxuryLoadingStatus(uiText(com.example.R.string.ui_loading_wait))
        empty -> Text(emptyText, Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReportKindSelector(selected: String, onSelect: (String) -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf("service" to "عرض", "reel" to "ريل", "user" to "حساب", "message" to "رسالة").forEach { (kind, label) ->
            FilterChip(selected = selected == kind, onClick = { onSelect(kind) }, label = { Text(label) })
        }
    }
}


@Composable internal fun ServiceBookingButton(api:LayaliApi,service:JSONObject,done:()->Unit){
    val sourceReelId = service.positiveServerId("source_reel_id")
    val validSource = !service.has("source_reel_id") || sourceReelId != null
    val scope=rememberCoroutineScope();var confirm by remember{mutableStateOf(false)};var busy by remember{mutableStateOf(false)};var error by remember{mutableStateOf("")};val key=androidx.compose.runtime.saveable.rememberSaveable(service.optInt("id"),sourceReelId){UUID.randomUUID().toString()};var submitted by androidx.compose.runtime.saveable.rememberSaveable(service.optInt("id"),sourceReelId){mutableStateOf(false)}
    Column{Button({confirm=true},enabled=validSource&&!busy&&!submitted,modifier=Modifier.fillMaxWidth()){Text(uiText(com.example.R.string.ui_booking_service))};if(error.isNotBlank())Text(localizedAppNotice(error),color=MaterialTheme.colorScheme.error)}
    if(confirm)AlertDialog(onDismissRequest={if(!busy)confirm=false},title={Text(uiText(com.example.R.string.ui_booking_confirm))},text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)){Text(service.optString("title"));Text(uiText(com.example.R.string.ui_booking_price_fmt, usd(service.optLong("price_cents"))));Text(uiText(com.example.R.string.ui_booking_duration_fmt, service.optInt("duration_minutes",30)));Text(service.optString("terms").ifBlank{service.optString("description")});Text(uiText(com.example.R.string.ui_booking_hold_notice),style=MaterialTheme.typography.bodySmall)}},confirmButton={TextButton({if(!busy){busy=true;scope.launch{try{if(api.request("/health/").optInt("booking_payment_version")<1)throw IllegalStateException("update_server");api.request("/api/bookings","POST",JSONObject().put("service_id",service.optInt("id")).put("confirmed",true).put("price_cents",service.optLong("price_cents")).put("request_key",key).apply { sourceReelId?.let { put("source_reel_id",it) } });confirm=false;submitted=true}catch(e:CancellationException){throw e}catch(e:Exception){error=commerceError(e);confirm=false}finally{busy=false}}}},enabled=!busy){Text(uiText(com.example.R.string.ui_booking_confirm_hold))}},dismissButton={TextButton({confirm=false},enabled=!busy){Text(uiText(com.example.R.string.ui_cancel))}})
    if(submitted) AlertDialog(onDismissRequest={done()}, title={Text(uiText(com.example.R.string.ui_booking_submitted))},
        text={Text(uiText(com.example.R.string.ui_booking_hold_success))},
        confirmButton={TextButton({done()}){Text(uiText(com.example.R.string.ui_booking_my_orders))}})
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun BookingHistory(api:LayaliApi,explore:()->Unit = {},back:()->Unit){
    val scope=rememberCoroutineScope();var rows by remember{mutableStateOf<List<JSONObject>>(emptyList())};var revision by remember{mutableIntStateOf(0)};var busy by remember{mutableStateOf(false)};var error by remember{mutableStateOf("")};var decision by remember{mutableStateOf<Pair<JSONObject,String>?>(null)}
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(revision){loading=true;error="";try{rows=api.request("/api/bookings").platformItems()}catch(e:CancellationException){throw e}catch(e:Exception){error=commerceError(e)}finally{loading=false}}
    Scaffold(topBar={PlatformPageBar("الحجوزات والطلبات",loading,back){revision++}}){padding->LazyColumn(Modifier.fillMaxSize().padding(padding),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        if(error.isNotBlank() || loading)item{PlatformListStatus(loading,error,false,""){revision++}}
        if(!loading && rows.isEmpty() && error.isBlank())item{
            ReferenceCard {
                ReferenceEmpty(Icons.Rounded.ShoppingBag, uiText(com.example.R.string.ui_no_booking),uiText(com.example.R.string.ui_booking_empty_all))
                Box(Modifier.padding(18.dp)){ReferencePrimary(uiText(com.example.R.string.ui_explore_services),onClick=explore)}
            }
        }
        items(rows,key={it.getString("id")}){row->Card(Modifier.fillMaxWidth()){Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(row.optString("title",row.optString("service__title")),style=MaterialTheme.typography.titleMedium);Text(if(row.optBoolean("owner"))row.publicAccountName("buyer_name")else row.publicAccountName("owner_name"));Text(usd(row.optLong("price_cents")));Text(localizedAppNotice(operationLabel(row.optString("status"))));Text(uiText(com.example.R.string.ui_duration_fmt, row.optInt("duration_minutes",30)));Text(row.optString("terms"),style=MaterialTheme.typography.bodySmall)
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                if(row.optString("status")=="paid_reserved"){
                    if(row.optBoolean("owner")){TextButton({decision=row to "accept"},enabled=!busy){Text(uiText(com.example.R.string.ui_accept))};TextButton({decision=row to "reject"},enabled=!busy){Text(uiText(com.example.R.string.ui_booking_reject_refund))}}
                    else TextButton({decision=row to "cancel"},enabled=!busy){Text(uiText(com.example.R.string.ui_booking_cancel_refund))}
                }
                if(row.optString("status")=="accepted"&&!row.optBoolean("owner"))TextButton({decision=row to "complete"},enabled=!busy){Text(uiText(com.example.R.string.ui_booking_received))}
            }
        }}}
    }}
    decision?.let{(row,action)->AlertDialog(onDismissRequest={decision=null},title={Text(uiText(com.example.R.string.ui_confirm_action))},text={Text(if(action=="complete")uiText(com.example.R.string.ui_booking_complete_notice)else"سيتم تحديث حالة الطلب وإعادة الحجز المالي عند الإلغاء أو الرفض.")},confirmButton={TextButton({decision=null;busy=true;scope.launch{try{api.request("/api/bookings/${row.getString("id")}","POST",JSONObject().put("action",action));revision++}catch(e:Exception){error=commerceError(e)}finally{busy=false}}}){Text(uiText(com.example.R.string.ui_confirm))}},dismissButton={TextButton({decision=null}){Text(uiText(com.example.R.string.ui_cancel))}})}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun FinancialHistory(api: LayaliApi, back: () -> Unit) {
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var revision by remember { mutableIntStateOf(0) }
    var receipt by remember { mutableStateOf<JSONObject?>(null) }
    var receiptBusy by remember { mutableStateOf(false) }
    var receiptError by remember { mutableStateOf("") }
    var failedReceiptId by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(revision) {
        loading = true; error = ""
        try { rows = api.request("/api/financial-history").platformItems() }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = commerceError(e) }
        finally { loading = false }
    }
    fun openReceipt(id: String) {
        if (receiptBusy || id.isBlank()) return
        receiptBusy = true; receiptError = ""; failedReceiptId = ""
        scope.launch {
            try { receipt = api.request("/api/receipts/" + java.net.URLEncoder.encode(id,"UTF-8")) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { receiptError = "تعذّر تحميل الإيصال. " + commerceError(e); failedReceiptId = id }
            finally { receiptBusy = false }
        }
    }
    Scaffold(topBar = { PlatformPageBar("سجل العمليات", loading, back) { revision++ } }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (loading || error.isNotBlank() || rows.isEmpty()) item {
                PlatformListStatus(loading,error,rows.isEmpty(),"لا توجد عمليات مسجّلة.") { revision++ }
            }
            if (receiptBusy || receiptError.isNotBlank()) item {
                PlatformListStatus(receiptBusy, receiptError, false, "") { openReceipt(failedReceiptId) }
            }
            items(rows, key = { it.getString("id") }) { row ->
                OutlinedCard(onClick = { openReceipt(row.getString("id")) },enabled = !receiptBusy,modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(when(row.optString("kind")) {
                            "withdrawal" -> "طلب سحب"; "live_entry" -> "دخول بث خاص"; "live_gift" -> "هدية بث"
                            "booking" -> "حجز خدمة"; "chat_message" -> "رسالة مدفوعة"; "chat_unlock" -> "فتح مرفق"
                            "topup" -> "شحن الرصيد"; else -> "عملية مالية"
                        },style=MaterialTheme.typography.titleMedium)
                        val amount = if (row.has("amount_cents") && !row.isNull("amount_cents")) usd(row.optLong("amount_cents")) else "المبلغ غير متاح"
                        Text((if (row.optBoolean("incoming")) "وارد · " else "صادر · ") + amount)
                        Text(localizedAppNotice(operationLabel(row.optString("status"))),color=MaterialTheme.colorScheme.onSurfaceVariant)
                        val date = row.optString("created_at").takeUnless { it == "null" }.orEmpty()
                        if (date.isNotBlank()) Text(date.take(19).replace('T',' '),style=MaterialTheme.typography.bodySmall)
                        Text(uiText(com.example.R.string.ui_show_receipt), color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
    receipt?.let { ReceiptDetailsDialog(it) { receipt = null } }
}

@Composable internal fun ReceiptDetailsDialog(receipt: JSONObject, close: () -> Unit) {
    AlertDialog(onDismissRequest = close,title = { Text(uiText(com.example.R.string.ui_transaction_receipt)) },text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val name = receipt.publicAccountName("account_name").takeUnless { it == "null" }.orEmpty()
            if (name.isNotBlank()) Text(name)
            Text(if (receipt.has("amount_cents") && !receipt.isNull("amount_cents")) usd(receipt.optLong("amount_cents")) else uiText(com.example.R.string.ui_amount_unavailable),
                style=MaterialTheme.typography.titleMedium)
            Text(localizedAppNotice(operationLabel(receipt.optString("status"))))
            listOf("id" to "رقم العملية", "reference" to "مرجع العملية").forEach { (key,label) ->
                val value = receipt.optString(key).takeUnless { it == "null" }.orEmpty()
                if (value.isNotBlank()) {
                    Text(label,style=MaterialTheme.typography.labelMedium)
                    Text(value,style=MaterialTheme.typography.bodySmall.copy(textDirection=TextDirection.Ltr))
                }
            }
            val notice = receipt.optString("receipt_notice").takeUnless { it == "null" }.orEmpty()
            if (notice.isNotBlank()) Text(notice,style=MaterialTheme.typography.bodySmall)
        }
    },confirmButton = { TextButton(close) { Text(uiText(com.example.R.string.ui_close)) } })
}

@Composable internal fun BlockedAccountRow(name: String, enabled: Boolean, onUnblock: () -> Unit) {
    ReferenceCard {
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(name.ifBlank { "حساب" },style=MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick=onUnblock,enabled=enabled,
                modifier=Modifier.align(Alignment.End).heightIn(min=48.dp)) { Text(uiText(com.example.R.string.ui_unblock)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun BlockedAccounts(api: LayaliApi, back: () -> Unit) {
    var rows by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var revision by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var unblockBusy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(revision) {
        loading=true; error=""
        try { rows=api.request("/api/blocks").platformItems() }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error=commerceError(e) }
        finally { loading=false }
    }
    Scaffold(topBar = { PlatformPageBar("الحسابات المحظورة",loading || unblockBusy,back){revision++} }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if (loading || unblockBusy || error.isNotBlank() || rows.isEmpty()) item {
                PlatformListStatus(loading || unblockBusy,error,rows.isEmpty(),"لا توجد حسابات محظورة."){revision++}
            }
            items(rows,key={it.optInt("id")}) { row ->
                BlockedAccountRow(row.publicAccountName("name"),enabled=!loading&&!unblockBusy) {
                    if (!loading && !unblockBusy) {
                        unblockBusy=true; error=""
                        scope.launch {
                            try {
                                api.request("/api/blocks","POST",JSONObject().put("user_id",row.optInt("id")).put("blocked",false))
                                loading=true; revision++
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { error=commerceError(e) }
                            finally { unblockBusy=false }
                        }
                    }
                }
            }
        }
    }
}
