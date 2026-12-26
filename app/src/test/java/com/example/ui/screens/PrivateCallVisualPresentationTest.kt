package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.ui.theme.MyApplicationTheme
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Screens are actual Compose, rendered with synthetic identities and no media/provider calls. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w360dp-h800dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PrivateCallVisualPresentationTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private fun incoming()=JSONObject().put("id","synthetic-call").put("callee_id",7)
        .put("caller_name","مستخدم تجريبي").put("caller_public_id","12345")
        .put("caller_frame",0).put("caller_avatar","").put("status","ringing").put("mode","video")
    // Capture the actual rendered Android content using the existing native
    // fixture harness; Robolectric PixelCopy can time out despite passing UI assertions.
    private fun save(name:String){
        compose.waitForIdle()
        compose.runOnIdle{
            val view=compose.activity.findViewById<View>(android.R.id.content)
            val image=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            File("build/reference-previews/$name.png").apply{parentFile?.mkdirs()}.outputStream().use{
                assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it))
            }
            image.recycle()
        }
    }
    @Test @Config(qualifiers="ar-rSA-w320dp-h640dp-port-mdpi")
    fun largeRtlIncomingAt320HasReachableAcceptRejectAndConfirmedIdentity(){
        var accepts=0;var rejects=0
        compose.setContent{
            MyApplicationTheme(darkTheme=true){
                CompositionLocalProvider(LocalDensity provides Density(1f,1.6f),LocalLayoutDirection provides LayoutDirection.Rtl){
                    Surface(Modifier.fillMaxSize()){Box(contentAlignment=Alignment.Center){
                        IncomingCallPanel(incoming(),false,{accepts++},{rejects++})
                    }}
                }
            }
        }
        compose.onNodeWithText("مكالمة فيديو واردة").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("ID: 12345").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("ينتظر ردّك").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("لن تعمل الوسائط قبل قبولك ومنح الإذن.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("قبول").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        compose.onNodeWithText("رفض").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle{assertEquals(1,accepts);assertEquals(1,rejects)}
        compose.onNodeWithContentDescription("كتم الميكروفون").assertDoesNotExist()
        save("private-incoming-dark-320-large-rtl")
    }
    @Test fun incomingBusyDisablesBothActionsAndDisplaysIdentityFallbackWithoutRawHandle(){
        val row=incoming().put("caller_name","member_1234567890abcdef").put("mode","audio")
        compose.setContent{MyApplicationTheme{Surface(Modifier.fillMaxSize()){Box(contentAlignment=Alignment.Center){
            IncomingCallPanel(row,true,{error("busy accept")},{error("busy reject")})
        }}}}
        compose.onNodeWithText("مكالمة صوتية واردة").assertIsDisplayed()
        compose.onNodeWithText("ID: 12345").assertIsDisplayed()
        compose.onNodeWithText("member_1234567890abcdef").assertDoesNotExist()
        compose.onNodeWithText("جارٍ التحقق من الطلب").assertIsDisplayed()
        compose.onNodeWithText("قبول").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("رفض").assertIsDisplayed().assertIsNotEnabled()
        save("private-incoming-day-360-busy")
    }
    @Test @Config(qualifiers="ar-rSA-w430dp-h900dp-port-mdpi")
    fun acceptedPreparationNeverClaimsConnectedAndHasEndAt430(){
        var ends=0
        compose.setContent{MyApplicationTheme(darkTheme=true){Surface(Modifier.fillMaxSize()){
            CallWaitingCard("مستخدم تجريبي","",0,true,"accepted",true,"",false,{}, {ends++},publicId="12345")
        }}}
        compose.onNodeWithText("جارٍ تجهيز الاتصال").assertIsDisplayed()
        compose.onNodeWithText("تم قبول الطلب. جارٍ تجهيز الوسائط؛ الاتصال لم يتأكد بعد.").assertIsDisplayed()
        compose.onNodeWithText("متصل").assertDoesNotExist()
        compose.onNodeWithText("ID: 12345").assertIsDisplayed()
        compose.onNodeWithText("إنهاء المكالمة").assertIsDisplayed().performClick()
        compose.runOnIdle{assertEquals(1,ends)}
        save("private-waiting-dark-430-accepted")
    }
    @Test fun droppedStateShowsActualErrorAndRetryNeverMasksItAsRinging(){
        var retries=0
        compose.setContent{MyApplicationTheme{Surface(Modifier.fillMaxSize()){
            CallWaitingCard("مستخدم تجريبي","",0,false,"ringing",true,"تعذّر التحقق من حالة المكالمة. تحقق من الاتصال.",true,{retries++},{})
        }}}
        compose.onNodeWithText("تعذّر الاتصال").assertIsDisplayed()
        compose.onNodeWithText("يرنّ لدى الطرف الآخر").assertDoesNotExist()
        compose.onNodeWithText("تعذّر التحقق من حالة المكالمة. تحقق من الاتصال.").assertIsDisplayed()
        compose.onNodeWithText("إعادة المحاولة").assertIsDisplayed().performClick()
        compose.runOnIdle{assertEquals(1,retries)}
        save("private-waiting-day-360-dropped")
    }
    @Test fun terminalStateReturnsToChatAndNoRetry(){
        var returns=0
        compose.setContent{MyApplicationTheme{Surface(Modifier.fillMaxSize()){
            CallWaitingCard("مستخدم تجريبي","",0,false,"missed",true,"",false,{}, {returns++})
        }}}
        compose.onNodeWithText("لم يتم الرد").assertIsDisplayed()
        compose.onNodeWithText("إعادة المحاولة").assertDoesNotExist()
        compose.onNodeWithText("إنهاء المكالمة").assertDoesNotExist()
        compose.onNodeWithText("العودة إلى المحادثة").assertIsDisplayed().performClick()
        compose.runOnIdle{assertEquals(1,returns)}
    }
    @Test fun actualIncomingDialogUsesSamePanelAndAcceptCallbackOnce(){
        var accepts=0;var rejects=0
        compose.setContent{MyApplicationTheme{IncomingCallPresentation(incoming(),false,{accepts++},{rejects++})}}
        compose.onNodeWithTag("incoming-call-panel").assertIsDisplayed()
        compose.onNodeWithText("قبول").assertIsDisplayed().performClick()
        compose.runOnIdle{assertEquals(1,accepts);assertEquals(0,rejects)}
    }
    @Test fun incomingResponseMustMatchExactParticipantAndConfirmedAction(){
        val response=incoming().put("status","accepted")
        assertTrue(incomingCallAcknowledged(response,"synthetic-call",7,"accept"))
        assertFalse(incomingCallAcknowledged(response,"other",7,"accept"))
        assertFalse(incomingCallAcknowledged(response,"synthetic-call",8,"accept"))
        assertFalse(incomingCallAcknowledged(response,"synthetic-call",7,"reject"))
        assertTrue(incomingCallAcknowledged(JSONObject(response.toString()).put("status","rejected"),"synthetic-call",7,"reject"))
        assertFalse(incomingCallAcknowledged(JSONObject(response.toString()).put("status","ringing"),"synthetic-call",7,"accept"))
        assertFalse(incomingCallAcknowledged(response,"synthetic-call",7,"end"))
    }
}
