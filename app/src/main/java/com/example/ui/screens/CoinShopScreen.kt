package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.platform.LocalUriHandler
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.rounded.Toll
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import com.example.data.api.LayaliApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.math.BigDecimal
import java.time.Instant

private data class StorePackage(val coins:Int,val bonusPoints:Int){ val id:String get()="pack_$coins" }
private data class StorePaymentMethod(val code:String,val name:String,val description:String,val icon:ImageVector,val enabled:Boolean)

private fun manualMethods(info:JSONObject) = listOf(
    StorePaymentMethod("banktr","حوالة بنكية","تحويل إلى حساب Luay Elomar وإرفاق الإيصال",Icons.Rounded.AccountBalanceWallet,info.optBoolean("banktr_enabled")),
    StorePaymentMethod("shamcash","شام كاش","تحويل إلى الحساب وإرفاق الإيصال",Icons.Rounded.AccountBalanceWallet,info.optBoolean("shamcash_enabled")),
    StorePaymentMethod("syriatelcash","سيريتيل كاش","تحويل بالليرة السورية وإرفاق الإيصال",Icons.Rounded.Smartphone,info.optBoolean("syriatel_cash_enabled")),
    StorePaymentMethod("usdt","تحويل USDT يدوي","شبكة BNB Smart Chain · BEP20",Icons.Rounded.Payments,
        info.optString("currency")=="USDT" && info.optString("network").contains("BEP20",ignoreCase=true) &&
            Regex("0x[0-9a-fA-F]{40}").matches(info.optString("address")))
)

private fun storePackages(info:JSONObject):List<StorePackage>{
    val detailed=info.optJSONArray("packages")
    if(detailed!=null)return (0 until detailed.length()).mapNotNull{ i ->
        val row=detailed.optJSONObject(i)?:return@mapNotNull null
        val coins=row.optInt("coins")
        if(coins>=100)StorePackage(coins,row.optInt("bonus_points").coerceAtLeast(0))else null
    }
    val legacy=info.optJSONArray("packages_cents")?:return emptyList()
    return (0 until legacy.length()).mapNotNull{i->
        legacy.optInt(i).takeIf{it>=100}?.let{StorePackage(it,0)}
    }
}


