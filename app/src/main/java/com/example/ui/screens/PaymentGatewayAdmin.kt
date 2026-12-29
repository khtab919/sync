package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.api.LayaliApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
internal fun PaymentGatewayAdmin(api:LayaliApi){
    val scope=rememberCoroutineScope()
    val context=LocalContext.current
    var data by remember{mutableStateOf(JSONObject())}
    var busy by remember{mutableStateOf(false)}
    var note by remember{mutableStateOf("")}
    var selected by remember{mutableStateOf<JSONObject?>(null)}
    var key by remember{mutableStateOf("")}
    var signingSecret by remember{mutableStateOf("")}
    var password by remember{mutableStateOf("")}
    var enabled by remember{mutableStateOf(false)}
    fun clear(){key="";signingSecret="";password="";selected=null}
    suspend fun reload(){data=api.request("/api/admin/control/payment-gateways")}
    LaunchedEffect(api){try{reload()}catch(e:CancellationException){throw e}catch(_:Exception){note="متاحة لمالك التطبيق فقط بعد تحديث الخادم."}}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Text(uiText(com.example.R.string.ui_admin_payment_gateways),style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
        Text(uiText(com.example.R.string.ui_admin_gateway_secrets))
        if(!data.optBoolean("vault_ready")) Text("خزنة المفاتيح غير مهيأة بعد.",color=MaterialTheme.colorScheme.error)
        if(note.isNotBlank())Text(note,color=MaterialTheme.colorScheme.onSurfaceVariant)
        val arr=data.optJSONArray("items")
        for(i in 0 until (arr?.length()?:0)){
            val row=arr!!.getJSONObject(i)
            OutlinedCard(Modifier.fillMaxWidth()){
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
                    Text(if(row.optString("provider")=="stripe")"Stripe · البطاقات" else "NOWPayments · العملات الرقمية",style=MaterialTheme.typography.titleLarge)
                    Text(if(row.optBoolean("configured"))"بيانات الاعتماد موجودة" else "لم تُضف بيانات الاعتماد")
                    Text(if(row.optBoolean("enabled"))"مفعّلة لإنشاء عمليات جديدة" else "متوقفة للعمليات الجديدة")
                    if(row.optBoolean("rotation_requires_review"))Text("استبدال حساب قائم يتطلب تسوية الطلبات السابقة.",style=MaterialTheme.typography.bodySmall)
                    Button(onClick={clear();selected=row;enabled=row.optBoolean("enabled");note=""},enabled=!busy&&data.optBoolean("vault_ready")){
                        Text(uiText(com.example.R.string.ui_admin_gateway_manage))
                    }
                }
            }
        }
        TextButton(onClick={scope.launch{try{reload()}catch(e:CancellationException){throw e}catch(_:Exception){note="تعذر تحديث البوابات."}}},enabled=!busy){Text(uiText(com.example.R.string.ui_refresh))}
    }
    selected?.let{row->
        // Sensitive input is never saved across process state, including dark/light administration.
        DisposableEffect(context){
            val window=(context as? android.app.Activity)?.window
            val flag=android.view.WindowManager.LayoutParams.FLAG_SECURE
            val old=((window?.attributes?.flags?:0) and flag)!=0
            window?.addFlags(flag)
            onDispose{if(!old)window?.clearFlags(flag)}
        }
        AlertDialog(onDismissRequest={if(!busy)clear()},title={Text("إعداد "+row.optString("provider"))},
            text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){Text("تفعيل الطلبات الجديدة",Modifier.weight(1f));Switch(enabled,{enabled=it})}
                OutlinedTextField(key,{key=it.take(512)},label={Text(uiText(com.example.R.string.ui_admin_gateway_secret))},visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),singleLine=true)
                OutlinedTextField(signingSecret,{signingSecret=it.take(512)},label={Text(uiText(com.example.R.string.ui_admin_gateway_signing))},visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),singleLine=true)
                Text("اترك الحقلين فارغين لتغيير حالة التفعيل فقط.",style=MaterialTheme.typography.bodySmall)
                OutlinedTextField(password,{password=it.take(128)},label={Text(uiText(com.example.R.string.ui_admin_gateway_owner))},visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),singleLine=true)
                if(note.isNotBlank())Text(note,color=MaterialTheme.colorScheme.error)
            }},confirmButton={Button(onClick={
                busy=true;note=""
                val payload=JSONObject().put("provider",row.optString("provider")).put("enabled",enabled).put("password",password)
                if(key.isNotBlank()&&signingSecret.isNotBlank()){
                    val fields=if(row.optString("provider")=="stripe")listOf("STRIPE_SECRET_KEY","STRIPE_WEBHOOK_SECRET")else listOf("NOWPAYMENTS_API_KEY","NOWPAYMENTS_IPN_SECRET")
                    payload.put("credentials",JSONObject().put(fields[0],key).put(fields[1],signingSecret))
                }
                password=""
                scope.launch{
                    try{data=api.request("/api/admin/control/payment-gateways","POST",payload);clear();note="تم حفظ الإعدادات."}
                    catch(e:CancellationException){throw e}
                    catch(e:Exception){note=when(e.message){
                        "gateway_rotation_requires_review"->"يوجد سجل عمليات سابق؛ يلزم ترحيل مالي آمن قبل تبديل الحساب."
                        "reauthentication_required"->"كلمة مرور غير صحيحة."
                        "invalid_gateway_credentials"->"تحقق من نوع المفاتيح ووضع الإنتاج."
                        else->"تعذر حفظ الإعدادات."
                    };key="";signingSecret=""}
                    finally{busy=false}
                }
            },enabled=!busy&&password.isNotBlank()&&(key.isBlank()==signingSecret.isBlank())){Text(uiText(com.example.R.string.ui_save))}},
            dismissButton={TextButton(onClick={clear()},enabled=!busy){Text(uiText(com.example.R.string.ui_cancel))}})
    }
}
