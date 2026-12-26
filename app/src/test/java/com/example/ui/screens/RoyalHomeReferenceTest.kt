package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import coil.Coil
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.Fetcher
import coil.fetch.FetchResult
import coil.request.Options
import org.junit.Before
import org.junit.After
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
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
import java.util.concurrent.atomic.AtomicInteger

/** Render the actual app entry point with isolated synthetic records and no real credentials. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w320dp-h760dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RoyalHomeReferenceTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private val requests=CopyOnWriteArrayList<String>()
    private var previousLoader:ImageLoader?=null
    private val generatedFetches=AtomicInteger(0)
    // Test-only generated geometries. No real portraits, protected media or external assets.
    @Before fun syntheticImageLoader(){
        val context=compose.activity.applicationContext
        previousLoader=Coil.imageLoader(context)
        Coil.setImageLoader(ImageLoader.Builder(context).components{
            add(object:Fetcher.Factory<Uri>{
                override fun create(data:Uri,options:Options,imageLoader:ImageLoader):Fetcher?{
                    if(data.host!="fixture.invalid")return null
                    return object:Fetcher{
                        override suspend fun fetch():FetchResult{
                            val w=if(data.path?.contains("photo")==true)640 else 240
                            val h=if(data.path?.contains("photo")==true)240 else 320
                            val colors=listOf(0xFF123D7C.toInt(),0xFF764D9A.toInt(),0xFF376C83.toInt(),
                                0xFF9E643B.toInt(),0xFF22538B.toInt())
                            val base=colors[(data.toString().hashCode() and Int.MAX_VALUE)%colors.size]
                            val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
                            val canvas=Canvas(bitmap)
                            val paint=Paint(Paint.ANTI_ALIAS_FLAG)
                            paint.shader=LinearGradient(0f,0f,w.toFloat(),h.toFloat(),base,0xFF101C39.toInt(),Shader.TileMode.CLAMP)
                            canvas.drawPaint(paint)
                            paint.shader=null;paint.color=0xFF82AEDF.toInt()
                            canvas.drawCircle(w*.7f,h*.28f,h*.14f,paint)
                            paint.color=0xFFCAD8E9.toInt()
                            canvas.drawRoundRect(w*.12f,h*.55f,w*.88f,h*.88f,20f,20f,paint)
                            generatedFetches.incrementAndGet()
                            return DrawableResult(BitmapDrawable(context.resources,bitmap),false,DataSource.MEMORY)
                        }
                    }
                }
            })
        }.build())
    }
    @After fun restoreImageLoader(){ previousLoader?.let{Coil.setImageLoader(it)} }
    private fun list(items:List<JSONObject>)=JSONObject().put("items",JSONArray(items))
    private fun fixture(emptyFeeds:Boolean=false, fontScale:Float=1f,ownFirstPhoto:Boolean=false){
        val profile=JSONObject().put("id",71).put("display_name","نور").put("public_id","12345").put("avatar_url","https://fixture.invalid/avatar/me")
        val reels=(1..5).map{ i->JSONObject().put("id",i).put("owner_id",80+i)
            .put("owner_name","صانع المحتوى").put("caption","ريل تجريبي $i")
            .put("preview_url","https://fixture.invalid/poster/$i").put("price_cents",0).put("locked",false).put("view_count",i*3)}
        val rooms=(1..5).map{ i->JSONObject().put("id","room-$i").put("owner_name","حساب تجريبي $i")
            .put("mode",if(i==2)"audio" else "video").put("status","active").put("viewers",i)
            .put("avatar_url","https://fixture.invalid/avatar/$i")}
        val photos=(1..2).map{i->JSONObject().put("id",90+i).put("owner_id",if(ownFirstPhoto&&i==1)71 else 80+i).put("owner_name",if(ownFirstPhoto&&i==1)"نور" else if(i==1)"ليان" else "كريم")
            .put("identity_verified",true).put("owner_public_id","19876").put("caption","صورة تجريبية $i")
            .put("created_at","2026-12-26T02:00:00Z").put("comments_allowed",true).put("locked",false).put("owner_only",false).put("price_cents",0)
            .put("media_url","https://fixture.invalid/photo/$i").put("owner_avatar_url","https://fixture.invalid/avatar/owner$i")
            .put("engagement_version",1).put("can_like",!(ownFirstPhoto&&i==1)).put("liked",false).put("like_count",i)
            .put("comment_count",i*2).put("share_url","https://fixture.invalid/s/photo/${90+i}")}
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
                path.startsWith("/api/reels")->list(if(emptyFeeds) emptyList() else reels)
                path.startsWith("/api/paid-posts")->list(photos)
                path=="/api/live"->list(if(emptyFeeds) emptyList() else rooms).put("available",true).put("stage_version",3)
                path.startsWith("/api/notifications")->list(emptyList()).put("unread",2)
                path=="/api/wallet"->JSONObject().put("available_cents",0)
                else->list(emptyList())
            }
        })
        compose.setContent{
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,fontScale)){
                ServerAppScreenContent(origin,testApi=api)
            }
        }
        if(emptyFeeds){
            compose.waitUntil(10000){compose.onAllNodesWithText("لا يوجد بث مباشر الآن").fetchSemanticsNodes().isNotEmpty()}
            compose.waitUntil(10000){compose.onAllNodesWithText("لا توجد ريلز مقترحة الآن").fetchSemanticsNodes().isNotEmpty()}
        }else compose.waitUntil(10000){compose.onAllNodesWithContentDescription("ريل تجريبي 1",substring=true).fetchSemanticsNodes().isNotEmpty()}
        compose.waitUntil(10000){compose.onAllNodesWithText(if(ownFirstPhoto)"صورة تجريبية 1" else "ليان").fetchSemanticsNodes().isNotEmpty()}
    }
    private fun snapshot(name:String,minImages:Int=9){
        compose.waitUntil(10000){generatedFetches.get()>=minImages}
        compose.waitForIdle()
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
        compose.onNodeWithText("نور").assertIsDisplayed()
        (1..3).forEach { i->compose.onNodeWithContentDescription("ريل تجريبي $i",substring=true).assertIsDisplayed() }
        compose.onNodeWithContentDescription("ريل تجريبي 4",substring=true).assertDoesNotExist()
        (1..3).forEach { i-> val b=compose.onNodeWithTag("home-reel-cover-$i",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot; assertTrue(kotlin.math.abs(b.width-b.height)<=1f) }
        (1..5).forEach { i->compose.onNodeWithContentDescription("حساب تجريبي $i",substring=true).assertIsDisplayed() }
        compose.onNodeWithText("المجتمع").assertIsDisplayed()
        compose.onNodeWithText("ليان").assertIsDisplayed()
        // 1100x550 and 880x440 are both 2.0:1. Check actual pixel layout at every
        // fixture width/theme; round-off is permitted only up to one display pixel.
        val photoBounds=compose.onNodeWithTag("community-photo-91",useUnmergedTree=true)
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue("community photo frame must be 2.0:1: $photoBounds",
            kotlin.math.abs(photoBounds.height-photoBounds.width/2.0f)<=1f)
        compose.onAllNodesWithContentDescription("مشاركة",substring=true).onFirst().assertIsDisplayed()
        compose.onNodeWithTag("home-live-fab").assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithTag("home-publish-fab").assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithText("البث والغرف").assertDoesNotExist()
        compose.onNodeWithContentDescription("خيارات التصفح").performClick()
        compose.onNodeWithText("أتابعهم").assertIsDisplayed().performClick()
        compose.waitUntil(10000){requests.contains("/api/reels?following=1")}
        compose.waitUntil(10000){requests.any{it.startsWith("/api/paid-posts?")&&it.contains("following=1")}}
    }
    @Test fun home320(){
        fixture();snapshot("home-reference-320");assertHome()
        compose.onNodeWithContentDescription("خيارات التصفح").performClick()
        compose.onNode(hasText("ابدأ بث") and !hasContentDescription("ابدأ بث")).assertExists()
        compose.onNodeWithText("إنشاء محتوى").assertIsDisplayed()
    }
    @Test @Config(qualifiers="ar-rSA-w360dp-h800dp-port-mdpi") fun home360(){
        fixture();snapshot("home-reference-360");assertHome()
    }
    @Test @Config(qualifiers="ar-rSA-w360dp-h800dp-port-mdpi") fun homeDark360(){
        val prefs=compose.activity.getSharedPreferences("layali_appearance",0)
        prefs.edit().putBoolean("dark",true).commit()
        try{ fixture();snapshot("home-reference-dark-360");assertHome() }
        finally{ prefs.edit().remove("dark").commit() }
    }
    @Test @Config(qualifiers="ar-rSA-w430dp-h900dp-port-mdpi") fun home430(){
        fixture();snapshot("home-reference-430");assertHome()
    }
    private fun assertZeroHome(name:String){
        fixture(emptyFeeds=true)
        val live=compose.onNodeWithText("لا يوجد بث مباشر الآن").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val reels=compose.onNodeWithText("ريلز مقترحة").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        compose.onNodeWithText("لا توجد ريلز مقترحة الآن").assertIsDisplayed()
        compose.onNodeWithText("المجتمع").assertIsDisplayed()
        compose.onNodeWithText("ليان").assertIsDisplayed()
        compose.onNodeWithText("مباشر").assertDoesNotExist()
        compose.onAllNodesWithContentDescription("حساب تجريبي",substring=true).assertCountEquals(0)
        compose.onAllNodesWithContentDescription("ريل تجريبي",substring=true).assertCountEquals(0)
        assertTrue("zero strip must not leave a full-size blank band: $live -> $reels",reels.top-live.top<90f)
        snapshot(name,minImages=2)
    }
    @Test fun zeroHome320(){assertZeroHome("home-zero-320")}
    @Test @Config(qualifiers="ar-rSA-w360dp-h800dp-port-mdpi") fun zeroHome360(){assertZeroHome("home-zero-360")}
    @Test @Config(qualifiers="ar-rSA-w430dp-h900dp-port-mdpi") fun zeroHome430(){assertZeroHome("home-zero-430")}


    private fun largeVisual(name:String,dark:Boolean){
        val prefs=compose.activity.getSharedPreferences("layali_appearance",0)
        prefs.edit().putBoolean("dark",dark).commit()
        try{
            fixture(fontScale=1.3f)
            compose.onNodeWithText("Relaxia").assertIsDisplayed()
            compose.onNodeWithText("استكشف").assertIsDisplayed()
            compose.onNodeWithTag("home-live-fab").assertIsDisplayed()
            compose.onNodeWithTag("home-publish-fab").assertIsDisplayed()
            for(label in listOf("خيارات التصفح","الإشعارات")){
                val bounds=compose.onNodeWithContentDescription(label).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertTrue("48dp header target: "+bounds,bounds.width>=47f&&bounds.height>=47f)
            }
            (1..3).forEach{i->compose.onNodeWithContentDescription("ريل تجريبي $i",substring=true).assertIsDisplayed()}
            compose.onNodeWithContentDescription("عرض الكل").assertIsDisplayed()
            compose.onNodeWithText("أتابعهم").assertDoesNotExist()
            compose.onNodeWithText("المجتمع").assertExists()
            snapshot(name,4)
        }finally{prefs.edit().remove("dark").commit()}
    }
    @Test fun largeDay320()=largeVisual("home-engineered-large-day-320",false)
    @Test fun largeDark320()=largeVisual("home-engineered-large-dark-320",true)
    @Test @Config(qualifiers="ar-rSA-w360dp-h800dp-port-mdpi") fun largeDay360()=largeVisual("home-engineered-large-day-360",false)
    @Test @Config(qualifiers="ar-rSA-w360dp-h800dp-port-mdpi") fun largeDark360()=largeVisual("home-engineered-large-dark-360",true)
    @Test @Config(qualifiers="ar-rSA-w430dp-h900dp-port-mdpi") fun largeDay430()=largeVisual("home-engineered-large-day-430",false)
    @Test @Config(qualifiers="ar-rSA-w430dp-h900dp-port-mdpi") fun largeDark430()=largeVisual("home-engineered-large-dark-430",true)

    @Test fun ownPhotoShowsReadOnlyReactionWithActualCount(){
        fixture(ownFirstPhoto=true)
        compose.onNodeWithText("منشورك · الإعجابات للعرض فقط").assertExists()
        compose.onNodeWithContentDescription("عدد الإعجابات بمنشورك").assertExists()
        compose.onNodeWithText("إعجاب 1").assertExists()
        compose.onNodeWithTag("community-photo-91",useUnmergedTree=true).assertExists()
        compose.runOnIdle{assertFalse(requests.any{it.contains("/like")})}
    }
}
