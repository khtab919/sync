package com.example.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.example.ui.theme.MyApplicationTheme
import com.example.data.api.LayaliApi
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
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w320dp-h640dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StudioRealtimeUxTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()

    @Test fun hostValidationMirrorsExistingApiBoundsAndResumeIsSeparate(){
        assertTrue(liveHostSettingsValid("","25","30",false,"invalid",25))
        assertTrue(liveHostSettingsValid("Room","25","3600",true,"1000000",25))
        assertFalse(liveHostSettingsValid("x","25","30",false,"1",25))
        assertFalse(liveHostSettingsValid("Room","26","30",false,"1",25))
        assertFalse(liveHostSettingsValid("Room","25","29",false,"1",25))
        assertFalse(liveHostSettingsValid("Room","25","3601",false,"1",25))
        assertFalse(liveHostSettingsValid("Room","25","30",true,"0",25))
        assertFalse(liveHostSettingsValid("Room","25","30",true,"1000001",25))
        assertTrue(liveHostCanDispatch(true,false,false,false,true))
        assertFalse(liveHostCanDispatch(false,false,false,false,true))
        assertFalse(liveHostCanDispatch(true,true,false,false,true))
        assertFalse(liveHostCanDispatch(true,false,true,false,true))
        assertFalse(liveHostCanDispatch(true,false,false,true,true))
        assertFalse(liveHostCanDispatch(true,false,false,false,false))
    }

    @Composable
    private fun actualHost(title:String,checking:Boolean,start:()->Unit,close:()->Unit={}){
        LiveHostSetupScreen(onClose=close,audioOnly=true,onAudioOnlyChange={},title=title,onTitleChange={},
            privateLive=false,onPrivateLiveChange={},price="100",onPriceChange={},
            inviteOnly=false,onInviteOnlyChange={},invites="",onInvitesChange={},
            speakers="9",onSpeakersChange={},limit="25",onLimitChange={},minimum="30",onMinimumChange={},
            gifts=true,onGiftsChange={},giftGoal="0",onGiftGoalChange={},maximumLimit=25,busy=false,error="",
            checkingReadiness=checking,onStartStream=start)
    }

    @Test fun actualHostBlocksCheckingOrInvalidDraftAndStartsOnlyAfterExplicitTap(){
        var title by mutableStateOf("x")
        var checking by mutableStateOf(true)
        var starts=0
        compose.setContent{MyApplicationTheme{
            actualHost(title,checking,{starts++})
        }}
        compose.onNodeWithTag("live-host-validation").assertIsDisplayed()
        compose.onNodeWithTag("live-host-start").assertIsDisplayed().assertIsNotEnabled()
        compose.runOnIdle{title="Valid room"}
        compose.onNodeWithTag("live-host-validation").assertDoesNotExist()
        compose.onNodeWithTag("live-host-start").assertIsNotEnabled()
        compose.runOnIdle{checking=false;assertEquals(0,starts)}
        compose.onNodeWithTag("live-host-start").assertIsEnabled().performClick()
        compose.waitUntil(5000){starts==1}
        compose.runOnIdle{assertEquals(1,starts)}
    }

    @Test fun pendingHostIntentDoesNotConnectAfterReadinessChanges(){
        var checking by mutableStateOf(false)
        var starts=0
        compose.setContent{MyApplicationTheme{actualHost("Fixture room",checking,{starts++})}}
        compose.onNodeWithTag("live-host-start").assertIsEnabled()
        compose.mainClock.autoAdvance=false
        try{
            compose.onNodeWithTag("live-host-start").performClick()
            compose.mainClock.advanceTimeByFrame()
            compose.runOnIdle{checking=true}
            compose.mainClock.advanceTimeBy(550L)
        }finally{compose.mainClock.autoAdvance=true}
        compose.waitForIdle()
        compose.runOnIdle{assertEquals(0,starts)}
        compose.onNodeWithTag("live-host-start").assertIsNotEnabled()
        compose.runOnIdle{checking=false}
        compose.onNodeWithTag("live-host-start").assertIsEnabled()
        compose.runOnIdle{assertEquals(0,starts)}
    }

    @Test fun paidAdmissionCannotDismissEditOrJoinWhileConfirmationPending(){
        var busy by mutableStateOf(true)
        var password by mutableStateOf("abcd")
        var joins=0;var closes=0;var profiles=0
        val row=JSONObject().put("id","synthetic-room").put("title","Fixture room")
            .put("owner_name","Fixture host").put("private",true).put("price_cents",100)
            .put("password_protected",true).put("mode","audio")
        compose.setContent{MyApplicationTheme{LiveAdmissionDialog(row,password,busy,"",{password=it},
            {joins++},{closes++},{profiles++})}}
        compose.onNodeWithTag("live-admission-password").assertIsNotEnabled()
        compose.onNodeWithTag("live-admission-confirm").assertIsNotEnabled()
        compose.onNodeWithTag("live-admission-cancel").assertIsNotEnabled()
        compose.onNodeWithTag("live-admission-profile").assertIsNotEnabled()
        compose.runOnIdle{assertEquals(0,joins);assertEquals(0,closes);assertEquals(0,profiles);busy=false}
        compose.onNodeWithTag("live-admission-confirm").assertIsEnabled().performClick()
        compose.runOnIdle{assertEquals(1,joins);assertEquals("abcd",password)}
    }

    @Test fun callPageAndCaptureRequireCurrentAcceptedSessionAndTrustedResumedOrigin(){
        assertTrue(callMediaPageEligible("accepted","audio",true,true,false))
        assertFalse(callMediaPageEligible("ringing","video",true,true,false))
        assertFalse(callMediaPageEligible("ended","audio",true,true,false))
        assertFalse(callMediaPageEligible("accepted","video",false,true,false))
        assertFalse(callMediaPageEligible("accepted","video",true,false,false))
        assertFalse(callMediaPageEligible("accepted","video",true,true,true))
        val base="https://fixture.invalid"
        val url="$base/api/calls/synthetic/room"
        assertTrue(callCaptureRequestAllowed(true,true,true,url,base,base,"synthetic"))
        assertFalse(callCaptureRequestAllowed(true,false,true,url,base,base,"synthetic"))
        assertFalse(callCaptureRequestAllowed(true,true,false,url,base,base,"synthetic"))
        assertFalse(callCaptureRequestAllowed(false,true,true,url,base,base,"synthetic"))
        assertFalse(callCaptureRequestAllowed(true,true,true,url,"https://other.invalid",base,"synthetic"))
        assertFalse(callCaptureRequestAllowed(true,true,true,"$base/api/calls/other/room",base,base,"synthetic"))
    }

    @Test fun loadingCallEndRemainsVisibleAndRequiresExplicitConfirmation(){
        var open by mutableStateOf(false)
        var ends=0
        compose.setContent{
            CompositionLocalProvider(LocalRelaxiaLanguage provides "de"){MyApplicationTheme(layoutDirection=LayoutDirection.Ltr){
                CallLoadingFooter{open=true}
                if(open)NativeCallExitDialog({open=false},{ends++;open=false})
            }}
        }
        compose.onNodeWithTag("call-loading-end").assertIsDisplayed().performClick()
        compose.onNodeWithTag("native-call-end-cancel").assertIsDisplayed().performClick()
        compose.runOnIdle{assertEquals(0,ends)}
        compose.onNodeWithTag("call-loading-end").performClick()
        compose.onNodeWithTag("native-call-end-confirm").assertIsDisplayed().performClick()
        compose.runOnIdle{assertEquals(1,ends)}
    }

    @Test fun largeWaitingCallErrorKeepsEndAndRetryOutsideScrollableIdentity(){
        var ends=0;var retries=0
        compose.setContent{
            val d=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density,1.7f)){
                MyApplicationTheme{CallWaitingCard("Fixture long identity","",0,false,"ringing",true,
                    "Fixture error. ".repeat(45),true,{retries++},{ends++},publicId="12345")}
            }
        }
        compose.onNodeWithTag("call-waiting-retry").assertIsDisplayed().performClick()
        val end=compose.onNodeWithTag("call-waiting-end")
        end.assertIsDisplayed().performClick()
        val bounds=end.getUnclippedBoundsInRoot()
        assertTrue(bounds.bottom-bounds.top>=48.dp)
        compose.runOnIdle{assertEquals(1,retries);assertEquals(1,ends)}
    }

    @Test fun actualReelCommentRefreshUsesGetAndPreservesDraft(){
        val calls=CopyOnWriteArrayList<String>();val reads=AtomicInteger(0)
        val api=LayaliApi("https://fixture.invalid",fixtureRequest={path,method,body->
            check(path=="/api/publications/reel/42/comments")
            calls+=method
            check(method=="GET"&&body==null)
            val count=reads.incrementAndGet()
            val rows=JSONArray()
            if(count>=2)rows.put(JSONObject().put("id",2).put("name","Fixture name").put("body","Fresh fixture"))
            rows.put(JSONObject().put("id",1).put("name","Fixture name").put("body","First fixture"))
            JSONObject().put("items",rows).put("comment_count",rows.length())
        })
        compose.setContent{MyApplicationTheme{PublicationComments(api,"reel",42)}}
        compose.onNodeWithText("التعليقات").performClick()
        compose.waitUntil(10000){compose.onAllNodesWithText("First fixture").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("publication-comment-input").performTextInput("Draft fixture")
        compose.onNodeWithTag("publication-comment-refresh").assertIsEnabled().performClick()
        compose.waitUntil(10000){compose.onAllNodesWithText("Fresh fixture").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("Draft fixture").assertExists()
        compose.runOnIdle{assertEquals(listOf("GET","GET"),calls)}
    }

    @Test fun largeFontCommentComposerKeepsAccessibleSendAndDraftState(){
        var body by mutableStateOf("")
        var sending by mutableStateOf(false)
        var sent=0
        compose.setContent{
            val d=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density,1.6f),LocalRelaxiaLanguage provides "de"){
                MyApplicationTheme(layoutDirection=LayoutDirection.Ltr){
                    PublicationCommentComposer(body,{body=it},sending,sending){sent++;sending=true}
                }
            }
        }
        compose.onNodeWithTag("publication-comment-send").assertIsNotEnabled()
        compose.onNodeWithTag("publication-comment-input").performTextInput("Fixture text")
        compose.onNodeWithTag("publication-comment-send").assertIsDisplayed().assertIsEnabled().performClick()
        compose.onNodeWithTag("publication-comment-send").assertIsNotEnabled()
        compose.runOnIdle{assertEquals(1,sent);assertEquals("Fixture text",body)}
    }

    @Test fun homeLiveStripShowsRealHostNameAndOnlyGenuineViewerCount(){
        var selected=""
        val active=JSONObject().put("id","room-1").put("owner_name","Fixture host").put("status","active")
            .put("mode","video").put("viewers",1234)
        val other=JSONObject().put("id","room-2").put("owner_name","Other host").put("status","active").put("mode","audio")
        val stale=JSONObject().put("id","room-3").put("owner_name","Stale host").put("status","reconnecting").put("viewers",999)
        compose.setContent{
            val d=LocalDensity.current
            CompositionLocalProvider(LocalRelaxiaLanguage provides "de",LocalDensity provides Density(d.density,1.5f)){
                MyApplicationTheme(layoutDirection=LayoutDirection.Ltr){
                    RelaxiaActiveHomeStreams(listOf(active,JSONObject(active.toString()),other,stale),false,false,
                        {selected=it.getString("id")},{})
                }
            }
        }
        compose.onAllNodesWithTag("home-live-host-name",useUnmergedTree=true).assertCountEquals(2)
        compose.onAllNodesWithTag("home-live-viewer-count",useUnmergedTree=true).assertCountEquals(1)
        compose.onNodeWithText("Fixture host",useUnmergedTree=true).assertExists()
        compose.onNodeWithText("1.234",useUnmergedTree=true).assertExists()
        compose.onNodeWithText("Stale host",useUnmergedTree=true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Fixture host").performClick()
        compose.runOnIdle{assertEquals("room-1",selected)}
    }
}
