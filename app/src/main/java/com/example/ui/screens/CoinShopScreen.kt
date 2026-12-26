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


/** Original vector artwork inspired by the merchant's approved golden coin illustration. */
@Composable
private fun StoreGoldCoins(modifier:Modifier=Modifier,coins:Int=100){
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

@Suppress("UNUSED_PARAMETER") // dollars is an internal conversion, never a sale price.
@Composable
internal fun CoinPackage(coins:Int,bonus:Int,dollars:String,selected:Boolean,badge:String?, enabled:Boolean = true,choose:()->Unit){
    val colors=MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().padding(top=6.dp)){
        Surface(onClick=choose,enabled=enabled,
            modifier=Modifier.fillMaxWidth().testTag("pack_$coins").semantics{this.selected=selected},
            shape=RoundedCornerShape(13.dp),color=colors.surface,
            contentColor=colors.onSurface,shadowElevation=3.dp,
            border=BorderStroke(if(selected)1.5.dp else 1.dp,if(selected)colors.primary else colors.outlineVariant)){
            Row(Modifier.fillMaxWidth().heightIn(min=56.dp).padding(start=8.dp,end=8.dp,top=8.dp,bottom=7.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                StoreGoldCoins(Modifier.size(42.dp),coins)
                Column(Modifier.weight(1f),horizontalAlignment=Alignment.End,verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Text(coinNumber(coins.toLong())+" كوين",style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.ExtraBold,
                        textAlign=TextAlign.End,maxLines=1,overflow=TextOverflow.Ellipsis)
                    if(bonus>0 && coins>=1000)Text("+"+coinNumber(bonus.toLong())+" نقطة",fontSize=10.sp,color=colors.onSurfaceVariant)
                    Surface(color=if(enabled)Color(0xFF3064CF) else colors.surfaceVariant,contentColor=if(enabled)Color.White else colors.onSurfaceVariant,
                        shape=RoundedCornerShape(6.dp),modifier=Modifier.fillMaxWidth()){
                        Text("اختيار الباقة",Modifier.padding(horizontal=3.dp,vertical=3.dp),
                            style=MaterialTheme.typography.labelSmall,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center,maxLines=1)
                    }
                }
            }
        }
        if(bonus>0 && (coins<1000 || badge!=null)){
            val special=badge!=null
            Surface(modifier=Modifier.align(if(special)Alignment.TopStart else Alignment.TopCenter).offset(y=(-6).dp),shape=RoundedCornerShape(if(special)6.dp else 10.dp),
                color=if(special)Color(0xFFFFDF9B) else colors.surface,
                contentColor=if(special)Color(0xFF69430C) else colors.onSurfaceVariant,
                border=BorderStroke(.5.dp,if(special)Color(0xFFC78E32) else colors.outlineVariant)){
                Text(if(special)badge.orEmpty() else "+"+coinNumber(bonus.toLong())+" نقطة",
                    Modifier.padding(horizontal=6.dp,vertical=1.dp),fontSize=9.sp,fontWeight=FontWeight.SemiBold,
                    maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun StoreRibbon(hasBonus:Boolean){
    Box(Modifier.fillMaxWidth().border(1.dp,Color(0xFFC99843),RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp))
        .background(Brush.horizontalGradient(listOf(Color(0xFFBD8A2C),Color(0xFF796E52),Color(0xFF274A96),Color(0xFF244DB3))))
        .padding(horizontal=8.dp,vertical=4.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
            StoreGoldCoins(Modifier.size(25.dp))
            Text(if(hasBonus)"باقات شحن ومكافآت إضافية"else"باقات شحن Relaxia",Modifier.weight(1f),
                fontSize=12.sp,fontWeight=FontWeight.Bold,color=Color.White,textAlign=TextAlign.Center)
            StoreGoldCoins(Modifier.size(25.dp))
        }
    }
}

@Composable
private fun StoreBalanceCard(balance:Long?, expanded:Boolean){
    val colors=MaterialTheme.colorScheme
    Surface(shape=RoundedCornerShape(14.dp),shadowElevation=3.dp,color=colors.surface,
        border=BorderStroke(1.dp,colors.outlineVariant)){
        Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=if(expanded)12.dp else 6.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
            StoreGoldCoins(Modifier.size(if(expanded)56.dp else 32.dp))
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                Text("رصيدك الحالي",style=MaterialTheme.typography.bodyMedium,color=colors.onSurfaceVariant)
                Text(if(balance==null)"—"else coinNumber(balance)+" كوين",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.ExtraBold)
            }
        }
    }
}

@Composable
private fun StorePillTabs(showOrders:Boolean,onSelect:(Boolean)->Unit){
    val colors=MaterialTheme.colorScheme
    Surface(shape=RoundedCornerShape(30.dp),color=colors.background,border=BorderStroke(1.dp,colors.outlineVariant)){
        Row(Modifier.fillMaxWidth().padding(3.dp)){
            listOf(false,true).forEach{orders->
                val active=showOrders==orders
                Surface(onClick={onSelect(orders)},modifier=Modifier.weight(1f).semantics{selected=active},
                    shape=RoundedCornerShape(26.dp),color=if(active)Color(0xFF3064CF)else Color.Transparent,
                    contentColor=if(active)Color.White else colors.onSurfaceVariant){
                    Row(Modifier.heightIn(min=36.dp).padding(horizontal=5.dp,vertical=5.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center){
                        if(!orders){StoreGoldCoins(Modifier.size(18.dp));Spacer(Modifier.width(3.dp))}
                        Text(if(orders)"طلباتي"else"شراء كوينز",fontWeight=FontWeight.Bold,fontSize=13.sp)
                    }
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
                verticalArrangement=Arrangement.spacedBy(11.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=back,enabled=!busy) { Icon(Icons.Rounded.ArrowForward,"رجوع") }
            Text(if (quote==null) "متجر الكوينز" else "إتمام الشحن", style=MaterialTheme.typography.titleLarge, fontWeight=FontWeight.Bold)
        }
        if(showSelection)StoreRibbon(packages.any{it.bonusPoints>0})
        StoreBalanceCard(balance, showSelection)
        StorePillTabs(showOrders){showOrders=it}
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
            Text("باقات الكوينز",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.ExtraBold)
            Text("اختر الباقة أولًا. يظهر المبلغ بعملة طريقة الدفع في عرض السعر.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)

            val maxBonus=packages.maxOfOrNull{it.bonusPoints}?:0
            BoxWithConstraints(Modifier.fillMaxWidth()){
                val fontScale=androidx.compose.ui.platform.LocalDensity.current.fontScale
                val columns=if(maxWidth>=272.dp && fontScale<1.35f)2 else 1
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
                    if(gatewayReviewNeeded(result)){
                        note="العملية قيد المراجعة المالية. لا تُعد الدفع قبل التحقق."
                    }else if(gatewayCreditConfirmed(result)){
                        quoteText="";invoiceUrl="";reload();note="تم تأكيد الدفع وإضافة الرصيد."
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
                PurchaseStatusCard(r.optString("id"),r.optLong("amount_cents"),if(gatewayReviewNeeded(r)) "review_required" else r.optString("status"),r.optString("review_note"))
            }
        }
            } // scrolling content
        } // safeDrawingPadding box
    }
    if(showPaymentSheet && chosenPackage!=null && !showOrders && quote==null && submittedId.isBlank()){
        ModalBottomSheet(onDismissRequest={showPaymentSheet=false},shape=RoundedCornerShape(topStart=32.dp,topEnd=32.dp),
            containerColor=MaterialTheme.colorScheme.background, contentColor=MaterialTheme.colorScheme.onBackground){
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal=16.dp).padding(bottom=24.dp),
                verticalArrangement=Arrangement.spacedBy(13.dp)
            ){
                Text("اختر وسيلة الدفع",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                val chosen=chosenPackage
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
    ReferenceCard {
        Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(when(status){"review_required"->"قيد المراجعة المالية";"approved"->"تمت إضافة الرصيد";"rejected"->"الطلب مرفوض";else->"تم تقديم الطلب، انتظر قليلًا"},style=MaterialTheme.typography.titleLarge)
            Text("$amount كوين",style=MaterialTheme.typography.titleMedium)
            Text("رقم الطلب: ${id.take(8)}",style=MaterialTheme.typography.bodySmall)
            Text(when(status){"review_required"->"تحتاج العملية إلى مراجعة. لا تُعد إرسال الدفع قبل التحقق."; "approved"->"تم تأكيد الدفع وإضافة الرصيد إلى محفظتك.";"rejected"->reason.ifBlank{"راجع بيانات التحويل أو تواصل مع الدعم."};else->"طلبك قيد المراجعة. يمكنك متابعة حالته هنا؛ لا تُعد إرسال التحويل نفسه."},style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
