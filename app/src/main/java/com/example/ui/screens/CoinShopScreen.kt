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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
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
    StorePaymentMethod("banktr","حوالة بنكية","تحويل إلى الحساب المحدد في عرض السعر وإرفاق الإيصال",Icons.Rounded.AccountBalanceWallet,info.optBoolean("banktr_enabled")),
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


/** Original vector artwork inspired by the merchant's approved golden coin illustration. */
@Composable
internal fun StoreGoldCoins(modifier:Modifier=Modifier,coins:Int=100){
    Canvas(modifier){
        val w=size.width;val h=size.height
        val unit=minOf(w,h)/100f
        val gold=Brush.linearGradient(listOf(Color(0xFFFFF1AF),Color(0xFFF9C95F),Color(0xFFE79A24),Color(0xFFBA7514)))
        val rim=Brush.linearGradient(listOf(Color(0xFFFFF9D9),Color(0xFFFFD36F),Color(0xFFE49B27),Color(0xFF9C5911)))
        fun stack(x:Float,y:Float,diameter:Float,levels:Int){
            val rx=diameter*unit;val ry=diameter*.37f*unit
            for(i in 0 until levels){
                val top=Offset(x*unit-rx/2f,(y-i*diameter*.12f)*unit)
                drawOval(Color(0xFFB57A28),topLeft=top+Offset(0f,2f*unit),size=Size(rx,ry+3f*unit))
                drawOval(Brush.linearGradient(listOf(Color(0xFFFFEBA2),Color(0xFFF8C35A),Color(0xFFE69D32)), start=top,end=top+Offset(rx,ry)),topLeft=top,size=Size(rx,ry))
                drawOval(Color(0xFFFEEBA1),topLeft=top+Offset(2f*unit,1.2f*unit),size=Size(rx-4f*unit,ry-2.4f*unit),style=Stroke(1.4f*unit))
                drawOval(Color(0xFFB77A22),topLeft=top+Offset(5f*unit,3f*unit),size=Size(rx-10f*unit,ry-6f*unit),style=Stroke(.8f*unit))
                // Slim edge highlight makes each coin distinct even in the tall stacks.
                drawArc(Color(0xFFFFD982),0f,180f,false,topLeft=top+Offset(0f,1.5f*unit),size=Size(rx,ry+1.1f*unit),style=Stroke(1f*unit))
            }
        }
        fun face(x:Float,y:Float,diameter:Float){
            val center=Offset(x*unit,y*unit);val radius=diameter*unit/2f
            drawCircle(Color(0x220D1525),radius+2f*unit,center+Offset(1f*unit,4f*unit))
            drawCircle(Color(0xFFAF721E),radius,center+Offset(1.5f*unit,2.6f*unit))
            drawCircle(rim,radius,center)
            drawCircle(Color(0xFFFFECA5),radius*.88f,center,style=Stroke(2f*unit))
            drawCircle(gold,radius*.77f,center)
            drawCircle(Color(0xFFD5952A),radius*.69f,center,style=Stroke(.8f*unit))
            val p=Path().apply{
                moveTo(center.x,center.y-radius*.59f)
                quadraticBezierTo(center.x-radius*.12f,center.y-radius*.16f,center.x-radius*.59f,center.y)
                quadraticBezierTo(center.x-radius*.12f,center.y+radius*.16f,center.x,center.y+radius*.59f)
                quadraticBezierTo(center.x+radius*.12f,center.y+radius*.16f,center.x+radius*.59f,center.y)
                quadraticBezierTo(center.x+radius*.12f,center.y-radius*.16f,center.x,center.y-radius*.59f);close()
            }
            drawPath(p,Color(0xFFAC6F17),style=Stroke(1.2f*unit))
            drawPath(p,Brush.linearGradient(listOf(Color(0xFFFFFAE0),Color(0xFFFFCA55))))
            // Tiny specular highlight on the minted rim.
            drawCircle(Color(0xFFFFF7CB),1.7f*unit,center+Offset(radius*.54f,-radius*.72f))
        }
        when {
            coins<200 -> face(50f,49f,84f)
            coins<1000 -> {stack(65f,63f,46f,5);face(31f,72f,43f)}
            coins<3500 -> {stack(50f,54f,43f,5);stack(23f,74f,36f,3);stack(77f,74f,38f,3);face(50f,78f,40f)}
            else -> {stack(51f,47f,39f,7);stack(21f,68f,37f,4);stack(79f,68f,37f,4);face(17f,83f,28f);face(56f,80f,41f);face(85f,84f,26f)}
        }
    }
}

