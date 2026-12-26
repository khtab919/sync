package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.example.data.api.LayaliApi
import com.example.data.api.SessionStore
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w320dp-h760dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotificationOpeningReadUiTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()

    @Test fun openingMalformedSnapshotNeverReadsAndRetryUsesExactServerSnapshot() {
        val allowValid=AtomicBoolean(false)
        val read=AtomicBoolean(false)
        val posted=CopyOnWriteArrayList<JSONObject>()
        val origin="https://fixture.invalid"
        val session=object:SessionStore {
            override fun read()="synthetic-notification-owner"
            override fun write(token:String)=Unit
            override fun clear()=Unit
        }
        val api=LayaliApi(origin,session,fixtureRequest={path,method,body ->
            when {
                path=="/api/me" -> JSONObject().put("id",41).put("display_name","حساب اختباري").put("public_id","12345")
                path=="/api/notifications?read_snapshot=1" -> if(!allowValid.get()) syntheticNotices("0",syntheticNotice())
                    .put("read_snapshot_state","ready").put("read_snapshot_token","not-to-be-used").put("read_snapshot_count",1)
                    else syntheticNotices(1,syntheticNotice()).put("read_snapshot_state","ready")
                        .put("read_snapshot_token","fictional-snapshot-1").put("read_snapshot_count",1)
                path=="/api/notifications" && method=="POST" -> {posted.add(JSONObject(body.toString()));read.set(true);JSONObject().put("read",1).put("unread",0)}
                path.startsWith("/api/notifications") -> if(read.get())syntheticNotices(0,syntheticNotice(readAt="2026-12-26T08:02:00+00:00"))else syntheticNotices(1,syntheticNotice())
                else -> JSONObject().put("items",JSONArray())
            }
        })
        compose.setContent {ServerAppScreenContent(origin,testApi=api)}
        compose.waitUntil(10_000){compose.onAllNodesWithContentDescription("الإشعارات").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithContentDescription("الإشعارات").performClick()
        compose.waitUntil(10_000){compose.onAllNodesWithText("تعذّر التحقق من الإشعارات. لم تتغير حالة القراءة. أعد المحاولة.").fetchSemanticsNodes().isNotEmpty()}
        assertTrue(posted.isEmpty())
        compose.onNodeWithText("لا توجد إشعارات").assertDoesNotExist()
        allowValid.set(true)
        compose.onNodeWithText("إعادة المحاولة").performClick()
        compose.waitUntil(10_000){posted.size==1&&compose.onAllNodesWithText("إشعار تجريبي").fetchSemanticsNodes().isNotEmpty()}
        compose.waitUntil(10_000){compose.onAllNodesWithText("تعليم كمقروء").fetchSemanticsNodes().isEmpty()}
        assertEquals("fictional-snapshot-1",posted.single().getString("read_snapshot_token"))
        assertFalse(posted.single().has("ids"))
        val output=File("build/reference-previews/notification-validated-320.png")
        output.parentFile?.mkdirs()
        compose.runOnIdle {
            val view=compose.activity.findViewById<View>(android.R.id.content)
            val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap));output.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
        }
    }
}
