package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.ui.screens.deviceUiText
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.flow.MutableStateFlow

object NotificationRoutes {
    val pending = MutableStateFlow<Map<String,String>?>(null)
    internal val incomingAction = MutableStateFlow<IncomingCallAction?>(null)
    fun accept(intent: Intent?) {
        val uri=intent?.data
        if(uri?.scheme=="relaxia" && uri.host=="photo"){
            // External photo references carry only a positive content ID, never a session or media grant.
            val target=uri.pathSegments.singleOrNull()
            if(uri.userInfo==null && uri.port==-1 && uri.query==null && uri.fragment==null &&
                target!=null && target.matches(Regex("[1-9][0-9]{0,9}")) &&
                (target.toIntOrNull()?:0)>0) {
                pending.value=mapOf("category" to "photo","target" to target)
            }
            return
        }
        if(uri?.scheme=="relaxia" && uri.host in listOf("reel","profile","live")){
            pending.value=mapOf("category" to (if(uri.host=="live")"live_link"else uri.host.orEmpty()),"target" to uri.lastPathSegment.orEmpty())
            return
        }
        val category=intent?.getStringExtra("category") ?: return
        if(category !in channels.keys)return
        pending.value=listOf("category","target","account_id","event_id").associateWith { intent.getStringExtra(it).orEmpty() }
    }
    val channels=mapOf("follow" to "المتابعون", "messages" to "الرسائل", "calls" to "المكالمات", "live" to "البث المباشر", "bookings" to "الحجوزات", "wallet" to "المحفظة")
    internal fun localizedChannelName(context:Context,id:String):String = when(id) {
        "follow" -> deviceUiText(context,R.string.ui_notification_followers)
        "messages" -> deviceUiText(context,R.string.ui_messages)
        "calls" -> deviceUiText(context,R.string.ui_notification_calls)
        "live" -> deviceUiText(context,R.string.ui_live_stream)
        "bookings" -> deviceUiText(context,R.string.ui_notification_bookings)
        "wallet" -> deviceUiText(context,R.string.ui_wallet)
        else -> id
    }
    fun setup(context:Context) {
        if(Build.VERSION.SDK_INT>=26){
            val manager=context.getSystemService(NotificationManager::class.java)
            channels.forEach { (id,_) -> manager.createNotificationChannel(NotificationChannel(id,localizedChannelName(context,id),if(id in listOf("messages","calls")) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT)) }
        }
    }
    fun account(context:Context,id:Int){
        if(IncomingCallActions.switchAccount(context,id))incomingAction.value=null
    }
}

class RelaxiaMessagingService:FirebaseMessagingService() {
    override fun onNewToken(token:String) {
        // Registration is authenticated and retried on the next foreground session.
        getSharedPreferences("relaxia_push",MODE_PRIVATE).edit().putString("token",token).apply()
    }
    override fun onMessageReceived(message:RemoteMessage) {
        val data=message.data
        val prefs=getSharedPreferences("relaxia_push",MODE_PRIVATE)
        if(prefs.getInt("account_id",0)<=0 || data["account_id"]!=prefs.getInt("account_id",0).toString())return
        val channel=data["category"]?.takeIf{it in NotificationRoutes.channels} ?: return
        NotificationRoutes.setup(this)
        if(Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(this,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return
        val intent=Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        data.forEach{(key,value)->intent.putExtra(key,value)}
        val id=(data["event_id"] ?: message.messageId ?: "relaxia").hashCode()
        val pending=PendingIntent.getActivity(this,id,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if(channel=="calls"&&data.containsKey("expires_at_ms")){
            val now=System.currentTimeMillis()
            val notice=incomingCallNotice(data,prefs.getInt("account_id",0),now)?:return
            IncomingCallActions.post(this,notice,pending,now)
            return
        }
        val alert=NotificationCompat.Builder(this,channel).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(data["title"] ?: "Relaxia").setContentText(deviceUiText(this,R.string.ui_notification_details))
            .setOnlyAlertOnce(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(pending)
            .setCategory(if(channel=="calls")NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH).setTimeoutAfter(if(channel=="calls")45000L else 86400000L).build()
        getSystemService(NotificationManager::class.java).notify(id,alert)
    }
}