@Suppress("UNUSED_PARAMETER") // Retained for compatibility; internal ledger conversion is not a sale price.
@Composable
internal fun CoinPackage(coins:Int,bonus:Int,dollars:String,selected:Boolean,badge:String?, enabled:Boolean = true,choose:()->Unit){
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick=choose, enabled=enabled,
        modifier=Modifier.fillMaxWidth().testTag("pack_$coins")
            .semantics { this.selected = selected },
        shape=RoundedCornerShape(24.dp),
        color=if (selected) colors.primaryContainer else colors.surface,
        contentColor=if (selected) colors.onPrimaryContainer else colors.onSurface,
        shadowElevation=if(selected)3.dp else 0.dp,
        border=BorderStroke(if(selected)1.5.dp else 1.dp,
            if(selected)colors.primary else colors.outlineVariant)
    ){
        Column(
            modifier=Modifier.fillMaxWidth().heightIn(min=158.dp).padding(horizontal=9.dp,vertical=12.dp),
            horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(6.dp)
        ){
            RelaxiaCoin(Modifier.size(56.dp))
            Text(java.text.NumberFormat.getIntegerInstance(java.util.Locale.US).format(coins)+" كوين",
                style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
            if(bonus>0) Text("+${java.text.NumberFormat.getIntegerInstance(java.util.Locale.US).format(bonus)} نقطة ترويجية",
                style=MaterialTheme.typography.bodySmall,textAlign=TextAlign.Center)
            if(badge!=null) Text(badge,style=MaterialTheme.typography.labelMedium,textAlign=TextAlign.Center)
            Surface(color=colors.primary,contentColor=colors.onPrimary,shape=RoundedCornerShape(18.dp)){
                Text("اختيار الباقة",Modifier.padding(horizontal=9.dp,vertical=7.dp),
                    style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CoinShopScreen(api:LayaliApi, back:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var invoiceUrl by rememberSaveable{mutableStateOf("")}
    var checkoutUrl by rememberSaveable{mutableStateOf("")}
    var checkoutProvider by rememberSaveable{mutableStateOf("")}
    var info by remember{mutableStateOf(JSONObject())}
    var balance by remember{mutableStateOf<Long?>(null)}
    var rows by remember{mutableStateOf<List<JSONObject>>(emptyList())}
    var selected by rememberSaveable{mutableIntStateOf(1000)}
    var showPaymentSheet by rememberSaveable{mutableStateOf(false)}
    var quoteText by rememberSaveable{mutableStateOf("")}
    var submittedId by rememberSaveable { mutableStateOf("") }
    var submittedStatus by rememberSaveable { mutableStateOf("pending") }
    var submittedAmount by rememberSaveable { mutableLongStateOf(0L) }
    var showOrders by rememberSaveable { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    var receipt by rememberSaveable{mutableStateOf("")}
    var preview by remember{mutableStateOf("")}
    var reference by rememberSaveable{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    var catalogLoaded by remember { mutableStateOf(false) }
    var catalogError by remember { mutableStateOf(false) }
    var note by remember{mutableStateOf("")}
    val quote=remember(quoteText){if(quoteText.isBlank())null else runCatching{JSONObject(quoteText)}.getOrNull()}
    val packages=remember(info){storePackages(info)}
    val methods=remember(info){manualMethods(info)}
    var quoteSeconds by remember{mutableLongStateOf(0L)}
    LaunchedEffect(quoteText){
        val quotation=quote ?: return@LaunchedEffect
        val expiry=runCatching{Instant.parse(quotation.getString("expires_at")).toEpochMilli()}.getOrDefault(0L)
        val clockOffset=quotation.optLong("server_now_ms",System.currentTimeMillis())-System.currentTimeMillis()
        while(true){
            quoteSeconds=((expiry-System.currentTimeMillis()-clockOffset+999L)/1000L).coerceAtLeast(0L)
            if(quoteSeconds<=0L)break
            delay(1000)
        }
    }
    suspend fun reload(){
        val updated=try { api.request("/api/payment-info") }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { catalogError=true; throw e }
        info=updated
        catalogLoaded=true
        catalogError=false
        balance=api.request("/api/wallet").optLong("available_cents")
        val a=api.request("/api/topups").optJSONArray("items")
        rows=if(a==null)emptyList()else(0 until a.length()).map{a.getJSONObject(it)}
    }
    fun perform(block:suspend()->Unit){if(busy)return;busy=true;note="";scope.launch{try{block()}catch(e:CancellationException){throw e}catch(e:Exception){note=commerceError(e)}finally{busy=false}}}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->if(uri!=null)perform{val r=api.upload(context,uri,"receipt");receipt=r.getString("id");preview=r.getString("url");note="تم رفع الإيصال."}}
    LaunchedEffect(Unit){busy=true;try{reload()}catch(e:CancellationException){throw e}catch(e:Exception){note=commerceError(e)}finally{busy=false}}
    LaunchedEffect(quoteText, submittedId, showOrders) { scrollState.scrollTo(0) }

    val showSelection=!showOrders && quote==null && submittedId.isBlank()
    if(checkoutUrl.isNotBlank()){
        PaymentCheckoutScreen(url=checkoutUrl,provider=checkoutProvider,
            onClose={checkoutUrl=""},
            onCheck={checkoutUrl="";perform{
                val q=quote
                if(q!=null){
                    val rail=checkoutProvider
                    val route=if(rail=="stripe")"/api/stripe/status/"else"/api/nowpayments/status/"
                    val state=api.request(route+q.getString("id"))
                    if(state.optBoolean("credited")){
                        quoteText="";invoiceUrl="";reload()
                        note="تم تأكيد الدفع وإضافة الكوينز بنجاح."
                    }else{
                        note="عملية الدفع بانتظار تأكيد بوابة الدفع. لا يُضاف الرصيد قبل التحقق."
                    }
                }
            }}
        )
        return
    }
    Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background,contentColor=MaterialTheme.colorScheme.onSurface){
        Box(Modifier.fillMaxSize().safeDrawingPadding()){
            Column(Modifier.fillMaxSize().imePadding().verticalScroll(scrollState)
                .padding(horizontal=18.dp)
                .padding(top=12.dp,bottom=28.dp),
                verticalArrangement=Arrangement.spacedBy(14.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=back,enabled=!busy) { Icon(Icons.Rounded.ArrowForward,"رجوع") }
            Text(if (quote==null) "متجر الكوينز" else "إتمام الشحن", style=MaterialTheme.typography.titleLarge, fontWeight=FontWeight.Bold)
        }
        Surface(shape=RoundedCornerShape(24.dp),shadowElevation=2.dp,color=MaterialTheme.colorScheme.surface,border=BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant)){
            Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
                RelaxiaCoin(Modifier.size(if (showSelection) 58.dp else 30.dp))
                Spacer(Modifier.width(10.dp))
                Column{
                    Text("رصيدك الحالي",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if(balance==null)"—"else java.text.NumberFormat.getIntegerInstance(java.util.Locale.US).format(balance)+" كوين",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            val chipColors=FilterChipDefaults.filterChipColors(
                containerColor=MaterialTheme.colorScheme.surface,
                labelColor=MaterialTheme.colorScheme.onSurfaceVariant,
                selectedContainerColor=MaterialTheme.colorScheme.primaryContainer,
                selectedLabelColor=MaterialTheme.colorScheme.onSurface
            )
            FilterChip(!showOrders,{showOrders=false},label={Text("شراء كوينز")},colors=chipColors)
            FilterChip(showOrders,{showOrders=true},label={Text("طلباتي")},colors=chipColors)
        }
        if(!showOrders && submittedId.isBlank() && quote!=null) Text("أكمل عملية الدفع",style=MaterialTheme.typography.titleMedium,color=MaterialTheme.colorScheme.onSurface)
        if(!showSelection) Text("النقاط الترويجية منفصلة وغير قابلة للسحب.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        if(note.isNotBlank() && !(showSelection && catalogError))Text(note,color=MaterialTheme.colorScheme.primary)
        if(busy && (!showSelection || catalogLoaded))LuxuryLoadingStatus("جارٍ تحديث الطلب")
        if(submittedId.isNotBlank()) {
            PurchaseStatusCard(submittedId,submittedAmount,submittedStatus)
            OutlinedButton(onClick={perform{reload();rows.firstOrNull{it.optString("id")==submittedId}?.let{submittedStatus=it.optString("status")}}},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("تحديث حالة الطلب")}
            TextButton(onClick={submittedId="";showOrders=true}){Text("عرض جميع طلباتي")}
            if(submittedStatus!="pending")TextButton(onClick={submittedId="";showOrders=false}){Text("شراء رصيد جديد")}
        } else if(!showOrders && quote==null){
            when {
                !catalogLoaded && !catalogError -> LuxuryLoadingStatus("جارٍ تحميل الباقات")
                catalogError -> {
                    ReferenceEmpty(Icons.Rounded.CloudOff, "تعذّر تحديث الباقات", "تحقّق من اتصالك ثم أعد المحاولة.")
                    OutlinedButton(onClick={perform{reload()}},enabled=!busy){Text("إعادة المحاولة")}
                }
                packages.isEmpty() -> ReferenceEmpty(Icons.Rounded.Toll, "لا توجد باقات متاحة", "ستظهر هنا الباقات عندما تتوفر.")
            }
            if(packages.isNotEmpty() && !catalogError) {
            Text("باقات الكوينز",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
            Text("اختر الباقة أولًا. يظهر المبلغ بعملة طريقة الدفع في عرض السعر.",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)

            val maxBonus=packages.maxOfOrNull{it.bonusPoints}?:0
            BoxWithConstraints(Modifier.fillMaxWidth()){
                val fontScale=androidx.compose.ui.platform.LocalDensity.current.fontScale
                val columns=when { maxWidth >= 540.dp && fontScale < 1.35f -> 3; maxWidth >= 272.dp && fontScale < 1.45f -> 2; else -> 1 }
                Column(verticalArrangement=Arrangement.spacedBy(9.dp)){
                    packages.chunked(columns).forEach{line->
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)){
                            line.forEach{option->
                                val badge=if(option.bonusPoints>0&&option.bonusPoints==maxBonus)"أكبر مكافأة" else null
                                Box(Modifier.weight(1f)){
                                    CoinPackage(
                                        coins=option.coins,bonus=option.bonusPoints,
                                        dollars=BigDecimal.valueOf(option.coins.toLong(),2).toPlainString(),
                                        selected=selected==option.coins,badge=badge,enabled=!busy
                                    ){if (!busy) { selected=option.coins; showPaymentSheet=true }}
                                }
                            }
                            repeat(columns-line.size){Spacer(Modifier.weight(1f))}
                        }
                    }
                }
            }
            if (maxBonus > 0) Text("النقاط الترويجية منفصلة عن الكوينز وغير قابلة للسحب.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }else if(!showOrders && quote!=null){
            Text("${quote.optInt("amount_cents")} كوين" + if(quote.optInt("bonus_cents")>0) " · +${quote.optInt("bonus_cents")} نقطة ترويجية" else "",fontSize=20.sp,fontWeight=FontWeight.Bold)
            Text(
                if(quoteSeconds>0L)"صلاحية عرض السعر: %02d:%02d".format(quoteSeconds/60,quoteSeconds%60)
                else "انتهت صلاحية عرض السعر. إن لم تدفع، اطلب عرضًا جديدًا. إن دفعت بالفعل، أكمل إرسال الإثبات للمراجعة.",
                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text("المطلوب: ${quote.optString("payment_amount")} ${quote.optString("payment_currency")}",style=MaterialTheme.typography.titleLarge)
            val rail=quote.optString("method")
            if (rail in setOf("stripe", "nowpayments")) {
                val viaStripe = rail == "stripe"
                OutlinedButton(onClick={perform{
                    val route=if(viaStripe)"/api/stripe/status/"else"/api/nowpayments/status/"
                    val result=api.request(route+quote.getString("id"))
                    if(result.optBoolean("credited")){
                        quoteText="";invoiceUrl="";reload();note="تم تأكيد الدفع وإضافة الرصيد."
                    }else if(result.optBoolean("review_required")){
                        note="العملية قيد المراجعة المالية. لم نؤكد إضافة رصيد جديد."
                    }else note="الدفع بانتظار تأكيد البوابة. لا يمكن إضافة الكوينز قبل التحقق."
                }},enabled=!busy&&invoiceUrl.isNotBlank(),modifier=Modifier.fillMaxWidth()){
                    Text("التحقق من الدفع وتحديث الرصيد")
                }
            } else {
            Text(if(rail=="usdt")"USDT على BEP20 فقط"else if(rail=="banktr") "المستفيد: ${quote.optString("beneficiary")}" else if(rail=="syriatelcash")"استلام عبر سيريتيل كاش"else"استلام عبر شام كاش",fontWeight=FontWeight.Bold)
            Surface(color=Color.White,shape=RoundedCornerShape(24.dp)) { ReferenceImage(quote.optString("qr_url"),Modifier.fillMaxWidth().height(128.dp).padding(16.dp),contentScale=androidx.compose.ui.layout.ContentScale.Fit) }
            Text(quote.optString("destination"),style=MaterialTheme.typography.bodyMedium.copy(textDirection=androidx.compose.ui.text.style.TextDirection.Ltr))
            OutlinedButton(onClick={(context.getSystemService(Context.CLIPBOARD_SERVICE)as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Relaxia payment",quote.optString("destination")));note="تم نسخ بيانات الاستلام."}){Text("نسخ بيانات الاستلام")}
            if(rail=="shamcash"&&info.optString("shamcash_instructions").isNotBlank())Text(info.optString("shamcash_instructions"))
            OutlinedTextField(reference,{reference=it.trim()},label={Text(if(rail=="usdt")"رقم المعاملة TxID"else"رقم إشعار الدفع")},modifier=Modifier.fillMaxWidth())
            Text(if(rail=="usdt")"أدخل TxID كاملًا: 64 حرفًا أو رقمًا من إيصال التحويل."else"أدخل رقم إشعار التحويل كما يظهر في الإيصال.",style=MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick={picker.launch("image/*")},enabled=!busy){Text(if(receipt.isBlank())"رفع صورة إثبات الدفع"else"استبدال الإيصال")}
            if(preview.isNotBlank())ReferenceImage(preview,Modifier.fillMaxWidth().height(150.dp))
            Text("الرصيد يضاف بعد تحقق المسؤول من وصول المبلغ فعليًا. صورة الإيصال وحدها لا تكفي.",fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick={perform{val result=api.request("/api/topups","POST",JSONObject().put("quote_id",quote.getString("id")).put("transaction_hash",reference).put("receipt_id",receipt));submittedId=result.getString("id");submittedStatus=result.optString("status","pending");submittedAmount=quote.optLong("amount_cents");quoteText="";receipt="";reference="";preview="";showOrders=true;try{reload()}catch(e:CancellationException){throw e}catch(e:Exception){note="تم استلام الطلب. تعذّر تحديث القائمة؛ يمكنك تحديث الحالة لاحقًا."}}},enabled=!busy&&receipt.isNotBlank()&&validPaymentReference(rail,reference),modifier=Modifier.fillMaxWidth().height(52.dp)){Text(if(busy)"جارٍ تقديم الطلب…"else"تقديم طلب الشراء")}
            }
            TextButton(onClick={quoteText=""},enabled=!busy){Text("العودة إلى الباقات")}
        }
        if(showOrders && submittedId.isBlank()) {
            Text("طلبات الشراء",style=MaterialTheme.typography.titleLarge)
            OutlinedButton(onClick={perform{reload()}},enabled=!busy){Text("تحديث الطلبات")}
            if(rows.isEmpty()&&!busy)Text("لا توجد طلبات شراء حتى الآن.",color=MaterialTheme.colorScheme.onSurfaceVariant)
            rows.forEach { r ->
                PurchaseStatusCard(r.optString("id"),r.optLong("amount_cents"),r.optString("status"),r.optString("review_note"))
            }
        }
            } // scrolling content
        } // safeDrawingPadding box
    }
    if(showPaymentSheet && !showOrders && quote==null && submittedId.isBlank()){
        ModalBottomSheet(onDismissRequest={showPaymentSheet=false},shape=RoundedCornerShape(topStart=32.dp,topEnd=32.dp),
            containerColor=MaterialTheme.colorScheme.background, contentColor=MaterialTheme.colorScheme.onBackground){
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal=16.dp).padding(bottom=24.dp),
                verticalArrangement=Arrangement.spacedBy(13.dp)
            ){
                Text("اختر وسيلة الدفع",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                val chosen=packages.firstOrNull{it.coins==selected}
                Surface(modifier=Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.primaryContainer,
                    contentColor=MaterialTheme.colorScheme.onPrimaryContainer,shape=RoundedCornerShape(24.dp)){
                    Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                        Text("${java.text.NumberFormat.getIntegerInstance(java.util.Locale.US).format(selected)} كوين",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                        Text("الباقة المختارة: $selected كوين",style=MaterialTheme.typography.bodySmall)
                        if((chosen?.bonusPoints?:0)>0)Text("+${chosen?.bonusPoints} نقطة ترويجية إضافية",color=MaterialTheme.colorScheme.primary)
                    }
                }
                Text("الدفع اليدوي",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                methods.forEach { option ->
                    OutlinedCard(onClick = {
                        perform {
                            val selectedQuote = api.request("/api/topup-quotes", "POST", JSONObject()
                                .put("method", option.code).put("amount_cents", selected))
                            quoteText = selectedQuote.toString()
                            receipt = ""; reference = ""; preview = ""; invoiceUrl = ""
                            showPaymentSheet = false

                        }
                    }, enabled = !busy && option.enabled, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                        colors=CardDefaults.outlinedCardColors(containerColor=MaterialTheme.colorScheme.surface,
                            disabledContainerColor=MaterialTheme.colorScheme.surfaceVariant)) {
                        Row(Modifier.fillMaxWidth().heightIn(min=68.dp).padding(12.dp),
                            horizontalArrangement=Arrangement.spacedBy(12.dp), verticalAlignment=Alignment.CenterVertically) {
                            Surface(shape=RoundedCornerShape(14.dp),color=MaterialTheme.colorScheme.primaryContainer) {
                                Icon(option.icon,null,Modifier.padding(10.dp).size(24.dp),tint=MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(option.name, style=MaterialTheme.typography.titleSmall, fontWeight=FontWeight.Bold,
                                    color=MaterialTheme.colorScheme.onSurface)
                                Text(if (option.enabled) option.description else "بانتظار تفعيل بيانات الاستلام",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (note.isNotBlank()) Text(note, color = MaterialTheme.colorScheme.error)
                if (busy) CircularProgressIndicator()
                else TextButton(onClick = { perform { reload() } }) { Text("تحديث طرق الدفع") }
                HorizontalDivider()
                Text("بوابات الدفع الإلكتروني",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                listOf("فيزا / ماستركارد" to Icons.Rounded.CreditCard, "العملات الرقمية" to Icons.Rounded.Payments).forEach { (label, icon) ->
                    OutlinedCard(modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(22.dp),
                        colors=CardDefaults.outlinedCardColors(containerColor=MaterialTheme.colorScheme.surfaceVariant)) {
                        Row(Modifier.fillMaxWidth().heightIn(min=64.dp).padding(12.dp),
                            horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                            Surface(shape=RoundedCornerShape(14.dp),color=MaterialTheme.colorScheme.surface) {
                                Icon(icon,null,Modifier.padding(10.dp).size(22.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                                Text(label,style=MaterialTheme.typography.titleSmall,color=MaterialTheme.colorScheme.onSurface)
                                Text("قريبًا",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }


            }
        }
    }
}

internal fun validPaymentReference(method: String, value: String): Boolean =
    if(method=="usdt") Regex("[0-9a-fA-F]{64}").matches(value.trim().removePrefix("0x").removePrefix("0X"))
    else Regex("[A-Za-z0-9_-]{4,80}").matches(value.trim())

@Composable
internal fun PurchaseStatusCard(id: String, amount: Long, status: String, reason: String = "") {
    ReferenceCard {
        Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(when(status){"approved"->"تمت إضافة الرصيد";"rejected"->"الطلب مرفوض";else->"تم تقديم الطلب، انتظر قليلًا"},style=MaterialTheme.typography.titleLarge)
            Text("$amount كوين",style=MaterialTheme.typography.titleMedium)
            Text("رقم الطلب: ${id.take(8)}",style=MaterialTheme.typography.bodySmall)
            Text(when(status){"approved"->"تم تأكيد الدفع وإضافة الرصيد إلى محفظتك.";"rejected"->reason.ifBlank{"راجع بيانات التحويل أو تواصل مع الدعم."};else->"طلبك قيد المراجعة. يمكنك متابعة حالته هنا؛ لا تُعد إرسال التحويل نفسه."},style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
