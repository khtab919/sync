package com.example.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import com.example.data.api.LayaliApi
import com.example.data.api.SessionStore
import org.json.JSONObject
import org.json.JSONArray
import java.util.concurrent.CopyOnWriteArrayList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w320dp-h700dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConversationProfileSearchUiTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    @Test fun profileIdentityIsOneActionWithSeparateCallControls() {
        var profile=0;var audio=0;var video=0
        compose.setContent { MyApplicationTheme {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.width(320.dp)) {
                    ChatHeader("نور",{}, {audio++},{},true, publicId="23456",
                        video={video++},openProfile={profile++})
                }
            }
        } }
        compose.onNodeWithText("نور").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("بدء اتصال").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("اتصال فيديو").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1,profile);assertEquals(1,audio);assertEquals(1,video) }
    }
    @Test fun actualNewConversationSearchUsesOnlyCanonicalPublicId() {
        val requests=CopyOnWriteArrayList<String>()
        val origin="https://fixture.invalid"
        fun syntheticPerson(id:Int,name:String,publicId:String)=JSONObject().put("id",id).put("display_name",name).put("public_id",publicId)
        val session=object:SessionStore {
            override fun read()="synthetic-session"
            override fun write(token:String)=Unit
            override fun clear()=Unit
        }
        val api=LayaliApi(origin,session,fixtureRequest={path,method,_ ->
            requests.add("$method $path")
            when {
                path=="/api/me" -> syntheticPerson(41,"حساب الاختبار","12345")
                path=="/api/accounts/search?q=23456" -> JSONObject().put("items",JSONArray(listOf(syntheticPerson(82,"نور","23456"))))
                else -> JSONObject().put("items",JSONArray())
            }
        })
        compose.setContent {ServerAppScreenContent(origin,testApi=api)}
        compose.waitUntil(10_000){compose.onAllNodesWithText("الرسائل").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("الرسائل").performClick()
        compose.waitUntil(10_000){compose.onAllNodesWithText("محادثة جديدة").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("محادثة جديدة").performClick()
        compose.onNodeWithText("الاسم الظاهر أو رقم الحساب").performTextInput("٢٣٤٥٦")
        compose.waitUntil(10_000){compose.onAllNodesWithText("نور").fetchSemanticsNodes().isNotEmpty()}
        assertTrue(requests.contains("GET /api/accounts/search?q=23456"))
        assertFalse(requests.any{it.contains("/api/accounts/search?q=%D9")})
        assertFalse(requests.any{it.startsWith("POST /api/messages/")})
        compose.onNodeWithText("ID: 23456").assertIsDisplayed()
        val output=File("build/reference-previews/new-chat-public-id-320.png")
        output.parentFile?.mkdirs()
        compose.runOnIdle {
            val view=compose.activity.findViewById<View>(android.R.id.content)
            val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            output.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            bitmap.recycle()
        }
    }

    @Test fun photoDecisionRequiresReadyPreviewAndExplicitConfirmation() {
        var confirmations=0;var cancellations=0
        var ready by mutableStateOf(false)
        var deleting by mutableStateOf(false)
        compose.setContent { MyApplicationTheme(darkTheme=true) {
            ProfilePhotoDecisionDialog(deleting,ready,onCancel={cancellations++},onConfirm={confirmations++})
        } }
        compose.onNodeWithText("معاينة صورة الملف").assertIsDisplayed()
        compose.onNodeWithText("تأكيد الصورة").assertIsNotEnabled()
        compose.onNodeWithText("إلغاء").performClick()
        compose.runOnIdle { assertEquals(0,confirmations);assertEquals(1,cancellations);ready=true }
        compose.onNodeWithText("تأكيد الصورة").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1,confirmations);deleting=true }
        compose.onNodeWithText("حذف صورة الملف؟").assertIsDisplayed()
        compose.onNodeWithText("تأكيد الحذف").performClick()
        compose.runOnIdle { assertEquals(2,confirmations) }
    }

    @Test fun searchFieldTypingAndClearAt320Dp() {
        var result=""
        compose.setContent { MyApplicationTheme {
            var query by remember { mutableStateOf("") }
            Surface(Modifier.fillMaxSize()) {
                Column { ConversationSearchField(query) {query=it;result=it} }
            }
        } }
        compose.onNode(hasSetTextAction()).assertIsDisplayed().performTextInput("٢٣٤٥٦")
        compose.runOnIdle { assertEquals("٢٣٤٥٦",result) }
        compose.onNodeWithContentDescription("مسح البحث").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("",result) }
    }
}
