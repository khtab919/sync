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
            org.junit.Assert.assertTrue(compose.onAllNodesWithText("مضيف تجريبي").fetchSemanticsNodes().isNotEmpty())
            if(mode=="معاينة الهدايا") compose.onNodeWithContentDescription("إغلاق الهدايا").performClick()
            compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("تأكيد الإنهاء").performClick()
            compose.onNodeWithText("Relaxia · Native QA").assertIsDisplayed()
        }
    }
    @Test fun selectedGiftArtAndLocalSend(){
        compose.onNodeWithText("معاينة الهدايا").performClick()
        compose.onNodeWithText("قلب").performClick()
        compose.onNodeWithContentDescription("إرسال تجريبي قلب").assertIsDisplayed().performClick()
        compose.onNodeWithText("معاينة · ليست بثًا").assertIsDisplayed()
        compose.onNodeWithText("أرسل قلب ×1").assertExists()
        compose.onNodeWithText("تجريبي · دون خصم").assertExists()
    }
    @Test fun giftCategoryShowsLicensedArt(){
        compose.onNodeWithText("معاينة الهدايا").performClick()
        compose.onNodeWithText("خيال").performScrollTo().performClick()
        compose.onNodeWithText("صاروخ").assertIsDisplayed()
        compose.onNodeWithContentDescription("صاروخ · صورة الهدية").assertIsDisplayed()
        compose.onNodeWithText("معاينة محلية · قيم افتراضية").assertIsDisplayed()
    }
}
