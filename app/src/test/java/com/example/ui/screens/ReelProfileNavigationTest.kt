package com.example.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.data.api.ApiException
import com.example.data.api.LayaliApi
import com.example.data.api.SessionStore
import com.example.R
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSA-w390dp-h844dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReelProfileNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val requests = CopyOnWriteArrayList<String>()
    private val actionPayloads = CopyOnWriteArrayList<JSONObject>()
    private fun list(vararg items: JSONObject) = JSONObject().put("items", JSONArray(items.toList()))
    private fun person(id: Int, name: String) = JSONObject().put("id",id).put("public_id","12345")
        .put("display_name",name).put("level",1).put("following",false)
    private fun openFixture(owner: Any?, refresh: (() -> JSONObject)? = null, bookingOffer: JSONObject? = null, preferenceResult: ((JSONObject)->JSONObject)? = null, result: () -> JSONObject = { person(82,"صاحب المقطع التجريبي") }) {
        val reel = JSONObject().put("id",31).put("owner_name","صاحب المقطع التجريبي")
            .put("video_url","").put("locked",false).put("price_cents",0).put("following",false).put("caption","مقطع تجريبي")
        if (bookingOffer != null) reel.put("booking_service",bookingOffer)
        if (owner != null) reel.put("owner_id",owner)
        val session = object: SessionStore {
            override fun read() = "synthetic-session-not-real-credentials"
            override fun write(token: String) = Unit
            override fun clear() = Unit
        }
        val origin="https://fixture.invalid"
        val api=LayaliApi(origin,session,fixtureRequest={ path, method, payload ->
            requests.add(path)
            when {
                path == "/api/me" -> person(71,"حساب الاختبار")
                path == "/api/creators/82" -> result()
                path == "/api/reels?reel_id=31" && refresh != null -> refresh()
                path == "/api/reels/31/action" && method=="POST" && preferenceResult!=null -> {
                    val actual=payload ?: error("Missing synthetic action payload")
                    actionPayloads.add(JSONObject(actual.toString()))
                    preferenceResult(actual)
                }
                path.startsWith("/api/reels") -> list(reel)
                path == "/api/wallet" -> JSONObject().put("available_cents",0)
                path == "/health/" -> JSONObject()
                else -> list()
            }
        })
        compose.setContent { ServerAppScreenContent(origin,testApi=api) }
        waitText("الريلز")
        compose.onNodeWithText("الريلز").performClick()
        waitAvatar()
    }
    private fun waitText(text:String) = compose.waitUntil(10_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }
    private fun waitAvatar() = compose.waitUntil(10_000) {
        compose.onAllNodesWithContentDescription("فتح ملف صاحب الريل").fetchSemanticsNodes().isNotEmpty()
    }
    private fun tapAvatar() = compose.onNodeWithContentDescription("فتح ملف صاحب الريل").performClick()

    private fun bookingSummary() = JSONObject().put("id",91).put("title","درس لغة تجريبي").put("category","خدمة")
    private fun bookingResponse(serviceId:Int=91) = list(JSONObject().put("id",31).put("owner_id",82)
        .put("locked",false).put("price_cents",0).put("booking_service", bookingSummary()
            .put("id",serviceId).put("owner_id",82).put("source_reel_id",31)
            .put("price_cents",100).put("duration_minutes",30).put("description","وصف درس تجريبي")))

    @Test fun ordinaryReelShowsActualCaptionAndNeverOffersBooking() {
        openFixture(82)
        compose.onNodeWithText("مقطع تجريبي").assertIsDisplayed()
        compose.onNodeWithText("فيديو").assertIsDisplayed()
        compose.onNodeWithText("احجز الآن").assertDoesNotExist()
    }

    @Test fun serviceReelReadsExactCurrentDetailBeforeAnyBooking() {
        openFixture(82, refresh={ bookingResponse() }, bookingOffer=bookingSummary())
        compose.onNodeWithText("درس لغة تجريبي").assertIsDisplayed()
        compose.onNodeWithText("احجز الآن").performClick()
        waitText("حجز الخدمة")
        compose.onNodeWithText("وصف درس تجريبي").assertIsDisplayed()
        assertEquals(1, requests.count { it == "/api/reels?reel_id=31" })
        assertFalse(requests.any { it == "/api/bookings" })
    }

    @Test fun mismatchedServiceFailsClosedBeforeBooking() {
        openFixture(82, refresh={ bookingResponse(92) }, bookingOffer=bookingSummary())
        compose.onNodeWithText("احجز الآن").performClick()
        waitText("الخدمة غير متاحة حاليًا.")
        compose.onNodeWithText("حجز الخدمة").assertDoesNotExist()
        assertFalse(requests.any { it == "/api/bookings" })
    }


    private fun openReelOptions() {
        compose.onNodeWithContentDescription("خيارات الريل").performClick()
        waitText("خيارات الريل")
    }

    @Test fun optionsSaveReflectsOnlyConfirmedServerBoolean() {
        openFixture(82, preferenceResult={ payload ->
            JSONObject().put("saved",payload.optBoolean("enabled")).put("hidden",false)
        })
        openReelOptions()
        compose.onNodeWithText("حفظ الريل").performClick()
        compose.waitUntil(10_000){compose.onAllNodesWithText("حفظ الريل").fetchSemanticsNodes().isEmpty()}
        openReelOptions()
        compose.onNodeWithText("إزالة من المحفوظات").assertIsDisplayed().performClick()
        compose.waitUntil(10_000){actionPayloads.size==2}
        assertEquals(listOf(true,false),actionPayloads.map{it.optBoolean("enabled")})
        assertTrue(actionPayloads.all{it.optString("action")=="saved"})
    }

    @Test fun unacknowledgedHideNeverRemovesReelOrClosesOptions() {
        openFixture(82, preferenceResult={ JSONObject().put("saved",false).put("hidden",false) })
        openReelOptions()
        compose.onNodeWithText("غير مهتم بهذا الريل").performClick()
        waitText("لم يؤكد الخادم اختيارك. أعد المحاولة.")
        compose.onNodeWithText("غير مهتم بهذا الريل").assertIsDisplayed()
        assertEquals(1,actionPayloads.size)
        assertEquals("hidden",actionPayloads[0].optString("action"))
        compose.onNodeWithText("إغلاق").performClick()
        waitAvatar()
    }

    @Test fun confirmedHideRemovesExactlyTheShownReel() {
        openFixture(82, preferenceResult={ JSONObject().put("saved",false).put("hidden",true) })
        openReelOptions()
        compose.onNodeWithText("غير مهتم بهذا الريل").performClick()
        compose.waitUntil(10_000){compose.onAllNodesWithContentDescription("فتح ملف صاحب الريل").fetchSemanticsNodes().isEmpty()}
        assertEquals(1,actionPayloads.size)
        assertEquals("hidden",actionPayloads[0].optString("action"))
    }

    @Test fun reportOptionOpensPrefilledFormWithoutSubmitting() {
        openFixture(82)
        openReelOptions()
        compose.onNodeWithText("الإبلاغ عن الريل").performClick()
        waitText("سبب البلاغ")
        compose.onNodeWithText("رقم العنصر").assertExists()
        compose.onNodeWithText("31").assertExists()
        assertFalse(requests.contains("/api/reports"))
    }

    @Test fun ownReelNeverOffersSelfReport() {
        openFixture(71)
        openReelOptions()
        compose.onNodeWithText("الإبلاغ عن الريل").assertDoesNotExist()
    }

    @Test fun actualAvatarOpensCreatorAndReturnsToCachedReel() {
        openFixture(82)
        val before=requests.count { it.startsWith("/api/reels") }
        tapAvatar(); waitText("حساب المستخدم")
        compose.onNodeWithText("صاحب المقطع التجريبي").assertExists()
        compose.onNodeWithContentDescription("رجوع").performClick();waitAvatar()
        assertTrue(requests.contains("/api/creators/82"))
        assertEquals(before,requests.count { it.startsWith("/api/reels") })
    }
    @Test fun unavailableCreatorDoesNotLeaveReel() {
        openFixture(82) { throw ApiException("creator_unavailable") }
        tapAvatar();waitText("الحساب غير متاح حاليًا.")
        compose.onNodeWithContentDescription("فتح ملف صاحب الريل").assertExists()
        compose.onNodeWithText("حساب المستخدم").assertDoesNotExist()
    }
    @Test fun missingOwnerDoesNotNavigateOrRequestZero() {
        openFixture(null);tapAvatar();waitText("هذا الملف غير متاح حاليًا.")
        compose.onNodeWithContentDescription("فتح ملف صاحب الريل").assertExists()
        assertFalse(requests.contains("/api/creators/0"))
    }
    @Test fun wrongCreatorResponseDoesNotNavigate() {
        openFixture("82") { person(83,"wrong id") };tapAvatar();waitText("هذا الملف غير متاح حاليًا.")
        compose.onNodeWithText("wrong id").assertDoesNotExist()
    }
    @Test fun selfAvatarKeepsBackRoute() {
        openFixture(71);tapAvatar();waitText("العودة إلى الريلز")
        compose.onNodeWithText("العودة إلى الريلز").performClick();waitAvatar()
        assertFalse(requests.contains("/api/creators/71"))
    }

    @Test fun retryUsesExactAuthorizedGetAndFailsClosedWhenLocked() {
        openFixture(82, refresh = {
            list(JSONObject().put("id",31).put("locked",true).put("video_url","https://fixture.invalid/forbidden"))
        })
        compose.onNodeWithText("إعادة المحاولة").performClick()
        waitText("هذا الريل غير متاح حاليًا.")
        assertEquals(1, requests.count { it == "/api/reels?reel_id=31" })
        assertFalse(requests.any { it.contains("/unlock") || it.contains("/like") })
        compose.onNodeWithContentDescription("فتح ملف صاحب الريل").assertExists()
    }
    @Test fun freshReelGrantRequiresExactUnlockedFirstPartyMedia() {
        val origin="https://fixture.invalid"
        val url="$origin/api/media/12345678-1234-1234-1234-123456789abc?grant=synthetic"
        fun row(id:Int=31, locked:Any=false, video:String=url)=JSONObject()
            .put("id",id).put("locked",locked).put("video_url",video)
        assertEquals(url,freshReelPlaybackUrl(list(row()),31,origin,""))
        assertNull(freshReelPlaybackUrl(list(row(id=32)),31,origin,""))
        assertNull(freshReelPlaybackUrl(list(row(locked=true)),31,origin,""))
        assertNull(freshReelPlaybackUrl(list(row(locked="false")),31,origin,""))
        assertNull(freshReelPlaybackUrl(list(row(video="https://outside.invalid/private")),31,origin,""))
        assertNull(freshReelPlaybackUrl(list(row(video="$origin/other")),31,origin,""))
        assertNull(freshReelPlaybackUrl(list(row(),row()),31,origin,""))
        assertNull(freshReelPlaybackUrl(list(),31,origin,""))
    }
    @Test fun sanitizeIdsAndDuplicatePagerRows() {
        val rows=listOf(JSONObject().put("id",31), JSONObject().put("id",31),
            JSONObject().put("id","32"), JSONObject().put("id","bad"), JSONObject().put("id",0),
            JSONObject().put("id",12.5),JSONObject().put("id",Long.MAX_VALUE),JSONObject())
        assertEquals(listOf(31,32),validReelRows(rows).map { it.positiveServerId("id") })
        assertNull(JSONObject().put("owner_id",0).positiveServerId("owner_id"))
    }
    @Test fun portraitLandscapeAndSquareUseUniformFitAndNativePlayerFit() {
        for (src in listOf(Size(1080f,1920f),Size(1920f,1080f),Size(1200f,1200f))) {
            val dst=Size(390f,844f);val scale=OpenedMediaScale.computeScaleFactor(src,dst)
            assertEquals(scale.scaleX,scale.scaleY,0.0001f)
            assertTrue(src.width*scale.scaleX <= dst.width+0.01f)
            assertTrue(src.height*scale.scaleY <= dst.height+0.01f)
            assertTrue(kotlin.math.abs(src.width*scale.scaleX-dst.width)<0.01f ||
                kotlin.math.abs(src.height*scale.scaleY-dst.height)<0.01f)
        }
        compose.runOnIdle {
            val view=android.view.LayoutInflater.from(compose.activity).inflate(R.layout.reel_video_player,null,false) as PlayerView
            assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT,view.resizeMode)
        }
    }
}
