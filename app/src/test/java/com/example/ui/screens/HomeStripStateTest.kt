package com.example.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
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
class HomeStripStateTest {
    @get:Rule val compose=createComposeRule()
    @Test fun loadingFailureAndMissingSafeCoversNeverFabricateLiveOrReelCards(){
        val waiting=mutableStateOf(true)
        val failure=mutableStateOf(false)
        val room=JSONObject().put("id","real-fixture").put("status","active")
            .put("owner_name","اختبار حقيقي").put("viewers",17)
        val privateReel=JSONObject().put("id",51).put("owner_only",true)
            .put("preview_url","https://fixture.invalid/private").put("price_cents",0)
        val unverifiedPaid=JSONObject().put("id",52).put("owner_only",false)
            .put("preview_url","https://fixture.invalid/paid").put("price_cents",100).put("locked",true)
        var browses=0
        var openings=0
        compose.setContent {
            MyApplicationTheme {
                Column {
                    RelaxiaActiveHomeStreams(listOf(room),waiting.value,failure.value,
                        onOpenRoom={openings++},onBrowse={browses++})
                    ServerHomeReelCovers(listOf(privateReel,unverifiedPaid),{openings++},{browses++},
                        loading=waiting.value,unavailable=failure.value)
                }
            }
        }
        compose.onNodeWithText("جارٍ التحقق من البث المباشر…").assertIsDisplayed()
        compose.onNodeWithText("جارٍ تحميل الريلز…").assertIsDisplayed()
        compose.onNodeWithText("مباشر").assertDoesNotExist()
        compose.runOnIdle{waiting.value=false;failure.value=true}
        compose.onNodeWithText("تعذّر تحميل البث المباشر").assertIsDisplayed()
        compose.onNodeWithText("تعذّر تحميل الريلز").assertIsDisplayed()
        compose.onNodeWithText("مباشر").assertDoesNotExist()
        compose.onNodeWithText("استعراض").performClick()
        compose.runOnIdle{assertEquals(1,browses);assertEquals(0,openings);failure.value=false}
        compose.onNodeWithContentDescription("اختبار حقيقي",substring=true).assertIsDisplayed()
        compose.onNodeWithText("معاينات الريلز غير متاحة الآن").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("تشغيل").assertCountEquals(0)
        compose.onNodeWithContentDescription("اختبار حقيقي",substring=true).performClick()
        compose.runOnIdle{assertEquals(1,openings)}
    }
}
