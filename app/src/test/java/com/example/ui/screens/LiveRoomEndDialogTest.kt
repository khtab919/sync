package com.example.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w320dp-h640dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveRoomEndDialogTest {
 @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
 @Test fun cancelAndPendingActionsAreSeparate(){
   var cancels=0;var confirms=0;val pending=mutableStateOf(false);val error=mutableStateOf("")
   compose.setContent{MyApplicationTheme{LiveRoomEndDialog(pending.value,error.value,{cancels++},{confirms++;pending.value=true})}}
   compose.onNodeWithText("إلغاء").assertIsDisplayed().performClick()
   compose.runOnIdle{assertEquals(1,cancels);assertEquals(0,confirms)}
   compose.onNodeWithText("تأكيد").assertIsDisplayed().performClick()
   compose.onNodeWithText("إلغاء").assertIsNotEnabled()
   compose.onNodeWithText("جارٍ الإنهاء…").assertIsNotEnabled()
   compose.runOnIdle{assertEquals(1,confirms);pending.value=false;error.value="تعذر تأكيد الإنهاء"}
   compose.onNodeWithText("تعذر تأكيد الإنهاء").assertIsDisplayed()
   compose.onNodeWithText("تأكيد").assertIsEnabled()
 }
}
