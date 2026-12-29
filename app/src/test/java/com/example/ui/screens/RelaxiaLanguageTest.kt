package com.example.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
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
class RelaxiaLanguageTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun localizedResourcesAreIndependentOfDeviceLocale() {
        val expected = mapOf("ar" to "دخول", "en" to "Sign in", "tr" to "Giriş yap", "de" to "Anmelden")
        for ((code, text) in expected) {
            val context = relaxiaLocalizedContext(compose.activity, code)
            assertEquals(text, context.getString(R.string.ui_sign_in))
            assertTrue(context.getString(R.string.ui_progress, 2).contains("2"))
        }
        assertEquals("ar", supportedRelaxiaLanguage("unknown"))
        assertEquals("ar", supportedRelaxiaLanguage(null))
    }

    @Test fun languagePickerChangesLoginScreenWithoutChangingFormValues() {
        compose.setContent {
            var language by remember { mutableStateOf("ar") }
            var email by remember { mutableStateOf("") }
            CompositionLocalProvider(LocalRelaxiaLanguage provides language) {
                MyApplicationTheme(layoutDirection = if (language == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    ReferenceLogin(false, false, "", "", "", email, false,
                        {}, {}, { email = it }, {}, {}, {},
                        onLanguageChange = { language = it })
                }
            }
        }
        compose.onNodeWithText("البريد الإلكتروني").performScrollTo().performTextInput("test@example.com")
        compose.onNodeWithText("لغة التطبيق: العربية").performScrollTo().performClick()
        compose.onNodeWithText("English").performClick()
        compose.onNodeWithText("Welcome back").assertExists()
        compose.onNodeWithText("test@example.com").assertExists()
        compose.onNodeWithText("App language: English").performScrollTo().performClick()
        compose.onNodeWithText("Türkçe").performClick()
        compose.onNodeWithText("Tekrar hoş geldiniz").assertExists()
        compose.onNodeWithText("Uygulama dili: Türkçe").performScrollTo().performClick()
        compose.onNodeWithText("Deutsch").performClick()
        compose.onNodeWithText("Willkommen zurück").assertExists()
        compose.onNodeWithText("App-Sprache: Deutsch").performScrollTo().performClick()
        compose.onNodeWithText("العربية").performClick()
        compose.onNodeWithText("أهلًا بعودتك").assertExists()
        compose.onNodeWithText("test@example.com").assertExists()
    }
}
