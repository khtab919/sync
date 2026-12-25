package com.example.media

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w320dp-h760dp-port-mdpi")
class RoomAudioSharePromptTest{
    @get:Rule val compose=createComposeRule()
    @Test fun noPrepareBeforeExplicitFileRights(){
        var prepared=false
        compose.setContent{CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl){
            MaterialTheme{RoomAudioSharePrompt("synthetic-test.wav",{prepared=true},{})}
        }}
        compose.onNodeWithText("صوت من تطبيق آخر").assertIsDisplayed()
        compose.onNodeWithText("synthetic-test.wav").assertIsDisplayed()
        compose.onNodeWithText("تجهيز الصوت").assertIsNotEnabled()
        assertFalse(prepared)
        compose.onNodeWithText("أؤكد أن لدي حق بث هذا الملف").performClick()
        compose.onNodeWithText("تجهيز الصوت").assertIsEnabled().performClick()
        compose.runOnIdle{assertTrue(prepared)}
    }
}
