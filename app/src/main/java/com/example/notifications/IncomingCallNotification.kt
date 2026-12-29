package com.example.notifications

import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import com.example.MainActivity
import com.example.R
import com.example.ui.screens.deviceUiText
import java.util.UUID
import org.json.JSONObject

/** FCM is only a short-lived alert; the authenticated API remains authoritative. */
internal data class IncomingCallNotice(val eventId:String,val callId:String,val accountId:Int,val mode:String,val expiresAt:Long)
internal data class IncomingCallAction(val notice:IncomingCallNotice,val action:String)

internal fun validIncomingCallId(id:String):Boolean=runCatching{UUID.fromString(id).toString()==id}.getOrDefault(false)
internal fun incomingCallNotice(data:Map<String,String>,accountId:Int,now:Long):IncomingCallNotice? {
    val event=data["event_id"]?.takeIf{it.toLongOrNull()?.let{n->n>0&&n.toString()==it}==true}?:return null
    val call=data["target"]?.takeIf(::validIncomingCallId)?:return null
    val expiry=data["expires_at_ms"]?.toLongOrNull()?:return null
    val mode=data["call_mode"]?.takeIf{it in setOf("audio","video")}?:return null
    if(data["category"]!="calls"||accountId<=0||data["account_id"]!=accountId.toString()||
        expiry<=now||expiry-now>60_000L)return null
    return IncomingCallNotice(event,call,accountId,mode,expiry)
}
internal fun canApplyIncomingCallAction(action:IncomingCallAction,accountId:Int,now:Long,row:JSONObject):Boolean =
    action.action in setOf("accept","reject")&&action.notice.accountId==accountId&&accountId>0&&
        validIncomingCallId(action.notice.callId)&&action.notice.expiresAt>now&&
        row.optString("id")==action.notice.callId&&row.optInt("callee_id")==accountId&&
        row.optInt("notification_actions_version")==1&&row.optString("status")=="ringing"&&row.optString("mode")==action.notice.mode

/** A notification action is not an exported deep link. Persist one short-lived
 * capability in app-private storage, so process death doesn't invalidate a valid
 * alert, but changing accounts, replaying, forging, or expiration does. */
