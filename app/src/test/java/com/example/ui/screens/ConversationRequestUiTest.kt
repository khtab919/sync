package com.example.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.example.ui.theme.MyApplicationTheme
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w320dp-h700dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConversationRequestUiTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    @Test fun serverStateCannotInventAllowanceOrUnlock() {
        assertTrue(conversationRequestState(null).canSend)
        val blocked=conversationRequestState(JSONObject().put("state","waiting").put("remaining",0).put("can_send",false))
        assertFalse(blocked.canSend);assertFalse(blocked.canCall)
        assertFalse(conversationRequestState(JSONObject().put("state","unknown").put("can_send",true)).canSend)
        assertFalse(conversationRequestState(JSONObject().put("state","waiting").put("can_send",true)).canSend)
        assertFalse(conversationRequestState(JSONObject().put("state","waiting").put("remaining",0).put("can_send",true)).canSend)
        val incoming=conversationRequestState(JSONObject().put("state","incoming").put("can_send",true))
        assertTrue(incoming.isIncoming);assertFalse(incoming.canCall)
    }
    @Test fun recipientControlsAndRequestTabsAt320Dp() {
        var action="";var selected=""
        compose.setContent { MyApplicationTheme {
            Surface(Modifier.fillMaxSize()) { Column(Modifier.width(320.dp)){
                ConversationInboxSelector("main",3){selected=it}
                ConversationRequestBanner(ConversationRequestState("incoming"),false,{action=it},{action="block"})
            } }
        } }
        compose.onNodeWithText("الطلبات · 3").assertIsDisplayed().performClick()
        compose.onNodeWithText("قبول طلب المراسلة").assertIsDisplayed().performClick()
        compose.runOnIdle{assertEquals("requests",selected);assertEquals("accept",action)}
        compose.onNodeWithText("تجاهل").assertIsDisplayed().performClick()
        compose.runOnIdle{assertEquals("ignore",action)}
        compose.onNodeWithText("رفض").assertIsDisplayed().performClick()
        compose.runOnIdle{assertEquals("decline",action)}
        compose.onNodeWithText("حظر").assertIsDisplayed().performClick()
        compose.runOnIdle{assertEquals("block",action)}
    }
}
