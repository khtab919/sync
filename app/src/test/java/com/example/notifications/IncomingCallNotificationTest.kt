package com.example.notifications

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class IncomingCallNotificationTest {
    private val now=1_000_000L
    private val call="00000000-0000-4000-8000-000000000001"
    private val ctx:Context=ApplicationProvider.getApplicationContext()
    private val payload=mapOf("category" to "calls","target" to call,"account_id" to "7",
        "event_id" to "10","call_mode" to "video","expires_at_ms" to (now+45_000).toString())
    private fun notice()=incomingCallNotice(payload,7,now)!!
    @Before fun prepare(){IncomingCallActions.switchAccount(ctx,7);IncomingCallActions.clear(ctx)}
    @After fun clean(){IncomingCallActions.switchAccount(ctx,0);IncomingCallActions.clear(ctx);NotificationRoutes.incomingAction.value=null;NotificationRoutes.pending.value=null}

    @Test fun validPushRequiresExactAccountCanonicalCallAndShortExpiry(){
        assertEquals(call,notice().callId)
        assertNull(incomingCallNotice(payload,8,now))
        assertNull(incomingCallNotice(payload+("target" to "not-a-call"),7,now))
        assertNull(incomingCallNotice(payload+("expires_at_ms" to now.toString()),7,now))
        assertNull(incomingCallNotice(payload+("expires_at_ms" to (now+61_000).toString()),7,now))
        assertNull(incomingCallNotice(payload+("call_mode" to "unknown"),7,now))
        assertNull(incomingCallNotice(payload-"expires_at_ms",7,now))
        assertNull(incomingCallNotice(payload+("event_id" to "0"),7,now))
    }
    @Test fun immutableActionProofIsAccountBoundSingleUseAndReplaySafe(){
        val n=notice()
        val proof=IncomingCallActions.issue(ctx,n,now)!!
        assertEquals(proof,IncomingCallActions.issue(ctx,n,now))
        assertNull(IncomingCallActions.consume(ctx,n.eventId,"forged","accept",now))
        assertNull(IncomingCallActions.consume(ctx,n.eventId,proof,"unexpected",now))
        assertEquals(IncomingCallAction(n,"accept"),IncomingCallActions.consume(ctx,n.eventId,proof,"accept",now))
        assertNull(IncomingCallActions.consume(ctx,n.eventId,proof,"reject",now))
        assertNull(IncomingCallActions.issue(ctx,n,now))
        val newer=n.copy(eventId="11",callId="00000000-0000-4000-8000-000000000002")
        val secondProof=IncomingCallActions.issue(ctx,newer,now)!!
        assertNull(IncomingCallActions.issue(ctx,n,now))
        IncomingCallActions.switchAccount(ctx,8)
        assertNull(IncomingCallActions.consume(ctx,newer.eventId,secondProof,"accept",now))
    }
    @Test fun expiryAndPublicIntentCannotCreateAnAction(){
        val n=notice();val proof=IncomingCallActions.issue(ctx,n,now)!!
        assertNull(IncomingCallActions.consume(ctx,n.eventId,proof,"accept",n.expiresAt))
        NotificationRoutes.accept(Intent(ctx,MainActivity::class.java).putExtra("category","calls")
            .putExtra("target",call).putExtra("account_id","7").putExtra("call_action","accept"))
        assertNull(NotificationRoutes.incomingAction.value)
    }
    @Test fun actualCallStyleContainsPrivateDistinctActionsAndNoFullScreenIntent(){
        val n=notice();val proof=IncomingCallActions.issue(ctx,n,now)!!
        val content=PendingIntent.getActivity(ctx,101,Intent(ctx,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        val alert=IncomingCallActions.notification(ctx,n,proof,content,now)
        assertEquals(Notification.CATEGORY_CALL,alert.category)
        assertEquals(Notification.VISIBILITY_PRIVATE,alert.visibility)
        assertNull(alert.fullScreenIntent)
        assertEquals(45_000L,alert.timeoutAfter)
        val actions=alert.actions.filter{it.actionIntent!=null}.map{shadowOf(it.actionIntent).savedIntent}
        assertEquals(setOf("com.example.notifications.CALL_accept","com.example.notifications.CALL_reject"),actions.map{it.action}.toSet())
        assertTrue(actions.all{it.component?.className==IncomingCallActionActivity::class.java.name})
        assertFalse(ctx.packageManager.getActivityInfo(ComponentName(ctx,IncomingCallActionActivity::class.java),0).exported)
    }
    @Test fun APIActionOnlyMatchesOwnStillRingingCall(){
        val n=notice();val action=IncomingCallAction(n,"reject")
        val row=JSONObject().put("id",call).put("callee_id",7).put("mode","video").put("status","ringing")
        assertFalse(canApplyIncomingCallAction(action,7,now,row)) // older/rolled-back server has no atomic ringing precondition
        row.put("notification_actions_version",1)
        assertTrue(canApplyIncomingCallAction(action,7,now,row))
        assertFalse(canApplyIncomingCallAction(action,8,now,row))
        assertFalse(canApplyIncomingCallAction(action,7,n.expiresAt,row))
        row.put("status","accepted")
        assertFalse(canApplyIncomingCallAction(action,7,now,row))
        row.put("status","ringing").put("callee_id",8)
        assertFalse(canApplyIncomingCallAction(action,7,now,row))
        row.put("callee_id",7).put("id","00000000-0000-4000-8000-000000000002")
        assertFalse(canApplyIncomingCallAction(action,7,now,row))
    }
}
