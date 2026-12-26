package com.example.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.ui.theme.MyApplicationTheme
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w320dp-h760dp-port-mdpi")
class ServerHomeReelCoversTest {
    @get:Rule val compose=createComposeRule()

    @Test fun smallRtlLayoutOnlyShowsSafeCoversAndNavigatesWithoutPlayback() {
        var opened=0
        var all=0
        fun reel(id:Int,title:String,cover:String="",locked:Boolean=false,ownerOnly:Boolean=false)=
            JSONObject().put("id",id).put("caption",title).put("preview_url",cover)
                .put("locked",locked).put("owner_only",ownerOnly).put("price_cents",if(locked)100 else 0)
        val rows=listOf(reel(1,"فيديو مجاني","https://example.invalid/free"),
            reel(2,"فيديو مدفوع","https://example.invalid/blur",true).put("preview_safe",true),
            reel(3,"بلا غلاف"),reel(4,"خاص","https://example.invalid/private",ownerOnly=true),reel(5,"خام مدفوع","https://example.invalid/raw",true))
        compose.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    ServerHomeReelCovers(rows,{opened=it},{all++}) { url, modifier ->
                        Box(modifier.semantics { contentDescription = url.substringAfterLast("/") })
                    }
                }
            }
        }
        compose.onNodeWithText("ريلز مقترحة").assertIsDisplayed()
        compose.onNodeWithContentDescription("فيديو مجاني").assertIsDisplayed()
        compose.onNodeWithContentDescription("فيديو مدفوع").assertIsDisplayed()
        compose.onNodeWithContentDescription("blur",useUnmergedTree=true).assertIsDisplayed()
        compose.onNodeWithContentDescription("بلا غلاف").assertDoesNotExist()
        compose.onNodeWithContentDescription("خاص").assertDoesNotExist()
        compose.onNodeWithContentDescription("خام مدفوع").assertDoesNotExist()
        compose.onNodeWithContentDescription("فيديو مجاني").performClick()
        compose.onNodeWithContentDescription("عرض الكل").performClick()
        compose.runOnIdle { assertEquals(1,opened); assertEquals(1,all) }
    }
}
