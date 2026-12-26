package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.media.MediaMetadataRetriever
import org.robolectric.shadows.ShadowMediaMetadataRetriever
import org.robolectric.shadows.util.DataSource
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.example.data.api.ApiException
import com.example.data.api.LayaliApi
import com.example.data.api.SessionStore
import org.json.JSONArray
import com.example.ui.theme.MyApplicationTheme
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w390dp-h844dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PublishingStudioFlowTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private val mediaId="acb30f43-ae36-49b9-bc1f-ad156ff5c939"
    private fun photoFixture(account:Int):File {
        val ctx=compose.activity
        val source=File(ctx.cacheDir,"test-original-"+account+".png")
        val bitmap=Bitmap.createBitmap(480,270,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bitmap)
        canvas.drawColor(0xFF204C75.toInt());val p=Paint(Paint.ANTI_ALIAS_FLAG)
        p.color=0xFFEEC587.toInt();canvas.drawCircle(350f,70f,42f,p)
        p.color=0xFF6B949C.toInt();canvas.drawRect(0f,145f,480f,270f,p)
        p.color=0xFF2B5C6B.toInt();canvas.drawRect(0f,200f,480f,270f,p)
        source.outputStream().use{assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
        bitmap.recycle()
        val imported=runBlocking{importStudioFile(ctx,account,"photo",Uri.fromFile(source))}
        assertTrue(source.exists())
        assertTrue(imported.uri.startsWith("file:"))
        assertTrue(imported.bytes>16L)
        val file=File(Uri.parse(imported.uri).path!!)
        assertTrue(file.canonicalPath.startsWith(ctx.filesDir.canonicalPath))
        ctx.getSharedPreferences("publish_draft_"+account+"_photo",0).edit().putString("offerUri",imported.uri).commit()
        return file
    }
    private fun capture(name:String){
        compose.waitForIdle()
        lateinit var image:Bitmap
        compose.runOnIdle{
            val view=compose.activity.findViewById<View>(android.R.id.content)
            image=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
        }
        val f=File("build/publishing-studio-synthetic-previews/"+name+".png")
        f.parentFile?.mkdirs()
        f.outputStream().use{assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it))}
        image.recycle()
    }
    private fun waitForReady(){
        compose.waitUntil(10_000){compose.onAllNodesWithText("متابعة").fetchSemanticsNodes().isNotEmpty()&&
            runCatching{compose.onNodeWithText("متابعة").assertIsEnabled();true}.getOrDefault(false)}
    }
    @Test fun imagePreviewTwoStepsAutomaticUploadOnlyOnConfirm(){
        val account=180051;val file=photoFixture(account)
        val calls=CopyOnWriteArrayList<String>()
        val bodies=CopyOnWriteArrayList<JSONObject>()
        val api=LayaliApi("https://fixture.invalid",fixtureRequest={path,method,body->
            calls.add(path)
            when{
                path=="/health/"->JSONObject().put("upload_version",3)
                path=="/api/uploads"->{assertEquals("paid_photo",body!!.getString("purpose"));assertEquals(file.length(),body.getLong("size"));JSONObject().put("id","fixture-upload").put("offset",0)}
                path.endsWith("/chunk")->{
                    val n=android.util.Base64.decode(body!!.getString("data"),android.util.Base64.NO_WRAP).size
                    val offset=body.getLong("offset");JSONObject().put("offset",offset+n)
                }
                path.endsWith("/finish")->JSONObject().put("id",mediaId)
                path=="/api/paid-posts"&&method=="POST"->{bodies.add(JSONObject(body!!.toString()));JSONObject().put("id",31).put("status","published")}
                else->error("Unexpected fixture request")
            }
        })
        compose.setContent{MyApplicationTheme(darkTheme=false){SellerPublishScreen(api,initialPhoto=true,accountId=account,back={})}}
        waitForReady()
        compose.onNodeWithContentDescription("معاينة الصورة").assertIsDisplayed()
        assertTrue(calls.isEmpty())
        capture("01-image-media")
        compose.onNodeWithText("متابعة").performClick()
        compose.onNodeWithText("وصف المحتوى").performScrollTo().performTextInput("صورة تجريبية")
        compose.onNodeWithText("نشر الآن").assertIsEnabled()
        assertTrue(calls.isEmpty())
        capture("02-image-details")
        compose.onNodeWithText("نشر الآن").performClick()
        compose.waitUntil(15_000){compose.onAllNodesWithText("تم النشر بنجاح").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("تم النشر بنجاح").assertIsDisplayed()
        assertEquals(1,bodies.size)
        assertEquals(mediaId,bodies.single().getString("media_id"))
        assertEquals("صورة تجريبية",bodies.single().getString("caption"))
        assertEquals(listOf("/health/","/api/uploads","/api/uploads/fixture-upload/chunk","/api/uploads/fixture-upload/finish","/api/paid-posts"),calls.toList())
    }
    @Test fun videoTrimAndCoverUseRealPublishingContractWithSyntheticDecoderFixture(){
        val account=180054
        val ctx=compose.activity
        val f=File(ctx.filesDir,"publishing-private/"+account+"/reel/source-fixture.mp4")
        f.parentFile?.mkdirs()
        // Bytes intentionally synthetic: the decoder metadata/frame API is shadowed
        // in this isolated UI test; actual hardware video decoding is not asserted.
        f.writeBytes(ByteArray(4096){(it%233).toByte()})
        val uri=Uri.fromFile(f)
        val source=DataSource.toDataSource(ctx,uri)
        ShadowMediaMetadataRetriever.addMetadata(source,MediaMetadataRetriever.METADATA_KEY_DURATION,"20000")
        ShadowMediaMetadataRetriever.addMetadata(source,MediaMetadataRetriever.METADATA_KEY_MIMETYPE,"video/mp4")
        ShadowMediaMetadataRetriever.addMetadata(source,MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH,"320")
        ShadowMediaMetadataRetriever.addMetadata(source,MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT,"480")
        val scene=Bitmap.createBitmap(320,480,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(scene);val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawColor(0xFF284F75.toInt());paint.color=0xFFF1C68B.toInt();canvas.drawCircle(240f,120f,60f,paint)
        paint.color=0xFF74959F.toInt();canvas.drawRect(0f,230f,320f,480f,paint)
        paint.color=0xFF285765.toInt();canvas.drawRect(0f,350f,320f,480f,paint)
        ShadowMediaMetadataRetriever.addScaledFrame(source,3000000L,320,480,scene)
        ctx.getSharedPreferences("publish_draft_"+account+"_reel",0).edit()
            .putString("videoSource",uri.toString()).putString("reelUri",uri.toString())
            .putString("start","2").putString("end","10").putFloat("coverSecond",3f).commit()
        val starts=CopyOnWriteArrayList<JSONObject>();val posts=CopyOnWriteArrayList<JSONObject>();val calls=CopyOnWriteArrayList<String>()
        val cover="36eaa88a-181a-4aa7-8894-61d729a87ad1"
        val api=LayaliApi("https://fixture.invalid",fixtureRequest={path,method,body->
            calls.add(path)
            when{
                path=="/health/"->JSONObject().put("upload_version",3)
                path=="/api/uploads"->{starts.add(JSONObject(body!!.toString()));JSONObject().put("id",body.getString("purpose")).put("offset",0)}
                path.endsWith("/chunk")->JSONObject().put("offset",body!!.getLong("offset")+android.util.Base64.decode(body.getString("data"),android.util.Base64.NO_WRAP).size)
                path.endsWith("/reel/finish")->JSONObject().put("id",mediaId)
                path.endsWith("/offer/finish")->JSONObject().put("id",cover)
                path=="/api/reels"&&method=="POST"->{posts.add(JSONObject(body!!.toString()));JSONObject().put("status","published").put("id",33)}
                else->error("Unexpected isolated fixture request")
            }
        })
        compose.setContent{MyApplicationTheme(darkTheme=false){SellerPublishScreen(api,initialReel=true,accountId=account,back={})}}
        waitForReady()
        compose.waitUntil(10_000){compose.onAllNodesWithContentDescription("غلاف الفيديو").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("قص المقطع").performScrollTo().assertIsDisplayed()
        capture("04-reel-media")
        compose.onNodeWithText("متابعة").performClick()
        compose.onNodeWithText("نشر الآن").assertIsEnabled()
        assertTrue(starts.isEmpty())
        capture("05-reel-details")
        compose.onNodeWithText("نشر الآن").performClick()
        try {
            compose.waitUntil(15_000){
                // Query semantics to drive the Android main/Compose UI scheduler
                // while upload acknowledges chunks on Dispatchers.Main.
                compose.onAllNodesWithText("تم النشر بنجاح").fetchSemanticsNodes().isNotEmpty()
            }
        }catch(e:Exception){
            throw AssertionError("Synthetic video stages: "+calls.toList()+"; starts="+starts.size+"; posts="+posts.size+"; "+compose.onRoot().printToString(),e)
        }
        compose.onNodeWithText("تم النشر بنجاح").assertIsDisplayed()
        assertEquals(1,posts.size)
        assertEquals(2,starts.size);assertEquals(2,starts[0].getInt("clip_start"));assertEquals(10,starts[0].getInt("clip_end"))
        assertEquals("reel",starts[0].getString("purpose"));assertEquals("offer",starts[1].getString("purpose"))
        assertEquals(mediaId,posts[0].getString("media_id"));assertEquals(cover,posts[0].getString("cover_id"))
    }
    @Test fun retryAmbiguousCreateReusesExactlySameBodyAndMedia(){
        val account=180052
        compose.activity.getSharedPreferences("publish_draft_"+account+"_reel",0).edit()
            .putString("reelJson",JSONObject().put("id",mediaId).toString()).commit()
        val posts=CopyOnWriteArrayList<String>();val attempt=AtomicInteger()
        val api=LayaliApi("https://fixture.invalid",fixtureRequest={path,method,body->
            check(path=="/api/reels"&&method=="POST");posts.add(body!!.toString())
            if(attempt.incrementAndGet()==1)throw ApiException("server_unavailable")
            JSONObject().put("status","published").put("id",32)
        })
        compose.setContent{MyApplicationTheme(darkTheme=true){SellerPublishScreen(api,initialReel=true,accountId=account,back={})}}
        compose.onNodeWithText("متابعة").assertIsEnabled().performClick()
        compose.onNodeWithText("وصف المحتوى").performScrollTo().performTextInput("ريلز تجريبي")
        capture("03-reel-details")
        compose.onNodeWithText("نشر الآن").performClick()
        compose.waitUntil(10_000){posts.size==1&&compose.onAllNodesWithText("تأكيد نتيجة النشر").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("وصف المحتوى").assertIsNotEnabled()
        compose.onNodeWithText("تأكيد نتيجة النشر").assertIsEnabled().performClick()
        compose.waitUntil(10_000){posts.size==2}
        compose.onNodeWithText("تم النشر بنجاح").assertIsDisplayed()
        assertEquals(posts[0],posts[1])
    }
    @Test fun cancelDuringTransferNeverCreatesPublication(){
        val account=180053;photoFixture(account)
        val sent=CopyOnWriteArrayList<String>()
        val api=LayaliApi("https://fixture.invalid",fixtureRequest={path,_,_->
            sent.add(path)
            when(path){
                "/health/"->JSONObject().put("upload_version",3)
                "/api/uploads"->{delay(60_000);error("Cancellation should abort")}
                else->error("Unexpected request")
            }
        })
        compose.setContent{MyApplicationTheme(darkTheme=true){SellerPublishScreen(api,initialPhoto=true,accountId=account,back={})}}
        waitForReady();compose.onNodeWithText("متابعة").performClick()
        compose.onNodeWithText("نشر الآن").performClick()
        compose.waitUntil(10_000){compose.onAllNodesWithText("إلغاء · حفظ المسودة").fetchSemanticsNodes().isNotEmpty()&&sent.contains("/api/uploads")}
        compose.onNodeWithText("إلغاء · حفظ المسودة").assertIsEnabled().performClick()
        compose.waitUntil(10_000){compose.onAllNodesWithText("نشر الآن").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("نشر الآن").assertIsEnabled()
        assertFalse(sent.contains("/api/paid-posts"))
    }
    @Test fun paidReelRetainsOldDraftWithoutUploadingOrSendingUnblurredCover(){
        val account=180055
        val oldCover="36eaa88a-181a-4aa7-8894-61d729a87ad1"
        compose.activity.getSharedPreferences("publish_draft_"+account+"_reel",0).edit()
            .putString("reelJson",JSONObject().put("id",mediaId).toString())
            .putString("cover",oldCover).putString("coverUri","file:///nonexistent-old-cover.jpg")
            .putInt("coverSecond",3).putBoolean("reelPaid",true).putString("reelPrice","50").commit()
        val bodies=CopyOnWriteArrayList<JSONObject>()
        val api=LayaliApi("https://fixture.invalid",fixtureRequest={path,method,body->
            check(path=="/api/reels"&&method=="POST")
            bodies.add(JSONObject(body!!.toString()));JSONObject().put("status","published").put("id",41)
        })
        compose.setContent{MyApplicationTheme(darkTheme=true){SellerPublishScreen(api,initialReel=true,accountId=account,back={})}}
        compose.onNodeWithText("متابعة").assertIsEnabled().performClick()
        compose.onNodeWithText("مدفوع").performScrollTo().assertIsSelected()
        compose.onNodeWithText("معاينة كما يراها المشاهد").performScrollTo().performClick()
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithText("معاينة محمية دون إظهار الملف الأصلي").assertIsDisplayed()
        compose.onNodeWithText("إغلاق المعاينة").performClick()
        compose.onNodeWithText("نشر الآن").assertIsEnabled().performClick()
        compose.waitUntil(10_000){compose.onAllNodesWithText("تم النشر بنجاح").fetchSemanticsNodes().isNotEmpty()}
        assertEquals(1,bodies.size);assertEquals("",bodies[0].getString("cover_id"));assertEquals(50,bodies[0].getInt("price_cents"))
    }

    @Test fun ownerOnlyReelOmitsPreviouslyChosenCover(){
        val account=180056
        compose.activity.getSharedPreferences("publish_draft_"+account+"_reel",0).edit()
            .putString("reelJson",JSONObject().put("id",mediaId).toString())
            .putString("cover","36eaa88a-181a-4aa7-8894-61d729a87ad1")
            .putBoolean("private",true).putInt("coverSecond",-1).commit()
        val bodies=CopyOnWriteArrayList<JSONObject>()
        val api=LayaliApi("https://fixture.invalid",fixtureRequest={path,method,body->
            check(path=="/api/reels"&&method=="POST")
            bodies.add(JSONObject(body!!.toString()));JSONObject().put("status","published").put("id",42)
        })
        compose.setContent{MyApplicationTheme(darkTheme=false){SellerPublishScreen(api,initialReel=true,accountId=account,back={})}}
        compose.onNodeWithText("متابعة").performClick()
        compose.onNodeWithText("أنا فقط").performScrollTo().assertIsSelected()
        compose.onNodeWithText("نشر الآن").performClick()
        compose.waitUntil(10_000){compose.onAllNodesWithText("تم النشر بنجاح").fetchSemanticsNodes().isNotEmpty()}
        assertEquals(1,bodies.size);assertEquals("",bodies[0].getString("cover_id"));assertTrue(bodies[0].getBoolean("owner_only"))
    }

    @Test fun failedNetworkUploadKeepsDraftAndRetriesSameUploadKey(){
        val account=180057;val file=photoFixture(account)
        val requestKeys=CopyOnWriteArrayList<String>();val posts=AtomicInteger()
        val api=LayaliApi("https://fixture.invalid",fixtureRequest={path,_,body->
            when{
                path=="/health/"->JSONObject().put("upload_version",3)
                path=="/api/uploads"->{
                    requestKeys.add(body!!.getString("request_key"))
                    if(requestKeys.size==1)throw ApiException("server_unavailable")
                    JSONObject().put("id","retry-upload").put("offset",0)
                }
                path.endsWith("/chunk")->JSONObject().put("offset",body!!.getLong("offset")+android.util.Base64.decode(body.getString("data"),android.util.Base64.NO_WRAP).size)
                path.endsWith("/finish")->JSONObject().put("id",mediaId)
                path=="/api/paid-posts"->{posts.incrementAndGet();JSONObject().put("status","published").put("id",43)}
                else->error("Unexpected isolated request")
            }
        })
        compose.setContent{MyApplicationTheme(darkTheme=false){SellerPublishScreen(api,initialPhoto=true,accountId=account,back={})}}
        waitForReady();compose.onNodeWithText("متابعة").performClick()
        compose.onNodeWithText("وصف المحتوى").performScrollTo().performTextInput("مسودة محفوظة")
        compose.onNodeWithText("نشر الآن").performClick()
        compose.waitUntil(10_000){requestKeys.size==1&&compose.onAllNodesWithText("نشر الآن").fetchSemanticsNodes().isNotEmpty()}
        assertTrue(file.exists());assertEquals(0,posts.get());compose.onNodeWithText("مسودة محفوظة").assertExists()
        compose.onNodeWithText("نشر الآن").assertIsEnabled().performClick()
        compose.waitUntil(15_000){compose.onAllNodesWithText("تم النشر بنجاح").fetchSemanticsNodes().isNotEmpty()}
        assertEquals(2,requestKeys.size);assertEquals(requestKeys[0],requestKeys[1]);assertEquals(1,posts.get())
    }

    @Test fun realHomeMenuRoutesToStudioWithoutCreatingContent(){
        val account=180058
        val session=object:SessionStore{
            override fun read()="synthetic-not-a-real-session"
            override fun write(token:String)=Unit
            override fun clear()=Unit
        }
        val posts=AtomicInteger()
        val origin="https://fixture.invalid"
        val api=LayaliApi(origin,session,fixtureRequest={path,method,_->
            if(method=="POST"&&path in setOf("/api/reels","/api/paid-posts","/api/services"))posts.incrementAndGet()
            when(path){
                "/api/me"->JSONObject().put("id",account).put("public_id","12345").put("display_name","حساب تجريبي").put("publishing_allowed",true)
                "/api/wallet"->JSONObject().put("available_cents",0)
                else->JSONObject().put("items",JSONArray())
            }
        })
        compose.setContent{ServerAppScreenContent(origin,testApi=api)}
        compose.waitUntil(10_000){compose.onAllNodesWithContentDescription("خيارات التصفح").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithContentDescription("خيارات التصفح").performSemanticsAction(SemanticsActions.OnClick)
        // The empty-home CTA has the same text and a Button role. Target the
        // distinct clickable dropdown item, not the CTA behind the menu.
        val menuItem=hasText("إنشاء محتوى") and hasClickAction() and
            !SemanticsMatcher.expectValue(SemanticsProperties.Role,Role.Button)
        compose.waitUntil(10_000){compose.onAllNodes(menuItem).fetchSemanticsNodes().size==1}
        compose.onNode(menuItem).performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.advanceTimeBy(1000)
        compose.waitUntil(10_000){compose.onAllNodesWithText("نشر ريلز").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("نشر ريلز").performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.advanceTimeBy(1000)
        compose.waitUntil(10_000){compose.onAllNodesWithText("إضافة المحتوى").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("أضف الفيديو").assertExists()
        compose.onNodeWithText("متابعة").assertIsNotEnabled()
        assertEquals(0,posts.get())
        capture("06-entry-reel-empty")
    }

    @Test fun homeFloatingLiveAndPencilOpenExistingRoutesWithoutCreatingAnything(){
        val account=180059
        val session=object:SessionStore{
            override fun read()="synthetic-not-a-real-session"
            override fun write(token:String)=Unit
            override fun clear()=Unit
        }
        val writes=CopyOnWriteArrayList<String>()
        val origin="https://fixture.invalid"
        val api=LayaliApi(origin,session,fixtureRequest={path,method,_->
            if(method=="POST"&&path in setOf("/api/reels","/api/paid-posts","/api/services","/api/live"))writes.add(path)
            when{
                path=="/api/me"->JSONObject().put("id",account).put("public_id","12345").put("display_name","حساب تجريبي").put("publishing_allowed",true)
                path=="/api/wallet"->JSONObject().put("available_cents",0)
                path.startsWith("/api/live")->JSONObject().put("items",JSONArray()).put("allowed",true).put("available",true)
                else->JSONObject().put("items",JSONArray())
            }
        })
        compose.setContent{ServerAppScreenContent(origin,testApi=api)}
        compose.waitUntil(10_000){compose.onAllNodesWithTag("home-publish-fab").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("home-live-fab").assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithTag("home-publish-fab").assertIsDisplayed().assertHasClickAction()
        capture("07-home-visible-actions")
        compose.onNodeWithTag("home-publish-fab").performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.advanceTimeBy(1000)
        compose.waitUntil(10_000){compose.onAllNodesWithText("نشر ريلز").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("نشر ريلز").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(10_000){compose.onAllNodesWithText("إضافة المحتوى").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("home-live-fab").assertDoesNotExist()
        compose.onNodeWithTag("home-publish-fab").assertDoesNotExist()
        compose.onNodeWithContentDescription("رجوع").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(10_000){compose.onAllNodesWithTag("home-live-fab").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("home-live-fab").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(10_000){compose.onAllNodesWithText("إعداد البث").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("إعداد البث").assertIsDisplayed()
        compose.onNodeWithTag("home-publish-fab").assertDoesNotExist()
        assertTrue(writes.isEmpty())
        capture("08-live-setup-from-home")
    }

    @Test fun trimCoverAndRetryGuardsMatchServerContract(){
        assertEquals(0 to 0,studioTrimSeconds(900,0,0))
        assertEquals(12 to 39,studioTrimSeconds(60,12,39))
        assertEquals(12 to 0,studioTrimSeconds(60,12,0))
        assertNull(studioTrimSeconds(60,39,12));assertNull(studioTrimSeconds(900,500,701))
        assertEquals(12f,studioCoverSecond(60,12,39,.5f))
        val body=JSONObject().put("media_id",mediaId).put("owner_only",false).put("comments_allowed",true)
            .put("caption","تجريبي").put("price_cents",0).put("cover_id",mediaId)
        assertTrue(studioPendingCreateValid("reel",body))
        assertFalse(studioPendingCreateValid("reel",JSONObject(body.toString()).put("price_cents",25)))
        assertFalse(studioPendingCreateValid("reel",JSONObject(body.toString()).put("owner_only",true)))
        assertFalse(studioPendingCreateValid("photo",body))
        assertTrue(studioPendingCreateValid("reel",JSONObject(body.toString()).put("booking_service_id",91)))
        assertFalse(studioPendingCreateValid("reel",JSONObject(body.toString()).put("booking_service_id",91).put("cover_id","").put("price_cents",25)))
    }
}
