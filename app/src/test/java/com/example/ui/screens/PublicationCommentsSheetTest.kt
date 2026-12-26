package com.example.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.example.data.api.LayaliApi
import com.example.ui.theme.MyApplicationTheme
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
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w320dp-h760dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PublicationCommentsSheetTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private fun response(vararg texts:String):JSONObject {
        val rows=JSONArray()
        texts.forEachIndexed{i,body->rows.put(JSONObject().put("id",i+1)
            .put("name","مستخدم تجريبي").put("public_id","12345").put("body",body))}
        return JSONObject().put("items",rows).put("comment_count",texts.size)
    }
    @Test fun actualSheetLoadsAndConfirmsCommentWithRealCount() {
        val calls=CopyOnWriteArrayList<Triple<String,String,String?>>()
        val count=AtomicLong(-1)
        val api=LayaliApi("https://example.invalid",fixtureRequest={path,method,body->
            calls+=Triple(path,method,body?.optString("body"))
            if(method=="POST") response("رد تجريبي","تعليق أول") else response("تعليق أول")
        })
        compose.setContent {
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,1.3f)){
                MyApplicationTheme(darkTheme=true) {
                    Column {
                        PublicationComments(api,"photo",41,1,onCount={count.set(it)})
                    }
                }
            }
        }
        compose.onNodeWithText("تعليق 1").performClick()
        compose.onNodeWithTag("publication-comment-sheet").assertIsDisplayed()
        compose.waitUntil(10000){compose.onAllNodesWithText("تعليق أول").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("تعليق أول").assertIsDisplayed()
        compose.onNodeWithText("اكتب تعليقًا…").performTextInput("رد تجريبي")
        compose.onNodeWithText("إرسال").assertIsEnabled().performClick()
        compose.waitUntil(10000){calls.size==2&&count.get()==2L}
        compose.onNodeWithText("رد تجريبي").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(2L,count.get())
            assertEquals(listOf(Triple("/api/publications/photo/41/comments","GET",null),
                Triple("/api/publications/photo/41/comments","POST","رد تجريبي")),calls)
        }
        val out=File("build/reference-previews/phone-320-comments-after.png")
        out.parentFile?.mkdirs()
        compose.onNodeWithTag("publication-comment-sheet").captureToImage().asAndroidBitmap().let { bitmap ->
            out.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
        }
        compose.onNodeWithContentDescription("إغلاق التعليقات").performClick()
        compose.onNodeWithTag("publication-comment-sheet").assertDoesNotExist()
    }
    @Test fun failedSendPreservesDraftAndRetryUsesSamePublication() {
        val sent=CopyOnWriteArrayList<String>();var attempts=0
        val api=LayaliApi("https://example.invalid",fixtureRequest={path,method,body->
            check(path=="/api/publications/reel/42/comments")
            if(method=="POST"){
                sent+=body!!.getString("body")
                if(++attempts==1)throw IllegalStateException("fixture")
                response("مسودة")
            }else response()
        })
        compose.setContent { MyApplicationTheme(darkTheme=false){PublicationComments(api,"reel",42)} }
        compose.onNodeWithText("التعليقات").performClick()
        compose.waitUntil(10000){compose.onAllNodesWithText("كن أول من يعلّق").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("كن أول من يعلّق").assertIsDisplayed()
        compose.onNodeWithText("اكتب تعليقًا…").performTextInput("مسودة")
        compose.onNodeWithText("إرسال").performClick()
        compose.waitUntil(10000){compose.onAllNodesWithText("تعذّر تحديث التعليقات. لم يُمسح نصك.").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("تعذّر تحديث التعليقات. لم يُمسح نصك.").assertExists()
        compose.onNodeWithText("مسودة").assertExists()
        compose.onNodeWithText("إرسال").performClick()
        compose.onNodeWithText("مسودة").assertExists()
        compose.waitUntil(10000){sent.size==2}
        compose.runOnIdle { assertEquals(listOf("مسودة","مسودة"),sent) }
    }

    @Test fun safeReelShareAndPrivateThumbnailCacheContract(){
        val origin="https://fixture.invalid"
        val row=JSONObject().put("id",41).put("owner_only",false).put("locked",false).put("price_cents",0)
            .put("share_url","$origin/s/reel/41")
        assertEquals("$origin/s/reel/41",reelShareReference(row,origin))
        for(url in listOf("https://foreign.invalid/s/reel/41","$origin/s/reel/41?grant=test","$origin/api/media/41?grant=test","")){
            val changed=JSONObject(row.toString()).put("share_url",url)
            assertNull(reelShareReference(changed,origin))
        }
        assertNull(reelShareReference(JSONObject(row.toString()).put("price_cents",1),origin))
        assertNull(reelShareReference(JSONObject(row.toString()).put("owner_only",true),origin))
        assertNull(reelShareReference(JSONObject(row.toString()).put("locked",true),origin))
        assertTrue(isPrivateMediaGrant("$origin/api/media/abc?grant=test"))
        assertFalse(isPrivateMediaGrant("$origin/api/media/abc"))
    }
}