private fun coinNumber(value:Long)=java.text.NumberFormat.getIntegerInstance(java.util.Locale.US).format(value)

@Suppress("UNUSED_PARAMETER") // dollars is not an actual quote; only server coins/points are displayed.
@Composable
internal fun CoinPackage(coins:Int,bonus:Int,dollars:String,selected:Boolean,badge:String?, enabled:Boolean = true,choose:()->Unit){
    val colors=MaterialTheme.colorScheme
    Surface(onClick=choose,enabled=enabled,
        modifier=Modifier.fillMaxWidth().testTag("pack_$coins").semantics{this.selected=selected},
        shape=RoundedCornerShape(18.dp),color=colors.surface,
        contentColor=colors.onSurface,shadowElevation=if(selected)2.dp else 0.dp,
        border=BorderStroke(if(selected)1.5.dp else 1.dp,if(selected)colors.primary else colors.outlineVariant)){
        Column(Modifier.fillMaxWidth().heightIn(min=108.dp).padding(10.dp),
            verticalArrangement=Arrangement.spacedBy(7.dp)){
            Row(Modifier.fillMaxWidth().heightIn(min=40.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(5.dp)){
                Text(uiText(com.example.R.string.ui_coin_count, coinNumber(coins.toLong())),Modifier.weight(1f),
                    style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.ExtraBold,
                    maxLines=2,overflow=TextOverflow.Clip)
                StoreGoldCoins(Modifier.size(35.dp),coins)
            }
            Text(if(bonus>0)"+"+coinNumber(bonus.toLong())+" نقطة" else "السعر بعد الاختيار",
                style=MaterialTheme.typography.labelSmall,
                color=if(bonus>0)colors.primary else colors.onSurfaceVariant)
            Surface(color=if(enabled)colors.primary else colors.surfaceVariant,
                contentColor=if(enabled)colors.onPrimary else colors.onSurfaceVariant,
                shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().heightIn(min=34.dp)){
                Box(contentAlignment=Alignment.Center,modifier=Modifier.padding(horizontal=4.dp,vertical=6.dp)){
                    Text(uiText(com.example.R.string.ui_select_package),style=MaterialTheme.typography.labelMedium,
                        fontWeight=FontWeight.Bold,textAlign=TextAlign.Center,maxLines=1)
                }
            }
        }
    }
}

/** Unified Royal Blue balance presentation. Gold is decorative coin identity,
 * never a price, balance, discount, or eligibility signal. */
@Composable
internal fun RoyalWalletBalanceCard(
    available:Long?,expanded:Boolean=true,loading:Boolean=false,
    reserved:Long?=null,promotional:Long?=null
){
    val colors=MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Surface(shape=RoundedCornerShape(22.dp),color=Color(0xFF173D8C),contentColor=Color.White,
            modifier=Modifier.fillMaxWidth()){
            Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Color(0xFF214EA9),Color(0xFF143675))))
                .padding(horizontal=14.dp,vertical=if(expanded)14.dp else 10.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    Text(uiText(com.example.R.string.ui_available_balance),style=MaterialTheme.typography.labelLarge,color=Color(0xFFE4EEFF))
                    Text(available?.let{coinNumber(it)+" كوين"}?:"غير متاح الآن",
                        style=if(expanded)MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                        fontWeight=FontWeight.ExtraBold,color=Color.White)
                    Text(when{
                        loading->"جارٍ تحديث الرصيد…"
                        available!=null->"قيمة محدثة من الخادم"
                        else->"تعذّر عرض الرصيد"
                    },style=MaterialTheme.typography.labelSmall,color=Color(0xFFDCE8FF))
                }
                StoreGoldCoins(Modifier.size(if(expanded)54.dp else 40.dp),coins=1800)
            }
        }
        if(reserved!=null||promotional!=null){
            val metrics=listOfNotNull(
                reserved?.let{Triple("المبلغ المحجوز",coinNumber(it)+" كوين","")},
                promotional?.let{Triple("نقاط ترويجية",coinNumber(it),"غير قابلة للسحب")}
            )
            BoxWithConstraints(Modifier.fillMaxWidth()){
                val inline=metrics.size==2&&maxWidth>=270.dp&&androidx.compose.ui.platform.LocalDensity.current.fontScale<1.3f
                if(inline)Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    metrics.forEach{(label,value,subtitle)->WalletMetric(label,value,subtitle,Modifier.weight(1f).fillMaxHeight())}
                }else Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                    metrics.forEach{(label,value,subtitle)->WalletMetric(label,value,subtitle)}
                }
            }
        }
    }
}

