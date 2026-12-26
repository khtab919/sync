package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.example.data.api.LayaliApi
import com.example.data.api.SessionStore
import com.example.notifications.NotificationRoutes
import com.example.ui.theme.MyApplicationTheme
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w320dp-h760dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoEngagementUiTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private val origin="https://fixture.invalid"
    private fun photo()=JSONObject().put("id",123).put("kind","photo").put("owner_id",82)
        .put("owner_name","صورة اختبار").put("owner_only",false).put("price_cents",0)
        .put("locked",false).put("engagement_version",1).put("can_like",true)
        .put("liked",false).put("like_count",0).put("comments_allowed",true).put("comment_count",0)
        .put("share_url","$origin/s/photo/123")
    @Test fun canonicalShareRejectsMediaTokensPrivatePaidAndForeignLinks(){
        assertEquals("$origin/s/photo/123",photoShareReference(photo(),origin))
        for(value in listOf("$origin/api/media/abc?grant=secret","$origin/s/photo/123?grant=secret",
            "https://other.invalid/s/photo/123","$origin/s/photo/124","http://fixture.invalid/s/photo/123")){
            assertNull(photoShareReference(photo().put("share_url",value),origin))
        }
        assertNull(photoShareReference(photo().put("price_cents",1),origin))
        assertNull(photoShareReference(photo().put("owner_only",true),origin))
        assertNull(photoShareReference(photo().put("locked",true),origin))
        assertNull(photoShareReference(photo().put("engagement_version",0),origin))
    }
    @Test fun actualLikeButtonWaitsForServerAndUsesCurrentBoolean(){
        val actions=CopyOnWriteArrayList<Boolean>()
        val session=object:SessionStore{
            override fun read()="synthetic-session"
            override fun write(token:String)=Unit
            override fun clear()=Unit
        }
        val api=LayaliApi(origin,session,fixtureRequest={path,method,body->
            assertEquals("/api/paid-posts/123/like",path)
            assertEquals("POST",method)
            val enabled=requireNotNull(body).getBoolean("enabled")
            actions.add(enabled)
            JSONObject().put("liked",enabled).put("like_count",if(enabled)1 else 0)
        })
        compose.setContent{
            MyApplicationTheme{Surface{
                CreatorContentCard(api,photo(),false,{}, {}, {}, {},homePresentation=true)
            }}
        }
        compose.onNodeWithContentDescription("إعجاب").assertIsDisplayed().performClick()
        compose.waitUntil(10000){compose.onAllNodesWithContentDescription("إلغاء الإعجاب").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("إعجاب 1").assertIsDisplayed()
        compose.onNodeWithContentDescription("إلغاء الإعجاب").performClick()
        compose.waitUntil(10000){actions.size==2}
        assertEquals(listOf(true,false),actions.toList())
    }
    @Test fun actualShareButtonOpensNativeChooserForCanonicalReferenceOnly(){
        val api=LayaliApi(origin,fixtureRequest={_,_,_->error("sharing must not issue an API write")})
        compose.setContent{
            MyApplicationTheme{Surface{
                CreatorContentCard(api,photo(),false,{}, {}, {}, {},homePresentation=true)
            }}
        }
        compose.onNodeWithContentDescription("مشاركة",substring=true).assertIsDisplayed().performClick()
        compose.runOnIdle{
            val chooser=Shadows.shadowOf(compose.activity).nextStartedActivity
            assertEquals(Intent.ACTION_CHOOSER,chooser.action)
            val send=chooser.getParcelableExtra(Intent.EXTRA_INTENT,Intent::class.java)
            assertEquals(Intent.ACTION_SEND,send?.action)
            assertEquals("text/plain",send?.type)
            assertEquals("$origin/s/photo/123",send?.getStringExtra(Intent.EXTRA_TEXT))
            assertNull(send?.data)
        }
    }
    @Test fun externalPhotoDeepLinkAcceptsOnlyCanonicalPositiveId(){
        NotificationRoutes.pending.value=null
        try {
            NotificationRoutes.accept(Intent(Intent.ACTION_VIEW,Uri.parse("relaxia://photo/123")))
            assertEquals(mapOf("category" to "photo","target" to "123"),NotificationRoutes.pending.value)
            for(value in listOf("relaxia://photo/0","relaxia://photo/123?token=secret","relaxia://photo/123/4","relaxia://photo/2147483648","relaxia://photo/abc")){
                NotificationRoutes.pending.value=null
                NotificationRoutes.accept(Intent(Intent.ACTION_VIEW,Uri.parse(value)))
                assertNull(NotificationRoutes.pending.value)
            }
        }finally{NotificationRoutes.pending.value=null}
    }
}