internal object IncomingCallActions {
    const val NOTIFICATION_ID=702
    private const val PREFS="relaxia_incoming_call"
    private fun prefs(context:Context)=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE)
    private fun currentAccount(context:Context)=context.getSharedPreferences("relaxia_push",Context.MODE_PRIVATE).getInt("account_id",0)
    private fun record(context:Context):JSONObject?=runCatching{JSONObject(prefs(context).getString("record",null)?:return null)}.getOrNull()
    @Synchronized fun clear(context:Context){prefs(context).edit().remove("record").commit()}
    @Synchronized fun switchAccount(context:Context,id:Int):Boolean {
        if(currentAccount(context)==id)return false
        context.getSharedPreferences("relaxia_push",Context.MODE_PRIVATE).edit().putInt("account_id",id).commit()
        clear(context)
        context.getSystemService(NotificationManager::class.java).cancelAll()
        return true
    }
    @Synchronized fun issue(context:Context,notice:IncomingCallNotice,now:Long):String? {
        if(currentAccount(context)!=notice.accountId||notice.expiresAt<=now||notice.expiresAt-now>60_000L)return null
        val old=record(context)
        if(old!=null&&old.optInt("account")==notice.accountId&&
            (old.optString("event").toLongOrNull()?:0L)>(notice.eventId.toLongOrNull()?:0L))return null
        if(old!=null&&old.optString("event")==notice.eventId){
            if(!matches(old,notice)||old.optBoolean("used"))return null
            return old.optString("nonce").takeIf{validIncomingCallId(it)}
        }
        val nonce=UUID.randomUUID().toString()
        val data=JSONObject().put("event",notice.eventId).put("call",notice.callId)
            .put("account",notice.accountId).put("mode",notice.mode).put("expiry",notice.expiresAt)
            .put("nonce",nonce).put("used",false)
        return nonce.takeIf{prefs(context).edit().putString("record",data.toString()).commit()}
    }
    private fun matches(row:JSONObject,notice:IncomingCallNotice)=
        row.optString("event")==notice.eventId&&row.optString("call")==notice.callId&&
        row.optInt("account")==notice.accountId&&row.optString("mode")==notice.mode&&row.optLong("expiry")==notice.expiresAt
    @Synchronized fun consume(context:Context,event:String?,nonce:String?,action:String?,now:Long):IncomingCallAction? {
        if(action==null||action !in setOf("accept","reject")||event.isNullOrBlank()||nonce.isNullOrBlank())return null
        val row=record(context)?:return null
        if(row.optBoolean("used")||row.optString("event")!=event||row.optString("nonce")!=nonce)return null
        val notice=IncomingCallNotice(row.optString("event"),row.optString("call"),row.optInt("account"),row.optString("mode"),row.optLong("expiry"))
        if(currentAccount(context)!=notice.accountId||notice.accountId<=0||notice.expiresAt<=now||
            !validIncomingCallId(notice.callId)||notice.mode !in setOf("audio","video"))return null
        row.put("used",true)
        if(!prefs(context).edit().putString("record",row.toString()).commit())return null
        return IncomingCallAction(notice,action)
    }
    @Synchronized fun dismissVisibleCall(context:Context,callId:String){
        if(record(context)?.optString("call")==callId)context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
    }

    private fun pending(context:Context,notice:IncomingCallNotice,nonce:String,action:String):PendingIntent {
        val intent=Intent(context,IncomingCallActionActivity::class.java)
            .setAction("com.example.notifications.CALL_"+action)
            .setData(Uri.parse("relaxia-call-action://local/${notice.eventId}/$action"))
            .putExtra("event",notice.eventId).putExtra("nonce",nonce)
        return PendingIntent.getActivity(context,0,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    @Synchronized fun post(context:Context,notice:IncomingCallNotice,content:PendingIntent,now:Long){
        val previous=record(context)?.optString("event")
        val nonce=issue(context,notice,now)?:return
        val manager=context.getSystemService(NotificationManager::class.java)
        // Only a retransmission of the same call should be silent; a distinct
        // verified ringing invitation must get its own alert.
        if(previous!=null&&previous!=notice.eventId)manager.cancel(NOTIFICATION_ID)
        manager.notify(NOTIFICATION_ID,notification(context,notice,nonce,content,now))
    }

    fun notification(context:Context,notice:IncomingCallNotice,nonce:String,content:PendingIntent,now:Long):Notification {
        val title=deviceUiText(context,if(notice.mode=="video") R.string.ui_incoming_video else R.string.ui_incoming_audio)
        val decline=pending(context,notice,nonce,"reject")
        val answer=pending(context,notice,nonce,"accept")
        val builder=NotificationCompat.Builder(context,"calls")
            .setSmallIcon(R.drawable.ic_notification).setContentTitle(title)
            .setContentText(deviceUiText(context,R.string.ui_notification_call_prompt))
            .setContentIntent(content).setOnlyAlertOnce(true).setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH).setTimeoutAfter((notice.expiresAt-now).coerceAtLeast(1L))
            // Respect existing call notification channel, lockscreen and DND.
            .setPublicVersion(NotificationCompat.Builder(context,"calls").setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(deviceUiText(context,R.string.ui_notification_call_generic)).setVisibility(NotificationCompat.VISIBILITY_PUBLIC).build())
        if(Build.VERSION.SDK_INT>=31){
            val person=Person.Builder().setName("Relaxia · $title").build()
            builder.setStyle(NotificationCompat.CallStyle.forIncomingCall(person,decline,answer).setIsVideo(notice.mode=="video"))
        }else{
            builder.addAction(R.drawable.ic_notification,deviceUiText(context,R.string.ui_reject),decline).addAction(R.drawable.ic_notification,deviceUiText(context,R.string.ui_accept),answer)
        }
        return builder.build()
    }
}

/** Direct immutable PendingIntent target; never a notification trampoline
 * through a broadcast receiver or service. External apps cannot launch it. */
class IncomingCallActionActivity:Activity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        val action=when(intent.action){
            "com.example.notifications.CALL_accept"->"accept"
            "com.example.notifications.CALL_reject"->"reject"
            else->null
        }
        val approved=IncomingCallActions.consume(this,intent.getStringExtra("event"),intent.getStringExtra("nonce"),action,System.currentTimeMillis())
        if(approved!=null){
            getSystemService(NotificationManager::class.java).cancel(IncomingCallActions.NOTIFICATION_ID)
            NotificationRoutes.incomingAction.value=approved
            // No credentials or action extras leave the private internal handoff.
            startActivity(Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        finish()
    }
}