@Composable
private fun WalletMetric(label:String,value:String,subtitle:String,modifier:Modifier=Modifier){
    val colors=MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth(),shape=RoundedCornerShape(15.dp),color=colors.surface,
        border=BorderStroke(1.dp,colors.outlineVariant)){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
            Text(label,style=MaterialTheme.typography.labelMedium,color=colors.onSurfaceVariant)
            Text(value,style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold)
            if(subtitle.isNotBlank())Text(subtitle,style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun StorePillTabs(showOrders:Boolean,onSelect:(Boolean)->Unit){
    val colors=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)){
        listOf(false,true).forEach{orders->
            val active=showOrders==orders
            Surface(onClick={onSelect(orders)},modifier=Modifier.weight(1f).semantics{selected=active},
                shape=RoundedCornerShape(14.dp),color=if(active)colors.primary else colors.surfaceVariant,
                contentColor=if(active)colors.onPrimary else colors.onSurfaceVariant){
                Box(Modifier.heightIn(min=44.dp).padding(horizontal=6.dp,vertical=7.dp),contentAlignment=Alignment.Center){
                    Text(if(orders)uiText(com.example.R.string.ui_retail_redeem) else uiText(com.example.R.string.ui_buy_coins),fontWeight=FontWeight.Bold,style=MaterialTheme.typography.labelLarge)
                }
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
    var directQuote by rememberSaveable{mutableStateOf("")}
    var directPayment by rememberSaveable{mutableStateOf("")}
    var info by remember{mutableStateOf(JSONObject())}
    var balance by remember{mutableStateOf<Long?>(null)}
    var rows by remember{mutableStateOf<List<JSONObject>>(emptyList())}
    var selected by rememberSaveable{mutableIntStateOf(0)}
    var showPaymentSheet by rememberSaveable{mutableStateOf(false)}
    var quoteText by rememberSaveable{mutableStateOf("")}
    var submittedId by rememberSaveable { mutableStateOf("") }
    var submittedStatus by rememberSaveable { mutableStateOf("pending") }
    var submittedAmount by rememberSaveable { mutableLongStateOf(0L) }
    var showOrders by rememberSaveable { mutableStateOf(false) }
    var retailCode by remember { mutableStateOf("") }
    var retailSuccessCoins by remember { mutableStateOf<Long?>(null) }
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
    val chosenPackage=packages.firstOrNull{it.coins==selected}
    var quoteSeconds by remember{mutableStateOf<Long?>(null)}
    LaunchedEffect(quoteText){
        quoteSeconds=null
        val quotation=quote ?: return@LaunchedEffect
        val expiry=runCatching{Instant.parse(quotation.getString("expires_at")).toEpochMilli()}.getOrNull()?:return@LaunchedEffect
        val clockOffset=quotation.optLong("server_now_ms",System.currentTimeMillis())-System.currentTimeMillis()
        while(true){
            val remaining=((expiry-System.currentTimeMillis()-clockOffset+999L)/1000L).coerceAtLeast(0L)
            quoteSeconds=remaining
            if(remaining<=0L)break
            delay(1000)
        }
    }
    suspend fun reload(){
        balance=null
        val updated=try { api.request("/api/payment-info") }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { catalogError=true; throw e }
        info=updated
        catalogLoaded=true
        catalogError=false
        balance=api.request("/api/wallet").optLong("available_cents",-1).takeIf{it>=0}
        val a=api.request("/api/topups").optJSONArray("items")
        rows=if(a==null)emptyList()else(0 until a.length()).map{a.getJSONObject(it)}
    }
    fun perform(block:suspend()->Unit){if(busy)return;busy=true;note="";scope.launch{try{block()}catch(e:CancellationException){throw e}catch(e:Exception){note=commerceError(e)}finally{busy=false}}}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->if(uri!=null)perform{val r=api.upload(context,uri,"receipt");receipt=r.getString("id");preview=r.getString("url");note="تم رفع الإيصال."}}
    LaunchedEffect(Unit){busy=true;try{reload()}catch(e:CancellationException){throw e}catch(e:Exception){note=commerceError(e)}finally{busy=false}}
    LaunchedEffect(quoteText, submittedId, showOrders) { scrollState.scrollTo(0) }

    val showSelection=!showOrders && quote==null && submittedId.isBlank()
    if(directPayment.isNotBlank()){
        NativeUsdtTopupScreen(api,initialQuote=directQuote,initialPayment=directPayment){directQuote="";directPayment="";perform{reload()}}
        return
    }
    if(checkoutUrl.isNotBlank()){
        PaymentCheckoutScreen(url=checkoutUrl,provider=checkoutProvider,
            onClose={checkoutUrl=""},
            onCheck={checkoutUrl="";perform{
                val q=quote
                if(q!=null){
                    val rail=checkoutProvider
                    val route=if(rail=="stripe")"/api/stripe/status/"else"/api/nowpayments/status/"
                    val state=api.request(route+q.getString("id"))
                    if(gatewayReviewNeeded(state)){
                        note="العملية قيد المراجعة المالية. لا تُعد الدفع قبل التحقق."
                    }else if(gatewayCreditConfirmed(state)){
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
                verticalArrangement=Arrangement.spacedBy(10.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=back,enabled=!busy) { Icon(Icons.Rounded.ArrowForward, uiText(com.example.R.string.ui_back)) }
            Text(if (quote==null) uiText(com.example.R.string.ui_coin_store) else "إتمام الشحن", style=MaterialTheme.typography.titleLarge, fontWeight=FontWeight.Bold)
        }
        RoyalWalletBalanceCard(balance,expanded=showSelection,loading=busy&&balance==null)
        StorePillTabs(showOrders){showOrders=it}
        if(!showOrders && submittedId.isBlank() && quote!=null) Text(uiText(com.example.R.string.ui_payment_complete),style=MaterialTheme.typography.titleMedium,color=MaterialTheme.colorScheme.onSurface)
        if(!showSelection) Text(uiText(com.example.R.string.ui_promotional_points),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        if(note.isNotBlank() && !(showSelection && catalogError))Text(localizedAppNotice(note),color=MaterialTheme.colorScheme.primary)
        if(busy && (!showSelection || catalogLoaded))LuxuryLoadingStatus(uiText(com.example.R.string.ui_coin_order_refresh))
        if(submittedId.isNotBlank()) {
            PurchaseStatusCard(submittedId,submittedAmount,submittedStatus)
            OutlinedButton(onClick={perform{reload();rows.firstOrNull{it.optString("id")==submittedId}?.let{submittedStatus=it.optString("status")}}},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text(uiText(com.example.R.string.ui_refresh_order))}
            TextButton(onClick={submittedId="";showOrders=true}){Text(uiText(com.example.R.string.ui_all_my_orders))}
            if(submittedStatus in setOf("approved","rejected"))TextButton(onClick={submittedId="";showOrders=false}){Text(uiText(com.example.R.string.ui_purchase_balance))}
        } else if(!showOrders && quote==null){
            when {
                !catalogLoaded && !catalogError -> LuxuryLoadingStatus(uiText(com.example.R.string.ui_loading_packages))
                catalogError -> {
                    ReferenceEmpty(Icons.Rounded.CloudOff, uiText(com.example.R.string.ui_refresh_packages_error), uiText(com.example.R.string.ui_retry_connection))
                    OutlinedButton(onClick={perform{reload()}},enabled=!busy){Text(uiText(com.example.R.string.ui_retry))}
                }
                packages.isEmpty() -> ReferenceEmpty(Icons.Rounded.Toll, uiText(com.example.R.string.ui_no_packages), uiText(com.example.R.string.ui_packages_here))
            }
            if(packages.isNotEmpty() && !catalogError) {
            Text(uiText(com.example.R.string.ui_coin_packages),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.ExtraBold)
            Text(uiText(com.example.R.string.ui_coin_pick_package),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)

            val maxBonus=packages.maxOfOrNull{it.bonusPoints}?:0
            BoxWithConstraints(Modifier.fillMaxWidth()){
                val fontScale=androidx.compose.ui.platform.LocalDensity.current.fontScale
                val columns=if(maxWidth>=272.dp && fontScale<1.35f)2 else 1
                Column(verticalArrangement=Arrangement.spacedBy(9.dp)){
                    packages.chunked(columns).forEach{line->
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)){
                            line.forEach{option->
                                val badge:String?=null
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
            if (maxBonus > 0) Text(uiText(com.example.R.string.ui_coins_points_separate),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }else if(!showOrders && quote!=null){
            Text(uiText(com.example.R.string.ui_coin_count, quote.optInt("amount_cents").toString()) + if(quote.optInt("bonus_cents")>0) " · +${quote.optInt("bonus_cents")} نقطة ترويجية" else "",fontSize=20.sp,fontWeight=FontWeight.Bold)
            ReferenceCard {
                Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    Text(uiText(com.example.R.string.ui_quote_server_amount),style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    val amountText=quote.optString("payment_amount").takeUnless{it.isBlank()||it=="null"}
                    val currencyText=quote.optString("payment_currency").takeUnless{it.isBlank()||it=="null"}
                    Text(if(amountText!=null&&currencyText!=null)"$amountText $currencyText" else uiText(com.example.R.string.ui_amount_unavailable),
                        style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                    val remaining=quoteSeconds
                    Text(when{
                        remaining==null -> "تعذّر التحقق من صلاحية العرض الآن."
                        remaining>0L -> "صلاحية عرض السعر: %02d:%02d".format(remaining/60,remaining%60)
                        else -> "انتهت صلاحية عرض السعر. إن لم تدفع، اطلب عرضًا جديدًا. إن دفعت بالفعل، أكمل إرسال الإثبات للمراجعة."
                    },style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(uiText(com.example.R.string.ui_transfer_fee_notice),
                        style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val rail=quote.optString("method")
            if (rail in setOf("stripe", "nowpayments")) {
                val viaStripe = rail == "stripe"
                OutlinedButton(onClick={perform{
                    val route=if(viaStripe)"/api/stripe/status/"else"/api/nowpayments/status/"
                    val result=api.request(route+quote.getString("id"))
                    if(gatewayReviewNeeded(result)){
                        note="العملية قيد المراجعة المالية. لا تُعد الدفع قبل التحقق."
                    }else if(gatewayCreditConfirmed(result)){
                        quoteText="";invoiceUrl="";reload();note="تم تأكيد الدفع وإضافة الرصيد."
                    }else note="الدفع بانتظار تأكيد البوابة. لا يمكن إضافة الكوينز قبل التحقق."
                }},enabled=!busy&&invoiceUrl.isNotBlank(),modifier=Modifier.fillMaxWidth()){
                    Text(uiText(com.example.R.string.ui_verify_payment))
                }
            } else {
            Text(if(rail=="usdt")uiText(com.example.R.string.ui_bep20_only)else if(rail=="banktr") "المستفيد: ${quote.optString("beneficiary")}" else if(rail=="syriatelcash")"استلام عبر سيريتيل كاش"else"استلام عبر شام كاش",fontWeight=FontWeight.Bold)
            Surface(color=Color.White,shape=RoundedCornerShape(24.dp)) { ReferenceImage(quote.optString("qr_url"),Modifier.fillMaxWidth().height(128.dp).padding(16.dp),contentScale=androidx.compose.ui.layout.ContentScale.Fit) }
            Text(quote.optString("destination"),style=MaterialTheme.typography.bodyMedium.copy(textDirection=androidx.compose.ui.text.style.TextDirection.Ltr))
            OutlinedButton(onClick={(context.getSystemService(Context.CLIPBOARD_SERVICE)as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Relaxia payment",quote.optString("destination")));note="تم نسخ بيانات الاستلام."}){Text(uiText(com.example.R.string.ui_copy_details))}
            if(rail=="shamcash"&&info.optString("shamcash_instructions").isNotBlank())Text(info.optString("shamcash_instructions"))
            OutlinedTextField(reference,{reference=it.trim()},label={Text(if(rail=="usdt")uiText(com.example.R.string.ui_transaction_id)else"رقم إشعار الدفع")},modifier=Modifier.fillMaxWidth())
            Text(if(rail=="usdt")uiText(com.example.R.string.ui_txid_full)else"أدخل رقم إشعار التحويل كما يظهر في الإيصال.",style=MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick={picker.launch("image/*")},enabled=!busy){Text(if(receipt.isBlank())uiText(com.example.R.string.ui_payment_proof)else uiText(com.example.R.string.ui_replace_receipt_short))}
            if(preview.isNotBlank())ReferenceImage(preview,Modifier.fillMaxWidth().height(150.dp))
            Text(uiText(com.example.R.string.ui_receipt_not_enough),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick={perform{val result=api.request("/api/topups","POST",JSONObject().put("quote_id",quote.getString("id")).put("transaction_hash",reference).put("receipt_id",receipt));submittedId=result.getString("id");submittedStatus=result.optString("status","pending");submittedAmount=quote.optLong("amount_cents");quoteText="";receipt="";reference="";preview="";showOrders=true;try{reload()}catch(e:CancellationException){throw e}catch(e:Exception){note="تم استلام الطلب. تعذّر تحديث القائمة؛ يمكنك تحديث الحالة لاحقًا."}}},enabled=!busy&&receipt.isNotBlank()&&validPaymentReference(rail,reference),modifier=Modifier.fillMaxWidth().height(52.dp)){Text(if(busy)uiText(com.example.R.string.ui_order_submitting)else"تقديم طلب الشراء")}
            }
            TextButton(onClick={quoteText=""},enabled=!busy){Text(uiText(com.example.R.string.ui_return_packages))}
        }
        if(showOrders && submittedId.isBlank()) {
            Surface(shape=RoundedCornerShape(20.dp),color=MaterialTheme.colorScheme.surface,
                border=BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant),
                modifier=Modifier.fillMaxWidth().testTag("retail_redeem_card")){
                Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Text(uiText(com.example.R.string.ui_retail_redeem_title),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                    Text(uiText(com.example.R.string.ui_retail_redeem_hint),color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value=retailCode,onValueChange={retailCode=it.take(46)},singleLine=true,
                        label={Text(uiText(com.example.R.string.ui_retail_code))},
                        modifier=Modifier.fillMaxWidth().testTag("retail_code"),enabled=!busy)
                    Button(onClick={
                        val code=retailCode.trim()
                        perform{
                            val result=api.request("/api/retail/redeem","POST",JSONObject().put("code",code))
                            val credited=result.optLong("coins",0)
                            if(result.optString("status")!="redeemed" || credited<=0 || result.optString("reference").isBlank()){
                                throw IllegalStateException("retail_redemption_unconfirmed")
                            }
                            retailCode=""
                            retailSuccessCoins=credited
                            try{reload()}catch(e:CancellationException){throw e}catch(e:Exception){ /* Keep the server-confirmed result; refresh remains available. */ }
                        }
                    },enabled=!busy&&Regex("RX-[A-Za-z0-9_-]{43}").matches(retailCode.trim()),
                        modifier=Modifier.fillMaxWidth().height(50.dp).testTag("confirm_retail_redeem")){
                        Text(uiText(com.example.R.string.ui_retail_confirm))
                    }
                }
            }
            Text(uiText(com.example.R.string.ui_purchase_orders),style=MaterialTheme.typography.titleLarge)
            OutlinedButton(onClick={perform{reload()}},enabled=!busy){Text(uiText(com.example.R.string.ui_refresh_orders))}
            if(rows.isEmpty()&&!busy)Text(uiText(com.example.R.string.ui_no_orders),color=MaterialTheme.colorScheme.onSurfaceVariant)
            rows.forEach { r ->
                PurchaseStatusCard(r.optString("id"),r.optLong("amount_cents"),if(gatewayReviewNeeded(r)) "review_required" else r.optString("status"),r.optString("review_note"))
            }
        }
            } // scrolling content
        } // safeDrawingPadding box
    }
    retailSuccessCoins?.let{units ->
        AlertDialog(onDismissRequest={retailSuccessCoins=null},
            title={Text(uiText(com.example.R.string.ui_retail_success))},
            text={Text(coinNumber(units)+" "+uiText(com.example.R.string.ui_retail_coins_credited))},
            confirmButton={TextButton(onClick={retailSuccessCoins=null}){Text(uiText(com.example.R.string.ui_retail_ok))}})
    }
    if(showPaymentSheet && chosenPackage!=null && !showOrders && quote==null && submittedId.isBlank()){
        ModalBottomSheet(onDismissRequest={showPaymentSheet=false},shape=RoundedCornerShape(topStart=32.dp,topEnd=32.dp),
            containerColor=MaterialTheme.colorScheme.background, contentColor=MaterialTheme.colorScheme.onBackground){
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal=16.dp).padding(bottom=24.dp),
                verticalArrangement=Arrangement.spacedBy(13.dp)
            ){
                Text(uiText(com.example.R.string.ui_select_payment),style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                val chosen=chosenPackage
                Surface(modifier=Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.primaryContainer,
                    contentColor=MaterialTheme.colorScheme.onPrimaryContainer,shape=RoundedCornerShape(24.dp)){
                    Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                        Text(uiText(com.example.R.string.ui_coin_count, java.text.NumberFormat.getIntegerInstance(java.util.Locale.US).format(selected)),style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                        Text(uiText(com.example.R.string.ui_final_amount_confirm),style=MaterialTheme.typography.bodySmall)
                        if((chosen?.bonusPoints?:0)>0)Text(uiText(com.example.R.string.ui_bonus_count, "+${chosen?.bonusPoints}"),color=MaterialTheme.colorScheme.primary)
                    }
                }
                Text(uiText(com.example.R.string.ui_payment_methods),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                methods.sortedByDescending { it.enabled }.forEach { option ->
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
                                Text(if (option.enabled) option.description else uiText(com.example.R.string.ui_payment_pending_details),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Surface(shape=RoundedCornerShape(10.dp),
                                color=if(option.enabled)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh){
                                Text(if(option.enabled)uiText(com.example.R.string.ui_available) else "غير متاح",Modifier.padding(horizontal=7.dp,vertical=5.dp),
                                    style=MaterialTheme.typography.labelSmall,
                                    color=if(option.enabled)MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (note.isNotBlank()) Text(localizedAppNotice(note), color = MaterialTheme.colorScheme.error)
                if (busy) CircularProgressIndicator()
                else TextButton(onClick = { perform { reload() } }) { Text(uiText(com.example.R.string.ui_refresh_payment_methods)) }
                HorizontalDivider()
                Text(uiText(com.example.R.string.ui_online_payment),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                listOf("فيزا / ماستركارد" to Icons.Rounded.CreditCard, "USDT · TRC20" to Icons.Rounded.Payments).forEach { (label, icon) ->
                    val stripe=icon==Icons.Rounded.CreditCard
                    val available=info.optBoolean(if(stripe)"stripe_enabled" else "nowpayments_enabled")
                    OutlinedCard(onClick={
                        perform{
                            val q=api.request("/api/topup-quotes","POST",JSONObject().put("method",if(stripe)"stripe" else "nowpayments").put("amount_cents",selected))
                            if(stripe){
                                val payment=api.request("/api/stripe/checkout","POST",JSONObject().put("quote_id",q.getString("id")))
                                val url=payment.getString("checkout_url")
                                require(android.net.Uri.parse(url).scheme=="https"&&android.net.Uri.parse(url).host=="checkout.stripe.com")
                                quoteText=q.toString();invoiceUrl=url;checkoutProvider="stripe";checkoutUrl=url
                            }else{
                                val payment=api.request("/api/nowpayments/direct","POST",JSONObject().put("quote_id",q.getString("id")))
                                require(payment.optString("pay_currency")=="usdttrc20"&&payment.optString("pay_amount").isNotBlank()&&payment.optString("pay_address").startsWith("T"))
                                directQuote=q.toString();directPayment=payment.toString()
                            }
                            showPaymentSheet=false
                        }
                    },enabled=available&&!busy,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(22.dp),
                        colors=CardDefaults.outlinedCardColors(containerColor=MaterialTheme.colorScheme.surface,disabledContainerColor=MaterialTheme.colorScheme.surfaceVariant)) {
                        Row(Modifier.fillMaxWidth().heightIn(min=64.dp).padding(12.dp),
                            horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                            Surface(shape=RoundedCornerShape(14.dp),color=MaterialTheme.colorScheme.surface) {
                                Icon(icon,null,Modifier.padding(10.dp).size(22.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                                Text(label,style=MaterialTheme.typography.titleSmall,color=MaterialTheme.colorScheme.onSurface)
                                Text(if(available)uiText(com.example.R.string.ui_payment_gateway_available) else "غير متاح حاليًا",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }


            }
        }
    }
}

/** A previously credited operation can later need reconciliation. Never
 * present an old credit as a currently confirmed payment in that state. */
internal fun gatewayReviewNeeded(state:JSONObject):Boolean =
    state.optBoolean("review_required") || state.optString("status") in
        setOf("review_required","refunded","disputed","provider_review","dispatch_review")

internal fun gatewayCreditConfirmed(state:JSONObject):Boolean =
    state.opt("credited")==true && !gatewayReviewNeeded(state)

internal fun validPaymentReference(method: String, value: String): Boolean =
    if(method=="usdt") Regex("[0-9a-fA-F]{64}").matches(value.trim().removePrefix("0x").removePrefix("0X"))
    else Regex("[A-Za-z0-9_-]{4,80}").matches(value.trim())

@Composable
internal fun PurchaseStatusCard(id: String, amount: Long, status: String, reason: String = "") {
    val colors=MaterialTheme.colorScheme
    val title=when(status){"review_required"->"قيد المراجعة المالية";"approved"->"تمت إضافة الرصيد";"rejected"->"الطلب مرفوض";else->"تم تقديم الطلب، انتظر قليلًا"}
    val container=when(status){"approved"->colors.primaryContainer;"rejected"->colors.errorContainer;else->colors.surfaceContainerHigh}
    val foreground=when(status){"approved"->colors.onPrimaryContainer;"rejected"->colors.onErrorContainer;else->colors.onSurface}
    ReferenceCard {
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Surface(shape=RoundedCornerShape(12.dp),color=container,contentColor=foreground){
                Text(localizedAppNotice(title),Modifier.padding(horizontal=11.dp,vertical=7.dp),style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold)
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                StoreGoldCoins(Modifier.size(32.dp),coins=100)
                Text(uiText(com.example.R.string.ui_coin_count, coinNumber(amount)),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
            }
            Text(uiText(com.example.R.string.ui_order_id_fmt, id.take(8)),style=MaterialTheme.typography.labelMedium,color=colors.onSurfaceVariant)
            Text(when(status){"review_required"->uiText(com.example.R.string.ui_payment_review_required); "approved"->uiText(com.example.R.string.ui_status_credited_wallet);"rejected"->reason.ifBlank{uiText(com.example.R.string.ui_status_check_support)};else->uiText(com.example.R.string.ui_status_order_pending_notice)},style=MaterialTheme.typography.bodyMedium,color=colors.onSurfaceVariant)
        }
    }
}
