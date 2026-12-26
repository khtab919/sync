package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.example.data.api.LayaliApi
import com.example.data.api.SessionStore
import com.example.ui.theme.MyApplicationTheme
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Real Android UI render using synthetic-only responses; never connects to a server or captures production media. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w390dp-h844dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Reel1140SyntheticPreviewTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private val fixtureOrigin="https://fixture.invalid"
    private fun list(vararg rows:JSONObject)=JSONObject().put("items",JSONArray(rows.toList()))
    private fun person(id:Int,name:String)=JSONObject().put("id",id).put("public_id","12345")
        .put("display_name",name).put("level",1).put("following",false)
    private fun serviceSummary()=JSONObject().put("id",91).put("title","درس لغة تجريبي").put("category","خدمة")
    private fun openReel(service:Boolean=false) {
        val reel=JSONObject().put("id",31).put("owner_id",82).put("owner_name","صاحب المقطع التجريبي")
            .put("video_url","").put("locked",false).put("price_cents",0).put("following",false)
            .put("owner_only",false).put("comments_allowed",true).put("caption","لحظات هادئة – مقطع تجريبي")
            .put("like_count",128).put("comment_count",14).put("share_url","$fixtureOrigin/s/reel/31")
        if(service) reel.put("booking_service",serviceSummary())
        val session=object:SessionStore {
            override fun read()="synthetic-session-not-real-credentials"
            override fun write(token:String)=Unit
            override fun clear()=Unit
        }
        val api=LayaliApi(fixtureOrigin,session,fixtureRequest={path,_,_->
            when {
                path=="/api/me" -> person(71,"حساب الاختبار")
                path.startsWith("/api/reels")->list(reel)
                path=="/api/wallet"->JSONObject().put("available_cents",0)
                path=="/health/"->JSONObject()
                else->list()
            }
        })
        compose.setContent { ServerAppScreenContent(fixtureOrigin,testApi=api) }
        compose.waitUntil(10_000){compose.onAllNodesWithText("الريلز").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("الريلز").performClick()
        compose.waitUntil(10_000){compose.onAllNodesWithContentDescription("فتح ملف صاحب الريل").fetchSemanticsNodes().isNotEmpty()}
    }
    private fun drawActivity():Bitmap {
        lateinit var image:Bitmap
        compose.runOnIdle {
            val view=compose.activity.findViewById<View>(android.R.id.content)
            image=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
        }
        return image
    }
    @OptIn(ExperimentalTestApi::class)
    private fun capture(name:String,popup:Boolean=false) {
        compose.waitForIdle()
        val image=if(popup) {
            // ModalBottomSheet is a separate Compose dialog root.
            compose.onAllNodes(isRoot(),useUnmergedTree=true).onLast().captureToImage().asAndroidBitmap()
        } else drawActivity()
        val output=File("build/reel-1140-synthetic-previews/$name.png")
        output.parentFile?.mkdirs()
        assertTrue(image.width>100 && image.height>100)
        output.outputStream().use{assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it))}
        if(!popup) image.recycle()
    }
    @Test fun ordinaryReelAndOptionsPreview() {
        openReel()
        compose.onNodeWithText("لحظات هادئة – مقطع تجريبي").assertIsDisplayed()
        compose.onNodeWithText("128").assertExists()
        compose.onNodeWithContentDescription("مشاركة").assertExists()
        compose.onNodeWithText("احجز الآن").assertDoesNotExist()
        capture("01-ordinary-reel-synthetic")
        compose.onNodeWithContentDescription("خيارات الريل").performClick()
        compose.waitUntil(10_000){compose.onAllNodesWithText("حفظ الريل").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("حفظ الريل").assertIsDisplayed()
        capture("02-reel-options-synthetic",popup=true)
    }
    @Test fun serviceReelPreview() {
        openReel(service=true)
        compose.onNodeWithText("درس لغة تجريبي").assertIsDisplayed()
        compose.onNodeWithText("احجز الآن").assertIsDisplayed()
        capture("03-service-reel-synthetic")
    }
    @Test fun creatorTypeSelectorPreview() {
        val account=180042
        compose.activity.getSharedPreferences("publish_draft_${account}_reel",0).edit()
            .putString("reelJson","""{"id":"acb30f43-ae36-49b9-bc1f-ad156ff5c939"}""").commit()
        val service=serviceSummary().put("owner_id",account).put("price_cents",100).put("duration_minutes",30)
        val api=LayaliApi(fixtureOrigin,fixtureRequest={path,_,_->
            if(path=="/api/reels?booking_choices=1")JSONObject().put("booking_choices_version",1).put("enabled",true)
                .put("items",JSONArray(listOf(service))) else JSONObject()
        })
        compose.setContent { MyApplicationTheme(darkTheme=true) {
            SellerPublishScreen(api,initialReel=true,accountId=account,back={})
        }}
        compose.onNodeWithText("احجز الآن").performScrollTo().performClick().assertIsSelected()
        compose.waitUntil(10_000){compose.onAllNodesWithText("درس لغة تجريبي").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("درس لغة تجريبي").performScrollTo().assertIsDisplayed()
        capture("04-creator-type-selector-synthetic")
    }
}
