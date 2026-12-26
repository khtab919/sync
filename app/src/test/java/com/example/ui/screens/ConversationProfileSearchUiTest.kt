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
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w320dp-h700dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConversationProfileSearchUiTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    @Test fun profileIdentityIsOneActionWithSeparateCallControls() {
        var profile=0;var audio=0;var video=0
        compose.setContent { MyApplicationTheme {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.width(320.dp)) {
                    ChatHeader("نور",{}, {audio++},{},true, publicId="23456",
                        video={video++},openProfile={profile++})
                }
            }
        } }
        compose.onNodeWithText("نور").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("بدء اتصال").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("اتصال فيديو").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1,profile);assertEquals(1,audio);assertEquals(1,video) }
    }
    @Test fun searchFieldTypingAndClearAt320Dp() {
        var result=""
        compose.setContent { MyApplicationTheme {
            var query by remember { mutableStateOf("") }
            Surface(Modifier.fillMaxSize()) {
                Column { ConversationSearchField(query) {query=it;result=it} }
            }
        } }
        compose.onNode(hasSetTextAction()).assertIsDisplayed().performTextInput("٢٣٤٥٦")
        compose.runOnIdle { assertEquals("٢٣٤٥٦",result) }
        compose.onNodeWithContentDescription("مسح البحث").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("",result) }
    }
}
