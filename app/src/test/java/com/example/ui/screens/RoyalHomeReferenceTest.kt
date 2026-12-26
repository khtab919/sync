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

/** Render the actual app entry point with isolated synthetic records and no real credentials. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w320dp-h760dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RoyalHomeReferenceTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private val requests=CopyOnWriteArrayList<String>()
    private fun list(items:List<JSONObject>)=JSONObject().put("items",JSONArray(items))
    private fun fixture(){
        val profile=JSONObject().put("id",71).put("display_name","نور").put("public_id","12345")
        val reels=(1..5).map{ i->JSONObject().put("id",i).put("owner_id",80+i)
            .put("owner_name","صانع المحتوى").put("caption","ريل تجريبي $i")
            .put("preview_url","https://fixture.invalid/poster/$i").put("price_cents",0).put("locked",false)}
        val rooms=(1..5).map{ i->JSONObject().put("id","room-$i").put("owner_name","حساب تجريبي $i")
            .put("mode",if(i==2)"audio" else "video").put("status","active").put("viewers",i)}
        val photo=JSONObject().put("id",91).put("owner_id",81).put("owner_name","ليان")
            .put("identity_verified",true).put("owner_public_id","19876").put("caption","صورة تجريبية")
            .put("created_at","2026-12-26T02:00:00Z").put("comments_allowed",true).put("locked",false).put("price_cents",0)
        val session=object:SessionStore{
            override fun read()="synthetic-session-not-real-credentials"
            override fun write(token:String)=Unit
            override fun clear()=Unit
        }
        val origin="https://fixture.invalid"
        val api=LayaliApi(origin,session,fixtureRequest={path,_,_->
            requests.add(path)
            when {
                path=="/api/me"->profile
                path.startsWith("/api/reels")->list(reels)
                path.startsWith("/api/paid-posts")->list(listOf(photo))
                path=="/api/live"->list(rooms).put("available",true).put("stage_version",3)
                path.startsWith("/api/notifications")->list(emptyList()).put("unread",2)
                path=="/api/wallet"->JSONObject().put("available_cents",0)
                else->list(emptyList())
            }
        })
        compose.setContent{ ServerAppScreenContent(origin,testApi=api) }
        compose.waitUntil(10000){compose.onAllNodesWithContentDescription("ريل تجريبي 1",substring=true).fetchSemanticsNodes().isNotEmpty()}
        compose.waitUntil(10000){compose.onAllNodesWithText("ليان").fetchSemanticsNodes().isNotEmpty()}
    }
    private fun snapshot(name:String){
        compose.runOnIdle{
            val view=compose.activity.findViewById<View>(android.R.id.content)
            val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File("build/reference-previews/$name.png").apply{parentFile?.mkdirs()}.outputStream().use{
                bitmap.compress(Bitmap.CompressFormat.PNG,100,it)
            }
            bitmap.recycle()
        }
    }
    private fun assertHome(){
        compose.onNodeWithText("Relaxia").assertIsDisplayed()
        compose.onNodeWithContentDescription("خيارات التصفح").assertIsDisplayed()
        compose.onNodeWithContentDescription("الإشعارات").assertIsDisplayed()
        compose.onNodeWithText("استكشف").assertIsDisplayed()
        compose.onNodeWithContentDescription("ريل تجريبي 4",substring=true).assertIsDisplayed()
        compose.onNodeWithText("المجتمع").assertIsDisplayed()
        compose.onNodeWithText("ليان").assertIsDisplayed()
        compose.onNodeWithText("ابدأ بث").assertDoesNotExist()
        compose.onNodeWithText("البث والغرف").assertDoesNotExist()
        compose.onNodeWithText("أتابعهم").assertIsDisplayed().performClick()
        compose.waitUntil(10000){requests.contains("/api/reels?following=1")}
        compose.waitUntil(10000){requests.any{it.startsWith("/api/paid-posts?")&&it.contains("following=1")}}
    }
    @Test fun home320(){
        fixture();snapshot("home-reference-320");assertHome()
        compose.onNodeWithContentDescription("خيارات التصفح").performClick()
        compose.onNodeWithText("ابدأ بث").assertIsDisplayed()
        compose.onNodeWithText("إنشاء محتوى").assertIsDisplayed()
    }
    @Test @Config(qualifiers="ar-rSA-w360dp-h800dp-port-mdpi") fun home360(){
        fixture();snapshot("home-reference-360");assertHome()
    }
    @Test @Config(qualifiers="ar-rSA-w430dp-h900dp-port-mdpi") fun home430(){
        fixture();snapshot("home-reference-430");assertHome()
    }
}
