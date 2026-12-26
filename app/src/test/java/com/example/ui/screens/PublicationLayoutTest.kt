package com.example.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.example.data.api.LayaliApi
import com.example.ui.theme.MyApplicationTheme
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w320dp-h760dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PublicationLayoutTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()

    @Test fun reelAndPhotoLargeRtlAccessibleWithoutSubmitting() {
        compose.setContent {
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,1.3f)) {
                MyApplicationTheme(darkTheme=true) {
                    SellerPublishScreen(LayaliApi("https://example.invalid"),initialReel=true,accountId=180012,back={})
                }
            }
        }
        compose.onNodeWithTag("publicationSubmit").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("الكاميرا").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("وصف المحتوى").performScrollTo().performTextInput("اختبار")
        compose.onNodeWithText("6 / 500").assertExists()
        compose.onNodeWithText("اختيار صورة الغلاف").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("أنا فقط").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithText("السماح بالتعليقات").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("صورة").performClick()
        compose.onNodeWithText("أضف صورة لمحتواك").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("اختيار صورة الغلاف").assertDoesNotExist()
        compose.onNodeWithTag("publicationSubmit").assertIsNotEnabled()
    }

    @Test fun serviceFieldsAndMediaAccessibleDayWithoutSubmitting() {
        compose.setContent {
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,1.3f)) {
                MyApplicationTheme(darkTheme=false) {
                    SellerPublishScreen(LayaliApi("https://example.invalid"),accountId=180013,back={})
                }
            }
        }
        compose.onNodeWithText("أضف صورة لمحتواك").performScrollTo().assertExists()
        compose.onNodeWithText("عنوان العرض").performScrollTo().performTextInput("عرض تجريبي")
        compose.onNodeWithText("شروط الخدمة والإلغاء").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("السماح بالتعليقات").performScrollTo().assertExists()
        compose.onNodeWithTag("publicationSubmit").assertIsDisplayed().assertIsNotEnabled()
    }

    @Test fun corruptedOrIncompleteSavedDraftNeverEnablesPublish() {
        val account=180014
        compose.activity.getSharedPreferences("publish_draft_${account}_reel",0).edit()
            .putString("reelJson","{invalid") .commit()
        compose.activity.getSharedPreferences("publish_draft_${account}_photo",0).edit()
            .putString("offerJson", """{"id":null}""").commit()
        compose.setContent {
            MyApplicationTheme(darkTheme=true) {
                SellerPublishScreen(LayaliApi("https://example.invalid"),initialReel=true,accountId=account,back={})
            }
        }
        compose.onNodeWithTag("publicationSubmit").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("صورة").performClick()
        compose.onNodeWithTag("publicationSubmit").assertIsDisplayed().assertIsNotEnabled()
        assertFalse(publicationMediaReady(JSONObject().put("id",JSONObject.NULL)))
        assertFalse(publicationMediaReady(JSONObject().put("id","garbage")))
        assertTrue(publicationMediaReady(JSONObject().put("id","acb30f43-ae36-49b9-bc1f-ad156ff5c939")))
    }

    @Test fun workStatusNeverCallsMediaPreparationPublishing() {
        assertEquals("جارٍ قراءة الملف…",publicationWorkStatus(PublicationWork.MEDIA,-1f))
        assertEquals("رفع الملف · 50٪",publicationWorkStatus(PublicationWork.MEDIA,.5f))
        assertEquals("جارٍ تجهيز الملف…",publicationWorkStatus(PublicationWork.MEDIA,1f))
        assertEquals("جارٍ قراءة الغلاف…",publicationWorkStatus(PublicationWork.COVER,-1f))
        assertEquals("جارٍ النشر…",publicationWorkStatus(PublicationWork.PUBLISH,-1f))
    }

    @Test fun successRoutingAndConfirmationGuard() {
        assertFalse(publicationConfirmed(JSONObject().put("status","pending").put("id",8)))
        assertFalse(publicationConfirmed(JSONObject().put("status","published")))
        assertTrue(publicationConfirmed(JSONObject().put("status","published").put("id",8)))
        var view=0;var home=0;var next=0
        compose.setContent {
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,1.5f)) {
                MyApplicationTheme(darkTheme=true){
                    PublicationSuccess("reel",true,true,{view++},{home++},{next++})
                }
            }
        }
        compose.onNodeWithText("تم النشر بنجاح").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("خاص · أنت فقط").performScrollTo().assertExists()
        compose.onNodeWithText("مشاهدة المنشور").performScrollTo().performClick()
        compose.onNodeWithText("العودة إلى الرئيسية").performScrollTo().performClick()
        compose.onNodeWithText("إنشاء منشور آخر").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1,view); assertEquals(1,home); assertEquals(1,next) }
    }
}
