package com.example.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w320dp-h640dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PrivateCallRecoveryTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    @Test fun speakerRouteBridgeRequiresActiveForegroundAndExactTrustedCall(){
        val base="https://test.example"
        val target="$base/api/calls/synthetic/room"
        assertTrue(callSpeakerRouteAllowed(true,true,target,base,"synthetic"))
        assertFalse(callSpeakerRouteAllowed(false,true,target,base,"synthetic"))
        assertFalse(callSpeakerRouteAllowed(true,false,target,base,"synthetic"))
        assertFalse(callSpeakerRouteAllowed(true,true,"https://other.example/api/calls/synthetic/room",base,"synthetic"))
        assertFalse(callSpeakerRouteAllowed(true,true,"$base/api/calls/other/room",base,"synthetic"))
    }
    @Test fun permissionOnlyAfterAcceptance(){
        listOf("ringing","missed","rejected","ended","").forEach{assertFalse(callMayRequestMedia(it,"audio"))}
        assertTrue(callMayRequestMedia("accepted","audio"))
        assertTrue(callMayRequestMedia("accepted","video"))
        assertFalse(callMayRequestMedia("accepted","unknown"))
    }
    @Test fun ringingCardAtLargeRtlTextHasSingleEndAction(){
        var endings=0
        compose.setContent{
            MyApplicationTheme{
                CompositionLocalProvider(LocalDensity provides Density(1f,1.6f),LocalLayoutDirection provides LayoutDirection.Rtl){
                    CallWaitingCard("اسم الطرف الآخر الطويل","",0,true,"ringing",true,"",false,{}, {endings++})
                }
            }
        }
        compose.onNodeWithText("يرنّ لدى الطرف الآخر").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("إعادة المحاولة").assertDoesNotExist()
        compose.onNodeWithText("إنهاء المكالمة").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle{assertEquals(1,endings)}
    }
}
