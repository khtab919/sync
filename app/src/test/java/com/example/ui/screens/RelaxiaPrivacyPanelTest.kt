package com.example.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.LayoutDirection
import com.example.R
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSA-w390dp-h844dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RelaxiaPrivacyPanelTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun policyIsTranslatedWithoutInventingPrepublicationModeration() {
        for (language in RelaxiaUiLanguages.keys) {
            val c=relaxiaLocalizedContext(compose.activity,language)
            assertTrue(c.getString(R.string.privacy_providers_body).contains("Railway"))
            assertTrue(c.getString(R.string.privacy_providers_body).contains("LiveKit"))
            val ageDigits = c.getString(R.string.privacy_age_body).mapNotNull { ch -> Character.digit(ch,10).takeIf { it >= 0 } }.joinToString("")
            assertTrue(ageDigits.contains("18"))
            assertTrue(c.getString(R.string.privacy_delete_body).length > 80)
        }
        val ar=relaxiaLocalizedContext(compose.activity,"ar")
        assertFalse(ar.getString(R.string.privacy_public_body).contains("الخدمات تُراجع قبل ظهورها"))
        assertTrue(ar.getString(R.string.privacy_public_body).contains("لا نضمن"))
        val en=relaxiaLocalizedContext(compose.activity,"en")
        assertEquals("Privacy and data protection",en.getString(R.string.privacy_title))
        assertTrue(en.getString(R.string.privacy_public_body).contains("do not guarantee"))
    }

    @Test fun controlsRouteActionsAndStopOnlyCurrentSessionAds() {
        val called=mutableListOf<String>()
        compose.setContent {
            var adsChoice by remember { mutableStateOf<Boolean?>(true) }
            CompositionLocalProvider(LocalRelaxiaLanguage provides "en") {
                MyApplicationTheme(layoutDirection = LayoutDirection.Ltr) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        RelaxiaPrivacyPanel(adsChoice,
                            { adsChoice=false; called.add("ads") },
                            { called.add("block") },
                            { called.add("account") },
                            { called.add("report") },
                            { called.add("support") },
                            { called.add("permissions") })
                    }
                }
            }
        }
        for (tag in listOf("privacy-blocked","privacy-account","privacy-report","privacy-permissions","privacy-support"))
            compose.onNodeWithTag(tag).performScrollTo().performClick()
        compose.onNodeWithTag("privacy-ad-status").assertTextEquals("Advertising has been allowed for this session.")
        compose.onNodeWithTag("privacy-ads-stop").performScrollTo().performClick()
        compose.onNodeWithTag("privacy-ad-status").assertTextEquals("Advertising has not been allowed for this session.")
        compose.onNodeWithTag("privacy-ads-stop").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("block","account","report","permissions","support","ads"),called) }
    }
}
