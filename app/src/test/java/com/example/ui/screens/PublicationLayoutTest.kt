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
import org.json.JSONArray
import java.util.concurrent.CopyOnWriteArrayList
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
        compose.onNodeWithText("إضافات المحتوى").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("مجاني").assertIsSelected()
        compose.onNodeWithText("مدفوع").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithText("سعر فتح المحتوى بالكوينز").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("حجز").assertExists()
        compose.onNodeWithText("الكاميرا").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("وصف المحتوى").assertDoesNotExist()
        compose.onNodeWithText("صورة").performClick()
        compose.onNodeWithText("أضف صورة لمحتواك").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("حجز").assertDoesNotExist()
        compose.onNodeWithTag("publicationSubmit").assertIsNotEnabled()
    }

    @Test fun serviceFieldsAndMediaAccessibleDayWithoutSubmitting() {
        compose.activity.getSharedPreferences("publish_draft_180013_service",0).edit()
            .putString("offerJson","""{"id":"acb30f43-ae36-49b9-bc1f-ad156ff5c939"}""").commit()
        compose.setContent {
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,1.3f)) {
                MyApplicationTheme(darkTheme=false) {
                    SellerPublishScreen(LayaliApi("https://example.invalid"),accountId=180013,back={})
                }
            }
        }
        compose.onNodeWithText("أضف صورة لمحتواك").performScrollTo().assertExists()
        compose.onNodeWithTag("publicationSubmit").assertIsEnabled().performClick()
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


    private fun prepareReel(account:Int, result:JSONObject, posts:CopyOnWriteArrayList<JSONObject>) {
        compose.activity.getSharedPreferences("publish_draft_${account}_reel",0).edit()
            .putString("reelJson","""{"id":"acb30f43-ae36-49b9-bc1f-ad156ff5c939"}""").commit()
        val api=LayaliApi("https://fixture.invalid",fixtureRequest={path,method,body ->
            when {
                path=="/api/reels?booking_choices=1" -> result
                path=="/api/reels" && method=="POST" -> {
                    posts.add(JSONObject(body!!.toString()))
                    JSONObject().put("id",31).put("status","published")
                }
                else -> JSONObject()
            }
        })
        compose.setContent { MyApplicationTheme(darkTheme=true) {
            SellerPublishScreen(api,initialReel=true,accountId=account,back={})
        }}
    }
    private fun choice(id:Int,owner:Int,title:String)=JSONObject().put("id",id).put("owner_id",owner)
        .put("title",title).put("category","خدمة").put("price_cents",100).put("duration_minutes",30)
    private fun choices(vararg items:JSONObject)=JSONObject().put("booking_choices_version",1)
        .put("enabled",true).put("items",JSONArray(items.toList()))

    @Test fun ordinaryReelPublishOmitsBookingServiceByDefault() {
        val posts=CopyOnWriteArrayList<JSONObject>()
        prepareReel(180021,choices(),posts)
        compose.onNodeWithText("مجاني").performScrollTo().assertIsSelected()
        compose.onNodeWithTag("publicationSubmit").assertIsEnabled().performClick()
        compose.onNodeWithTag("publicationSubmit").assertIsEnabled().performClick()
        compose.waitUntil(10_000){posts.size==1}
        assertFalse(posts[0].has("booking_service_id"))
    }

    @Test fun explicitBookingReelRequiresOwnedReviewedChoiceAndSendsOnlyItsId() {
        val account=180022
        val posts=CopyOnWriteArrayList<JSONObject>()
        prepareReel(account,choices(choice(91,account,"درس تجريبي"),choice(92,123,"خدمة حساب آخر")),posts)
        compose.onNodeWithText("حجز").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithTag("publicationSubmit").assertIsEnabled().performClick()
        compose.waitUntil(10_000){compose.onAllNodesWithText("درس تجريبي").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("خدمة حساب آخر").assertDoesNotExist()
        compose.onNodeWithTag("publicationSubmit").assertIsNotEnabled()
        compose.onNodeWithText("درس تجريبي").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithTag("publicationSubmit").assertIsEnabled().performClick()
        compose.waitUntil(10_000){posts.size==1}
        assertEquals(91,posts[0].getInt("booking_service_id"))
        assertEquals(0,posts[0].getInt("price_cents"))
        assertFalse(posts[0].getBoolean("owner_only"))
    }

    @Test fun noReviewedServiceCannotPublishBookingReel() {
        val posts=CopyOnWriteArrayList<JSONObject>()
        prepareReel(180023,choices(),posts)
        compose.onNodeWithText("حجز").performScrollTo().performClick()
        compose.onNodeWithTag("publicationSubmit").assertIsEnabled().performClick()
        compose.waitUntil(10_000){compose.onAllNodesWithText("إنشاء خدمة للمراجعة").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("publicationSubmit").assertIsNotEnabled()
        assertTrue(posts.isEmpty())
        compose.onNodeWithText("مجاني").performScrollTo().performClick()
        compose.onNodeWithTag("publicationSubmit").assertIsEnabled()
    }

    @Test fun paidReelRequiresValidCoinPriceAndOmitsBookingId() {
        val posts=CopyOnWriteArrayList<JSONObject>()
        prepareReel(180024,choices(),posts)
        compose.onNodeWithText("مدفوع").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithTag("publicationSubmit").assertIsEnabled().performClick()
        compose.onNodeWithTag("publicationSubmit").assertIsNotEnabled()
        compose.onNodeWithText("سعر فتح المحتوى بالكوينز").performScrollTo().performTextInput("65")
        compose.onNodeWithText("معاينة كما يراها المشاهد").performScrollTo().performClick()
        compose.onNodeWithText("محتوى مدفوع").assertIsDisplayed()
        compose.onNodeWithText("فتح المحتوى · 65 كوينز").assertIsDisplayed()
        compose.onNodeWithText("إغلاق المعاينة").performClick()
        compose.onNodeWithTag("publicationSubmit").assertIsEnabled().performClick()
        compose.waitUntil(10_000){posts.size==1}
        assertEquals(65,posts.single().getInt("price_cents"))
        assertFalse(posts.single().has("booking_service_id"))
    }

    @Test fun clipBoundsMatchExistingServerContract() {
        assertTrue(publicationClipValid("",""))
        assertTrue(publicationClipValid("5","30"))
        assertTrue(publicationClipValid("600",""))
        assertFalse(publicationClipValid("601",""))
        assertFalse(publicationClipValid("12","10"))
        assertFalse(publicationClipValid("5","601"))
        assertFalse(publicationClipValid("bad",""))
        assertEquals("01:05",publicationTime(65))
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
