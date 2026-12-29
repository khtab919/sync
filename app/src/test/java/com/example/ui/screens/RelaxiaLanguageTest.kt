package com.example.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.LayoutDirection
import com.example.R
import com.example.data.api.LayaliApi
import com.example.data.api.SessionStore
import org.json.JSONObject
import org.json.JSONArray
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
        val expected = mapOf(
            "ar" to "دخول", "en" to "Sign in", "tr" to "Giriş yap", "de" to "Anmelden",
            "fr" to "Se connecter", "es" to "Iniciar sesión", "it" to "Accedi", "pt" to "Entrar",
            "ru" to "Войти", "fa" to "ورود", "ur" to "سائن ان", "hi" to "साइन इन करें"
        )
        assertEquals(RelaxiaUiLanguages.keys, expected.keys)
        for ((code, text) in expected) {
            val context = relaxiaLocalizedContext(compose.activity, code)
            assertEquals(text, context.getString(R.string.ui_sign_in))
            assertTrue(context.getString(R.string.ui_progress, 2).any { Character.digit(it, 10) == 2 })
        }
        assertEquals("ar", supportedRelaxiaLanguage("unknown"))
        assertEquals("ar", supportedRelaxiaLanguage(null))
        assertEquals("fa", supportedRelaxiaLanguage("fa-IR"))
        assertEquals("ur", supportedRelaxiaLanguage("ur_PK"))
        assertEquals("pt", supportedRelaxiaLanguage("pt-BR"))
        for (language in expected.keys) {
            val direction = if (language in setOf("ar", "fa", "ur")) LayoutDirection.Rtl else LayoutDirection.Ltr
            assertEquals(direction, relaxiaLayoutDirection(language))
        }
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
    @Test fun actualSignedInEntrySettingsPersistLanguageAndKeepNavigationRoutes() {
        val preferences = compose.activity.getSharedPreferences("layali_appearance", 0)
        preferences.edit().putString("language", "ar").commit()
        val session = object : SessionStore {
            override fun read() = "synthetic-session-not-real-credentials"
            override fun write(token: String) = Unit
            override fun clear() = Unit
        }
        val origin = "https://fixture.invalid"
        val api = LayaliApi(origin, session, fixtureRequest = { path, _, _ ->
            when {
                path == "/api/me" -> JSONObject().put("id", 71).put("public_id", "12345").put("display_name", "Fixture name")
                path == "/api/wallet" -> JSONObject().put("available_cents", 0)
                path == "/health/" -> JSONObject()
                else -> JSONObject().put("items", JSONArray())
            }
        })
        compose.setContent { ServerAppScreenContent(origin, testApi = api) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("حسابي").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("حسابي").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("الإعدادات").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("الإعدادات").performClick()
        compose.onNodeWithText("لغة التطبيق: العربية").performScrollTo().performClick()
        compose.onNodeWithText("Deutsch").performClick()
        compose.onNodeWithText("App-Sprache: Deutsch").assertExists()
        compose.onNodeWithText("Dunkelmodus").assertExists()
        compose.runOnIdle { assertEquals("de", preferences.getString("language", null)) }
        compose.onNodeWithText("Datenschutz und Inhaltsregeln").performScrollTo().performClick()
        compose.onNodeWithText("Datenschutz und Datensicherheit").assertExists()
        compose.onNodeWithText("Die App verarbeitet Anmelde- und Profilinformationen", substring = true).assertExists()
        compose.onNodeWithContentDescription("Zurück").performClick()
        compose.onNodeWithContentDescription("Zurück").performClick()
        compose.onNodeWithText("Mein Konto").assertExists()
        compose.onNodeWithText("Markt").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Markt").fetchSemanticsNodes().size >= 2 }
    }
    @Test fun nativeHomeFabUsesLocalizedAccessibilityAndPreservesAction() {
        var liveOpen = 0
        compose.setContent {
            CompositionLocalProvider(LocalRelaxiaLanguage provides "tr") {
                MyApplicationTheme(layoutDirection = LayoutDirection.Ltr) {
                    HomeStartBroadcastButton { liveOpen++ }
                }
            }
        }
        compose.onNodeWithTag("home-live-fab").assert(hasContentDescription("Canlı yayın başlat")).performClick()
        compose.runOnIdle { assertEquals(1, liveOpen) }
    }

    @Test fun liveFilterDisplaysLocalizedTextButSendsStableBackendKey() {
        var filter = ""
        compose.setContent {
            CompositionLocalProvider(LocalRelaxiaLanguage provides "tr") {
                MyApplicationTheme(layoutDirection = LayoutDirection.Ltr) {
                    LiveLobbyFilters(filter) { filter = it }
                }
            }
        }
        compose.onNodeWithText("Ücretsiz").performClick()
        compose.runOnIdle { assertEquals("free", filter) }
    }

    @Test fun walletBuyActionUsesLocalizedLabel() {
        var buyOpen = 0
        compose.setContent {
            CompositionLocalProvider(LocalRelaxiaLanguage provides "tr") {
                MyApplicationTheme(layoutDirection = LayoutDirection.Ltr) {
                    WalletSummary(1200L, false, "", { buyOpen++ }, {}, {})
                }
            }
        }
        compose.onNodeWithText("Bakiye mağazası").performClick()
        compose.runOnIdle { assertEquals(1, buyOpen) }
    }

    @Test fun chatGiftActionUsesLocalizedAccessibilityLabel() {
        var giftOpen = 0
        compose.setContent {
            CompositionLocalProvider(LocalRelaxiaLanguage provides "tr") {
                MyApplicationTheme(layoutDirection = LayoutDirection.Ltr) {
                    ChatComposerWithActions("", {}, false, {}, {}, gift = { giftOpen++ }, send = {})
                }
            }
        }
        compose.onNodeWithContentDescription("Hediye gönder").performClick()
        compose.runOnIdle { assertEquals(1, giftOpen) }
    }
    @Test fun actualPublishingStudioSwitchesMediaModeAndShowsGermanValidation() {
        val origin = "https://fixture.invalid"
        val api = LayaliApi(origin, object : SessionStore {
            override fun read(): String? = null
            override fun write(token: String) = Unit
            override fun clear() = Unit
        }, fixtureRequest = { _, _, _ -> JSONObject().put("items", JSONArray()) })
        compose.setContent {
            CompositionLocalProvider(LocalRelaxiaLanguage provides "de") {
                MyApplicationTheme(layoutDirection = LayoutDirection.Ltr) {
                    SellerPublishScreen(api, back = {})
                }
            }
        }
        compose.onNodeWithText("Angebot").assertExists()
        compose.onNodeWithText("Füge deinem Inhalt ein Foto hinzu").performScrollTo().assertExists()
        compose.onNodeWithText("Weiter").assertIsNotEnabled()
        compose.onNodeWithText("Reel").performClick()
        compose.onNodeWithText("Füge dein Video hinzu").performScrollTo().assertExists()
        compose.onNodeWithText("Weiter").assertIsNotEnabled()
    }

    @Test fun applicationOwnedValidationIsTranslatedWithoutChangingUnknownContent() {
        compose.setContent {
            CompositionLocalProvider(LocalRelaxiaLanguage provides "de") {
                MyApplicationTheme {
                    androidx.compose.foundation.layout.Column {
                        ReferenceStatusBanner("إحدى البيانات غير صحيحة. راجع الحقول ثم حاول مجددًا.", error = true)
                        ReferenceStatusBanner("Unknown exact fixture message.")
                    }
                }
            }
        }
        compose.onNodeWithText("Einige Angaben sind ungültig. Überprüfe die Felder und versuche es erneut.").assertExists()
        compose.onNodeWithText("Unknown exact fixture message.").assertExists()
    }
    @Test fun persistedLocaleDrivesNativeNotificationLabelsAndKeepsChannelIds() {
        val context = compose.activity
        val pref = context.getSharedPreferences("layali_appearance", 0)
        val previous = pref.getString("language", null)
        try {
            pref.edit().putString("language", "de").commit()
            assertEquals("de", deviceRelaxiaLanguage(context))
            assertEquals("Update erforderlich", deviceUiText(context, R.string.ui_release_required))
            assertEquals("Nachrichten", com.example.notifications.NotificationRoutes.localizedChannelName(context, "messages"))
            assertEquals("Buchungen", com.example.notifications.NotificationRoutes.localizedChannelName(context, "bookings"))
            assertEquals(setOf("follow", "messages", "calls", "live", "bookings", "wallet"),
                com.example.notifications.NotificationRoutes.channels.keys)
        } finally {
            if (previous == null) pref.edit().remove("language").commit() else pref.edit().putString("language", previous).commit()
        }
    }

    @Test fun actualAudioSharePromptLocalizesRightsWithoutChangingFileOrPreparingEarly() {
        var prepared = 0
        compose.setContent {
            CompositionLocalProvider(LocalRelaxiaLanguage provides "de") {
                MyApplicationTheme(layoutDirection = LayoutDirection.Ltr) {
                    com.example.media.RoomAudioSharePrompt("fixture-file.mp3", { prepared++ }, {})
                }
            }
        }
        compose.onNodeWithText("Audio aus einer anderen App").assertExists()
        compose.onNodeWithText("fixture-file.mp3").assertExists()
        compose.onNodeWithText("Audio vorbereiten").assertIsNotEnabled()
        compose.onNodeWithText("Ich bestätige, dass ich die Rechte zum Streamen dieser Datei habe").performClick()
        compose.onNodeWithText("Audio vorbereiten").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, prepared) }
    }
    @Test fun localizedAdConsentKeepsExplicitOptOutActionAndDoesNotLoadAds() {
        var selected: Boolean? = null
        compose.setContent {
            CompositionLocalProvider(LocalRelaxiaLanguage provides "de") {
                MyApplicationTheme(layoutDirection = LayoutDirection.Ltr) {
                    ExoClickPrivacyChoice(null) { selected = it }
                }
            }
        }
        compose.onNodeWithText("Externe Werbung").assertExists()
        compose.onNodeWithText("Ablehnen").performClick()
        compose.runOnIdle { assertEquals(false, selected) }
    }

    @Test fun localizedInvoiceTimerRetainsExactDurationAndOfferPercentage() {
        val localized = relaxiaLocalizedContext(compose.activity, "de")
        assertEquals("Rechnungsgültigkeit: 02:03", localized.getString(R.string.ui_invoice_timer, 2, 3))
        val offer = localized.getString(R.string.ui_topup_offers)
        assertTrue(offer.contains("4 %"))
        assertTrue(offer.contains("6 %"))
        assertTrue(offer.contains("8 %"))
    }
    @Test fun actualLoginPickerIncludesAllTwelveAndSwitchesPersianUrduRtl() {
        var chosen = "ar"
        compose.setContent {
            var language by remember { mutableStateOf("ar") }
            CompositionLocalProvider(LocalRelaxiaLanguage provides language) {
                MyApplicationTheme {
                    ReferenceLogin(false, false, "", "", "", "", false,
                        {}, {}, {}, {}, {}, {},
                        onLanguageChange = { language = it; chosen = it })
                }
            }
        }
        compose.onNodeWithText("لغة التطبيق: العربية").performScrollTo().performClick()
        compose.onNodeWithText("فارسی").performScrollTo().performClick()
        compose.onNodeWithText("خوش برگشتید").assertExists()
        compose.onNodeWithText("زبان برنامه: فارسی").performScrollTo().performClick()
        compose.onNodeWithText("اردو").performScrollTo().performClick()
        compose.onNodeWithText("خوش آمدید").assertExists()
        compose.runOnIdle { assertEquals("ur", chosen) }
    }

    @Test fun privateCallErrorsUseSelectedLanguageWithoutChangingSecurityMessage() {
        compose.setContent {
            CompositionLocalProvider(LocalRelaxiaLanguage provides "de") {
                MyApplicationTheme(layoutDirection = LayoutDirection.Ltr) {
                    ReferenceStatusBanner("شهادة أمان الخادم غير صالحة. لم يُفتح الاتصال.", true)
                }
            }
        }
        compose.onNodeWithText("Das Sicherheitszertifikat des Servers ist ungültig. Es wurde keine Verbindung aufgebaut.").assertExists()
        for (language in RelaxiaUiLanguages.keys) {
            val c = relaxiaLocalizedContext(compose.activity, language)
            assertTrue(c.getString(com.example.R.string.call_error_certificate).length > 20)
        }
    }
}
