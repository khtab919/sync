package com.example.ui.screens

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w390dp-h844dp-port-mdpi")
class NativeStagePreviewActivityTest {
    @get:Rule val compose=createAndroidComposeRule<NativeStagePreviewActivity>()
    @Test fun allFourLocalPanelsOpenWithoutNetwork(){
        listOf("معاينة البث المرئي","معاينة الغرفة الصوتية","معاينة التحدي","معاينة الهدايا").forEach { mode ->
            compose.onNodeWithText(mode).assertIsDisplayed().performClick()
            compose.onNodeWithText("معاينة · ليست بثًا").assertIsDisplayed()
            compose.onNodeWithTag("native-stage-host-name").assertIsDisplayed().assertTextEquals("مضيف تجريبي")
            if(mode == "معاينة الهدايا") {
                compose.onNodeWithContentDescription("شبكة الهدايا: 4 أعمدة").assertExists()
                compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
                compose.onNodeWithContentDescription("شبكة الهدايا: 4 أعمدة").assertDoesNotExist()
            }
            compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("Relaxia · Native QA").assertIsDisplayed()
        }
    }
}
