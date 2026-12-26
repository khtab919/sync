package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import coil.Coil
import coil.ImageLoader
import coil.fetch.DrawableResult
import coil.fetch.Fetcher
import coil.fetch.FetchResult
import coil.request.Options
import coil.decode.DataSource
import org.junit.Before
import org.junit.After
import org.robolectric.shadows.ShadowDialog
import java.net.ServerSocket
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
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
    private var previousLoader:ImageLoader?=null
    private var server:ServerSocket?=null
    private val sockets=CopyOnWriteArrayList<Socket>()
    private val generatedFetches=AtomicInteger(0)
    @Before fun syntheticCoverAndLocalBuffer(){
        val context=compose.activity.applicationContext
        previousLoader=Coil.imageLoader(context)
        Coil.setImageLoader(ImageLoader.Builder(context).components {
            add(object:Fetcher.Factory<Uri>{
                override fun create(data:Uri,options:Options,imageLoader:ImageLoader):Fetcher? {
                    if(data.host!="fixture.invalid")return null
                    return object:Fetcher{
                        override suspend fun fetch():FetchResult {
                            val w=390; val h=844
                            val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
                            val canvas=Canvas(bitmap)
                            val paint=Paint(Paint.ANTI_ALIAS_FLAG)
                            paint.shader=LinearGradient(0f,0f,0f,h.toFloat(),intArrayOf(
                                0xFF193C68.toInt(),0xFFE9A87D.toInt(),0xFFC3C9BF.toInt(),0xFF244D5D.toInt()),floatArrayOf(0f,.4f,.66f,1f),Shader.TileMode.CLAMP)
                            canvas.drawPaint(paint);paint.shader=null
                            paint.color=0xFFFBE3B3.toInt(); canvas.drawCircle(w*.71f,h*.24f,w*.16f,paint)
                            for(i in 0..4){
                                val y=h*(.40f+i*.075f)
                                val mountain=Path().apply{
                                    moveTo(0f,y+h*.11f);lineTo(w*.25f,y-h*.06f)
                                    lineTo(w*.46f,y+h*.065f);lineTo(w*.72f,y-h*.025f)
                                    lineTo(w.toFloat(),y+h*.08f);lineTo(w.toFloat(),h.toFloat());lineTo(0f,h.toFloat());close()
                                }
                                paint.color=listOf(0xFF68818A.toInt(),0xFF527886.toInt(),0xFF35616F.toInt(),0xFF2A5362.toInt(),0xFF194455.toInt())[i]
                                canvas.drawPath(mountain,paint)
                            }
                            generatedFetches.incrementAndGet()
                            return DrawableResult(BitmapDrawable(context.resources,bitmap),false,DataSource.MEMORY)
                        }
                    }
                }
            })
        }.build())
        // Loopback only; accept TCP and intentionally delay handshake. This exercises
        // the genuine loading UI with original geometric cover, not decoded video.
        val listener=ServerSocket(0,8,InetAddress.getByName("127.0.0.1"))
        server=listener
        thread(isDaemon=true,name="synthetic-media-buffer"){
            try { while(!listener.isClosed)sockets+=listener.accept() } catch(_:Exception){}
        }
    }
    @After fun cleanupFixture(){
        server?.close(); sockets.forEach{runCatching{it.close()}}; previousLoader?.let{Coil.setImageLoader(it)}
    }
    private val fixtureOrigin="https://fixture.invalid"
    private fun list(vararg rows:JSONObject)=JSONObject().put("items",JSONArray(rows.toList()))
    private fun person(id:Int,name:String)=JSONObject().put("id",id).put("public_id","12345")
        .put("display_name",name).put("level",1).put("following",false)
    private fun serviceSummary()=JSONObject().put("id",91).put("title","درس لغة تجريبي").put("category","خدمة")
    private fun openReel(service:Boolean=false) {
        val reel=JSONObject().put("id",31).put("owner_id",82).put("owner_name","صاحب المقطع التجريبي")
            .put("video_url","https://127.0.0.1:${server!!.localPort}/synthetic.mp4").put("preview_url","$fixtureOrigin/cover/31").put("locked",false).put("price_cents",0).put("following",false)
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
            // Draw actual dialog decor, avoiding unsupported Robolectric PixelCopy.
            lateinit var dialogBitmap:Bitmap
            compose.runOnIdle {
                val view=ShadowDialog.getLatestDialog()?.window?.decorView ?: error("No actual modal dialog")
                dialogBitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
                view.draw(Canvas(dialogBitmap))
            }
            dialogBitmap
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
        compose.waitUntil(10_000){generatedFetches.get()>0}
        capture("05-ordinary-reel-synthetic-cover")
    }
    @Test fun actualOptionsDialogPreview(){
        openReel()
        compose.onNodeWithContentDescription("خيارات الريل").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
        compose.waitUntil(10_000){compose.onAllNodesWithText("حفظ الريل").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("حفظ الريل").assertIsDisplayed()
        capture("06-reel-options-synthetic",popup=true)
    }
    @Test fun serviceReelPreview() {
        openReel(service=true)
        compose.onNodeWithText("درس لغة تجريبي").assertIsDisplayed()
        compose.onNodeWithText("احجز الآن").assertIsDisplayed()
        compose.waitUntil(10_000){generatedFetches.get()>0}
        capture("07-service-reel-synthetic-cover")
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
        compose.onNodeWithText("متابعة").assertIsEnabled().performClick()
        compose.onNodeWithText("احجز الآن").performScrollTo().performClick().assertIsSelected()
        compose.waitUntil(10_000){compose.onAllNodesWithText("درس لغة تجريبي").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("درس لغة تجريبي").performScrollTo().assertIsDisplayed()
        capture("04-creator-type-selector-synthetic")
    }
}
