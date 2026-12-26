package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.example.ui.theme.MyApplicationTheme
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSA-w390dp-h844dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReferenceDesignTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun screenshot(name: String) {
        val output = File("build/reference-previews/$name.png")
        output.parentFile?.mkdirs()
        compose.runOnIdle {
            val view = compose.activity.findViewById<View>(android.R.id.content)
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }

    @Test fun officialWebsiteOpensFixedHttpsAddressExternally() {
        var launched: android.content.Intent? = null
        compose.setContent { MyApplicationTheme { OfficialWebsiteRow { launched = it } } }
        compose.onNodeWithText("الموقع الرسمي").assertIsDisplayed().performClick()
        compose.runOnIdle {
            val intent = requireNotNull(launched)
            org.junit.Assert.assertEquals(android.content.Intent.ACTION_VIEW, intent.action)
            org.junit.Assert.assertTrue(intent.hasCategory(android.content.Intent.CATEGORY_BROWSABLE))
            org.junit.Assert.assertEquals("https://relaxia.space", intent.dataString)
            org.junit.Assert.assertNull(intent.extras)
        }
    }

    @Test fun verifiedWebsiteAndDepositUseOnlyExactHttpsEndpoints() {
        val publicSite = officialWebsiteIntent(verified = true)
        org.junit.Assert.assertEquals("https://relaxiaapp.com", publicSite.dataString)
        org.junit.Assert.assertNull(publicSite.extras)
        org.junit.Assert.assertNull(externalDepositIntent("https://api.relaxiaapp.com/deposit/", apiDomainVerified = false))
        val deposit = requireNotNull(externalDepositIntent("https://api.relaxiaapp.com/deposit/", apiDomainVerified = true))
        org.junit.Assert.assertEquals("https://api.relaxiaapp.com/deposit/", deposit.dataString)
        org.junit.Assert.assertNull(deposit.extras)
        for (bad in listOf("https://relaxiaapp.com/deposit/", "https://api.relaxiaapp.com/deposit/?token=example",
            "https://api.relaxiaapp.com:444/deposit/", "http://api.relaxiaapp.com/deposit/",
            "https://api.relaxiaapp.com.evil.invalid/deposit/")) {
            org.junit.Assert.assertNull(externalDepositIntent(bad, apiDomainVerified = true))
        }
        // Live and call bridge origins remain strict; the alias is NOT a universal allowlist.
        org.junit.Assert.assertTrue(trustedCallOrigin("https://api.relaxiaapp.com", "https://api.relaxiaapp.com"))
        org.junit.Assert.assertFalse(trustedCallOrigin("https://relaxia-mobile-production.up.railway.app", "https://api.relaxiaapp.com"))
    }

    @Test fun loginSwitchesToRealRegistrationFields() {
        compose.setContent {
            var register by remember { mutableStateOf(false) }
            var gender by remember { mutableStateOf("") }
            var adultConfirmed by remember { mutableStateOf(false) }
            var name by remember { mutableStateOf("") }
            var password by remember { mutableStateOf("") }
            var email by remember { mutableStateOf("") }
            MyApplicationTheme {
                ReferenceLogin(register, false, "", name, password, email, adultConfirmed, { name = it }, { password = it }, { email = it }, { adultConfirmed = it }, { register = !register }, {}, gender=gender,onGender={gender=it})
            }
        }
        compose.onNodeWithText("أهلًا بعودتك").assertExists()
        compose.onNodeWithText("الجنس").assertDoesNotExist()
        compose.onNodeWithText("المسؤول يدخل من الشاشة نفسها بحسابه الإداري؛ تظهر لوحة الإدارة بعد الدخول والتحقق الثنائي.").assertDoesNotExist()
        compose.onNodeWithText("البريد الإلكتروني").assertExists()
        compose.onNodeWithText("كلمة المرور").assertExists()
        compose.onNodeWithText("دخول").assertIsNotEnabled()
        screenshot("01-login")
        compose.onNodeWithText("جديد هنا؟ أنشئ حسابًا").performScrollTo().performClick()
        compose.onNodeWithText("Relaxia").assertExists()
        compose.onNodeWithText("البريد الإلكتروني").assertExists()
        compose.onNodeWithText("البريد الإلكتروني (اختياري)").assertDoesNotExist()
        compose.onNodeWithText("تاريخ الميلاد YYYY-MM-DD").assertDoesNotExist()
        compose.onNodeWithText("إنشاء حساب").performScrollTo().assertIsNotEnabled()
        compose.onNode(isToggleable() and SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Checkbox)).performScrollTo().performClick()
        compose.onNodeWithText("إنشاء حساب").assertIsNotEnabled()
        compose.onNodeWithText("الاسم الظاهر").performScrollTo().performTextInput("نور")
        compose.onNodeWithText("كلمة المرور").performScrollTo().performTextInput("Sunrise8")
        compose.onNodeWithContentDescription("إظهار كلمة المرور").performClick()
        compose.onNodeWithContentDescription("إخفاء كلمة المرور").assertExists()
        compose.onNodeWithText("إنشاء حساب").assertIsNotEnabled()
        compose.onNodeWithText("البريد الإلكتروني").performScrollTo().performTextInput("member@example.com")
        compose.onNodeWithText("إنشاء حساب").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("أنثى").performScrollTo().performClick()
        compose.onNodeWithText("إنشاء حساب").performScrollTo().assertIsEnabled()
        screenshot("02-register")
    }

    @Test @Config(qualifiers = "ar-rSA-w320dp-h760dp-port-mdpi")
    fun compactHomeGreetingShowsProfileWithoutBalanceOrDuplicateLiveActions() {
        var opened = 0
        val user = JSONObject().put("display_name", "خلال").put("selected_frame", 0)
        compose.setContent {
            MyApplicationTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    RelaxiaHomeGreeting(user) { opened++ }
                }
            }
        }
        compose.onNodeWithText("خلال").assertIsDisplayed().performClick()
        listOf("الرصيد", "بث مباشر", "غرف صوتية", "ابحث عن حساب، ريلز أو خدمة").forEach {
            compose.onNodeWithText(it).assertDoesNotExist()
        }
        compose.runOnIdle { org.junit.Assert.assertEquals(1, opened) }
    }

    @Test @Config(qualifiers = "ar-rSA-w320dp-h760dp-port-mdpi")
    fun homeBroadcastOpensRealSetupDirectlyAndFitsLargeRtlText() {
        var opens = 0
        var starts = 0
        var openedRoute by mutableStateOf("")
        var audio by mutableStateOf(false)
        var paid by mutableStateOf(false)
        compose.setContent {
            MyApplicationTheme(darkTheme = true) {
                CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(1f, 1.6f),
                    androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl
                ) {
                    if (openedRoute == HomeBroadcastSetupRoute) {
                        renderHostSetup(
                            audio = audio, offline = false, start = { starts++ },
                            onAudioChange = { audio = it }, paid = paid, onPaidChange = { paid = it }
                        )
                    } else {
                        androidx.compose.material3.Scaffold(
                            modifier = Modifier.fillMaxSize(),
                            floatingActionButtonPosition = androidx.compose.material3.FabPosition.Center,
                            floatingActionButton = {
                                HomeStartBroadcastButton {
                                    opens++
                                    openedRoute = HomeBroadcastSetupRoute
                                }
                            },
                            bottomBar = { Spacer(Modifier.fillMaxWidth().height(68.dp)) }
                        ) { padding -> Box(Modifier.fillMaxSize().padding(padding)) }
                    }
                }
            }
        }
        compose.onNodeWithText("ابدأ بث", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("إعداد البث").assertDoesNotExist()
        compose.onNodeWithContentDescription("ابدأ بث").assertIsDisplayed().assertHasClickAction().performClick()
        compose.onNodeWithText("إعداد البث").assertIsDisplayed()
        compose.onNodeWithText("اختر نوع البث").assertDoesNotExist()
        compose.onNodeWithText("بث فيديو").assertIsDisplayed().assertIsSelected()
        compose.onNodeWithText("غرفة صوتية").assertIsDisplayed().performClick()
        compose.onNodeWithText("غرفة صوتية").assertIsSelected()
        compose.onNodeWithText("الميكروفون فقط").assertIsDisplayed()
        compose.onNodeWithText("بث فيديو").performClick()
        compose.onNodeWithText("بث فيديو").assertIsSelected()
        compose.onNodeWithText("معاينة الكاميرا").assertIsDisplayed()
        compose.onNodeWithText("إيقاف المعاينة").assertDoesNotExist()
        compose.onNodeWithText("دخول مدفوع").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("الدخول المدفوع").performScrollTo().assertIsDisplayed()
        compose.onNode(isToggleable()).performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("سعر الدخول من الرصيد").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("حفظ").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("دخول مدفوع: 100 رصيد").performScrollTo().assertIsDisplayed().assertIsSelected()
        compose.runOnIdle {
            org.junit.Assert.assertEquals(1, opens)
            org.junit.Assert.assertEquals(0, starts)
            org.junit.Assert.assertTrue(paid)
        }
        screenshot("23-home-broadcast-320-xl")
    }

    @Test @Config(qualifiers = "ar-rSA-w320dp-h760dp-port-mdpi")
    fun streamDiscoveryRendersEachRoomOnceAndOpensItsRealId() {
        var opened = ""
        val room = JSONObject().put("id", "identity-42").put("title", "غرفة الأصدقاء")
            .put("owner_name", "سمر").put("mode", "audio").put("viewers", 5).put("status","active")
        compose.setContent {
            MyApplicationTheme {
                RelaxiaActiveHomeStreams(listOf(room, JSONObject(room.toString())), false, false,
                    onOpenRoom = { opened = it.getString("id") }, onBrowse = {})
            }
        }
        compose.onAllNodesWithContentDescription("سمر").assertCountEquals(1)
        compose.onNodeWithContentDescription("سمر").performClick()
        compose.runOnIdle { org.junit.Assert.assertEquals("identity-42", opened) }
        screenshot("24-live-home-card-320")
    }

    @Test fun missingAvatarDoesNotExposePlaceholderInitial() {
        compose.setContent { MyApplicationTheme { ReferenceAvatar("Kareem", size = 64) } }
        compose.onNodeWithText("K").assertDoesNotExist()
    }

    @Test fun visitorModerationRemainsAvailableWithoutCompetingWithProfileActions() {
        var blocks = 0
        var reports = 0
        compose.setContent {
            MyApplicationTheme {
                ProfileHero(JSONObject().put("display_name", "اسم تجريبي"), false, {}, {}, {},
                    onBlock = { blocks++ }, onReport = { reports++ })
            }
        }
        compose.onNodeWithText("مراسلة").assertIsDisplayed()
        compose.onNodeWithText("حظر الحساب").assertDoesNotExist()
        compose.onNodeWithContentDescription("خيارات الحساب").performClick()
        compose.onNodeWithText("حظر الحساب").performClick()
        compose.onNodeWithContentDescription("خيارات الحساب").performClick()
        compose.onNodeWithText("الإبلاغ").performClick()
        compose.runOnIdle { org.junit.Assert.assertEquals(listOf(1, 1), listOf(blocks, reports)) }
    }

    @Test @Config(qualifiers = "ar-rSA-w320dp-h760dp-port-mdpi")
    fun roomFiltersWrapAtCompactWidthWithLargeText() {
        var selected by mutableStateOf("all")
        compose.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(1f, 1.3f)
                ) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        LiveLobbyFilters(selected) { selected = it }
                    }
                }
            }
        }
        for (title in listOf("الكل", "صوتية", "فيديو", "مجانية", "مدفوعة")) {
            compose.onNodeWithText(title).assertIsDisplayed()
        }
        compose.onNodeWithText("مدفوعة").performClick().assertIsSelected()
        screenshot("22-room-filters-320-large")
    }

    @Test fun roomOutageGivesOneRetryAndPreventsRepeatedTaps() {
        var retrying by mutableStateOf(false)
        var retries = 0
        compose.setContent {
            MyApplicationTheme {
                LiveLobbyUnavailable("خدمة الصوت والصورة غير مفعّلة على الخادم.", retrying) {
                    retries++
                    retrying = true
                }
            }
        }
        compose.onNodeWithText("البث غير متاح الآن").assertIsDisplayed()
        compose.onNodeWithText("إعادة المحاولة").assertIsEnabled().performClick()
        compose.onNodeWithText("جارٍ الاتصال…").assertIsNotEnabled()
        compose.runOnIdle { org.junit.Assert.assertEquals(1, retries) }
    }

    @Test fun homeOverflowKeepsSecondaryActionsReachable() {
        var support=0;var wallet=0;var saved=0;var refresh=0
        compose.setContent { MyApplicationTheme { Surface { Row { HomeToolbarActions({},{wallet++},{saved++},{refresh++},{support++}) } } } }
        compose.onNodeWithText("المحفظة والرصيد").assertDoesNotExist()
        for(title in listOf("المحفظة والرصيد","المحفوظات","تحديث المحتوى","الدعم والمساعدة")) {
            compose.onNodeWithContentDescription("خيارات التصفح").performClick()
            compose.onNodeWithText(title).performClick()
        }
        org.junit.Assert.assertEquals(listOf(1,1,1,1),listOf(support,wallet,saved,refresh))
        compose.onNodeWithText("المحفظة والرصيد").assertDoesNotExist()
    }

    @Test fun profileActionsRemainAvailableWithServerCounters() {
        var edits = 0
        var frames = 0
        val person = JSONObject().put("id", 42).put("display_name", "حساب اختبار").put("selected_frame", 2).put("identity_verified", false).put("followers_count", 0).put("following_count", 0).put("service_count", 0).put("reel_count", 0)
        compose.setContent { MyApplicationTheme { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Column { ProfileHero(person, true, {}, { edits++ }, { frames++ }) } } } }
        compose.onNodeWithText("تعديل الملف").performClick()
        compose.onNodeWithText("إطاراتي").performClick()
        org.junit.Assert.assertEquals(1, edits)
        org.junit.Assert.assertEquals(1, frames)
        compose.onNodeWithText("بانتظار التوثيق").assertDoesNotExist()
        screenshot("03-profile")
    }
    @Test fun tenDimensionalFramesCanBeSelected() {
        var chosen = 0
        compose.setContent {
            MyApplicationTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    LazyColumn { item { RelaxiaFramePicker(0, "R", "", 10, setOf(0,110)) { chosen = it } } }
                }
            }
        }
        // The new 100-level catalog displays owned frames per tier. Older
        // tests used the deprecated list-only names, not the new compact cards.
        compose.onNodeWithText("Lv.10").assertExists()
        screenshot("04-frames")
        compose.onNodeWithText("Lv.10").performClick()
        org.junit.Assert.assertEquals(110, chosen)
        screenshot("05-frames-selected")
    }


    @Test fun supportChooserOffersBothRequestedChannels() {
        compose.setContent { MyApplicationTheme { SupportFloatingButton() } }
        compose.onNodeWithText("الدعم").performClick()
        compose.onNodeWithText("واتساب").assertExists()
        compose.onNodeWithText("تلجرام").assertExists()
    }

    @Test fun sellerUploadsUsePhonePickerInsteadOfUrlField() {
        compose.setContent { MyApplicationTheme { SellerPublishScreen(com.example.data.api.LayaliApi("https://example.invalid"), accountId=180099, back = {}) } }
        compose.onNodeWithText("إنشاء محتوى").assertExists()
        compose.onNodeWithText("عرض").assertExists()
        compose.onNodeWithText("أضف صورة لمحتواك").performScrollTo().assertExists()
        compose.onNodeWithText("من المعرض").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("الكاميرا").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("رابط صورة HTTPS · اختياري").assertDoesNotExist()
        // The new editor exposes offer fields only after a media choice; the
        // actual details/POST and booking validation are covered by PublicationLayoutTest.
        compose.onNodeWithText("المدة (دقيقة)").assertDoesNotExist()
        compose.onNodeWithText("السعر بالكوينز").assertDoesNotExist()
        compose.onNodeWithTag("publicationSubmit").assertIsNotEnabled()
        screenshot("06-seller-upload")
        compose.onNodeWithText("ريلز").performClick()
        compose.onNodeWithText("إنشاء محتوى").assertExists()
        compose.onNodeWithText("إضافات المحتوى").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("مجاني").assertIsSelected()
        compose.onNodeWithText("أضف الفيديو").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("من المعرض").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("وصف المحتوى").assertDoesNotExist()
        compose.onNodeWithTag("publicationSubmit").assertIsNotEnabled()
        screenshot("07-reel-upload")
    }


    @Test fun walletCardMakesCreditPurchaseVisibleAndDoesNotInventBalance() {
        var bought = 0
        var opened = 0
        compose.setContent { MyApplicationTheme { Column(Modifier.fillMaxSize().padding(20.dp)) { WalletSummary(0L, false, "", { bought++ }, { opened++ }, {}) } } }
        compose.onNodeWithText("رصيدك").assertExists()
        compose.onNodeWithText("0 رصيد").assertExists()
        compose.onNodeWithText("متجر الرصيد").performClick()
        compose.onNodeWithContentDescription("المحفظة").performClick()
        org.junit.Assert.assertEquals(1, bought)
        org.junit.Assert.assertEquals(1, opened)
        screenshot("08-wallet-card")
    }

    @Test fun chatComposerAndBothMessageDirectionsAreReadable() {
        var sent = 0
        val incoming = JSONObject().put("id",1).put("body","أهلًا، متى يناسبك موعد الجلسة؟").put("created_at","2026-11-06T12:00:00Z")
        val outgoing = JSONObject().put("id",2).put("body","أهلًا بك، يناسبني المساء. سأرسل لك التفاصيل هنا.").put("created_at","2026-11-06T12:01:00Z")
        compose.setContent { MyApplicationTheme {
            var draft by remember { mutableStateOf("") }
            Column(Modifier.fillMaxSize()) {
                ChatHeader("حساب الاختبار", {}, {}, {}, true)
                Column(Modifier.weight(1f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) { ChatBubble(incoming, false, {}, {}); ChatBubble(outgoing, true, {}, {}) }
                ChatComposer(draft, { draft = it }, false, {}, {}) { sent++; draft = "" }
            }
        } }
        compose.onNodeWithContentDescription("إرسال الرسالة").assertDoesNotExist()
        compose.onNodeWithContentDescription("تسجيل رسالة صوتية").assertExists()
        compose.onNode(hasSetTextAction()).performTextInput("رسالة جديدة")
        compose.onNodeWithContentDescription("إرسال الرسالة").performClick()
        org.junit.Assert.assertEquals(1, sent)
        compose.onNodeWithContentDescription("إرسال صورة").assertExists()
        compose.onNodeWithContentDescription("تسجيل رسالة صوتية").assertExists()
        compose.onNodeWithContentDescription("خيارات الخصوصية").assertExists()
        compose.onNodeWithContentDescription("اتصال فيديو").assertExists()
        screenshot("09-chat-layout")
    }

    @Test fun conversationRowsKeepNamePreviewAndOpenActionClear() {
        var opened = false
        val person = JSONObject().put("id", 10).put("display_name", "حساب الاختبار").put("last_message", "شكرًا، وصلني الموعد والتفاصيل.").put("created_at", "2026-11-06T12:00:00Z")
        compose.setContent { MyApplicationTheme { Column(Modifier.fillMaxSize().padding(20.dp)) { ConversationTile(person) { opened = true } } } }
        compose.onNodeWithText("حساب الاختبار").assertExists()
        compose.onNodeWithText("شكرًا، وصلني الموعد والتفاصيل.").performClick()
        org.junit.Assert.assertTrue(opened)
        screenshot("10-conversation-row")
    }

    @Test fun callCaptureIsRestrictedToTheApplicationServer() {
        org.junit.Assert.assertTrue(trustedCallOrigin("https://165-227-128-113.sslip.io", "https://165-227-128-113.sslip.io"))
        org.junit.Assert.assertFalse(trustedCallOrigin("http://165-227-128-113.sslip.io", "https://165-227-128-113.sslip.io"))
        org.junit.Assert.assertFalse(trustedCallOrigin("https://evil.example", "https://165-227-128-113.sslip.io"))
        org.junit.Assert.assertFalse(trustedCallOrigin("https://165-227-128-113.sslip.io:444", "https://165-227-128-113.sslip.io"))
    }

    @Test fun chatStatusIconsReflectPendingServerAndRecipientStates() {
        compose.setContent { MyApplicationTheme { Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background) { Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            ChatBubble(JSONObject().put("id",1).put("body","بانتظار الشبكة").put("pending",true),true,{}, {})
            ChatBubble(JSONObject().put("id",2).put("body","أُرسلت إلى الخادم"),true,{}, {})
            ChatBubble(JSONObject().put("id",3).put("body","وصلت إلى جهاز المستلم").put("delivered_at","2026-11-06T12:00:00Z"),true,{}, {})
        } } } }
        compose.onNodeWithContentDescription("بانتظار الإرسال").assertExists()
        compose.onNodeWithContentDescription("تم إرسال الرسالة").assertExists()
        compose.onNodeWithContentDescription("وصلت إلى جهاز المستلم").assertExists()
        screenshot("11-message-delivery-states")
    }

    @Test fun coinPackageShowsCoinsAndActualBonusWithoutDollarConversion() {
        var chosen=0
        compose.setContent { MyApplicationTheme { Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background) { Column(Modifier.padding(22.dp)) { CoinPackage(2500,100,"25.00",true,null){chosen++} } } } }
        screenshot("12-coin-package")
        compose.onNodeWithText(java.text.NumberFormat.getIntegerInstance(java.util.Locale.US).format(2500)+" كوين").assertExists()
        compose.onNodeWithText("+100 نقطة").assertExists()
        compose.onNodeWithText("25.00",substring=true).assertDoesNotExist()
        compose.onNodeWithTag("pack_2500").assertIsSelected()
        compose.runOnIdle { org.junit.Assert.assertEquals(0,chosen) }
        compose.onNodeWithText("اختيار الباقة").performClick()
        compose.runOnIdle { org.junit.Assert.assertEquals(1,chosen) }
        screenshot("12-coin-package")
    }
    @Test fun chatReferenceLight() { referenceChat(false, "13-chat-reference-light") }
    @Test fun chatReferenceDark() { referenceChat(true, "14-chat-reference-dark") }
    private fun referenceChat(dark: Boolean, file: String) {
        var audio=0; var video=0
        compose.setContent { MyApplicationTheme(darkTheme=dark) {
            Surface(Modifier.fillMaxSize(),color=conversationColors().background) {
                Column {
                    ChatHeader("نور", {}, {audio++}, {}, true, publicId="12345", video={video++}, verified=true)
                    Column(Modifier.weight(1f).padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        ChatDayLabel("اليوم")
                        ChatBubble(JSONObject().put("body","مرحبًا 👋").put("created_at","2026-11-06T11:20:00Z"),false,{}, {}, peerName="نور")
                        ChatBubble(JSONObject().put("body","أهلًا نور 🌹").put("created_at","2026-11-06T11:22:00Z").put("delivered_at","2026-11-06T11:22:01Z"),true,{}, {})
                        ChatBubble(JSONObject().put("body","كيف حالك اليوم؟").put("created_at","2026-11-06T11:24:00Z"),false,{}, {}, peerName="نور")
                        ChatBubble(JSONObject().put("body","بخير، هل أنت متاحة الآن؟").put("created_at","2026-11-06T11:25:00Z"),true,{}, {})
                        ChatBubble(JSONObject().put("call_id","test-fixture").put("call_status","missed").put("call_mode","audio").put("created_at","2026-11-06T11:29:00Z"),true,{}, {})
                    }
                    ChatComposer("", {}, false, {}, {}, {})
                }
            }
        } }
        compose.onNodeWithContentDescription("بدء اتصال").performClick()
        compose.onNodeWithContentDescription("اتصال فيديو").performClick()
        org.junit.Assert.assertEquals(1,audio);org.junit.Assert.assertEquals(1,video)
        compose.onNodeWithContentDescription("حساب معتمد").assertExists()
        compose.onNodeWithText("لم يتم الرد").assertExists()
        compose.onNodeWithText("متصلة الآن").assertDoesNotExist()
        screenshot(file)
    }

    @Test fun publicInviteIdsAreExplicitAndNeverUseHandles(){
        org.junit.Assert.assertEquals(listOf("public:12345","public:23456"),publicInviteIdentifiers("12345، ٢٣٤٥٦,12345"))
        org.junit.Assert.assertTrue(runCatching { publicInviteIdentifiers("@test_handle") }.isFailure)
        org.junit.Assert.assertTrue(runCatching { publicInviteIdentifiers("1234") }.isFailure)
        org.junit.Assert.assertTrue(runCatching { publicInviteIdentifiers("01234") }.isFailure)
    }

    @Test fun compactChatHeaderKeepsAllDirectActionsVisibleAt320dp(){
        var audio=0;var video=0;var back=0;var options=0
        org.junit.Assert.assertTrue(compactChatHeader(320f,1f))
        org.junit.Assert.assertTrue(compactChatHeader(430f,1.4f))
        org.junit.Assert.assertFalse(compactChatHeader(430f,1f))
        compose.setContent{MyApplicationTheme(darkTheme=true){
            val deviceDensity=androidx.compose.ui.platform.LocalDensity.current
            CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(deviceDensity.density,1.4f)){
                Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
                    Box(Modifier.fillMaxSize(),contentAlignment=androidx.compose.ui.Alignment.TopEnd){
                    Column(Modifier.width(320.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        ChatHeader("member_0123456789abcdef", {back++}, {audio++}, {}, true,
                            publicId="12345",video={video++},block={options++},frame=110)
                        ChatBubble(JSONObject().put("body","رسالة اختبار مرئية"),false,{}, {},peerName="حساب اختباري",peerFrame=110)
                    }
                    }
                }
            }
        }}
        compose.onNodeWithText("ID: 12345").assertIsDisplayed()
        compose.onNodeWithText("member_0123456789abcdef",substring=true).assertDoesNotExist()
        compose.onNodeWithContentDescription("رجوع").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("خيارات الخصوصية").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("اتصال فيديو").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("بدء اتصال").assertIsDisplayed().performClick()
        compose.runOnIdle{
            org.junit.Assert.assertEquals(1,audio);org.junit.Assert.assertEquals(1,video)
            org.junit.Assert.assertEquals(1,back);org.junit.Assert.assertEquals(1,options)
        }
        screenshot("25-native-compact-chat-320")
    }

    @Test fun sharedNativeStatusAndButtonUseActualStateAndAccessibleContrast(){
        var retried=0;var primary=0
        compose.setContent{MyApplicationTheme(darkTheme=true){
            val scheme=MaterialTheme.colorScheme
            SideEffect{
                fun ratio(a:androidx.compose.ui.graphics.Color,b:androidx.compose.ui.graphics.Color):Float{
                    val x=a.luminance();val y=b.luminance()
                    return (maxOf(x,y)+.05f)/(minOf(x,y)+.05f)
                }
                org.junit.Assert.assertTrue(ratio(scheme.primary,scheme.onPrimary)>=4.5f)
                org.junit.Assert.assertTrue(ratio(scheme.errorContainer,scheme.onErrorContainer)>=4.5f)
                org.junit.Assert.assertTrue(ratio(scheme.surface,scheme.onSurface)>=4.5f)
            }
            Column(Modifier.width(320.dp).padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                ReferenceStatusBanner("تعذّر الاتصال",error=true,actionLabel="إعادة المحاولة",onAction={retried++})
                ReferencePrimary("غير متاح",false){primary++}
                ReferencePrimary("متابعة",true){primary++}
            }
        }}
        compose.onNodeWithText("إعادة المحاولة").performClick()
        compose.onNodeWithText("غير متاح").assertIsNotEnabled()
        compose.onNodeWithText("متابعة").assertIsEnabled().performClick()
        compose.runOnIdle{org.junit.Assert.assertEquals(1,retried);org.junit.Assert.assertEquals(1,primary)}
        screenshot("26-native-shared-status-and-actions")
    }

    @Test fun readReceiptUsesDistinctServerReadState() {
        compose.setContent { MyApplicationTheme { Surface { ChatBubble(JSONObject().put("id",1).put("body","قُرئت").put("read_at","2026-11-06T12:00:00Z").put("delivered_at","2026-11-06T12:00:00Z"),true,{}, {}) } } }
        compose.onNodeWithContentDescription("قرأها المستلم").assertExists()
    }
    @Test fun recordingPauseHasRealStateLabel() {
        compose.setContent { MyApplicationTheme { Surface { RecordingIndicator(12,.4f,listOf(.1f,.3f,.6f,.2f),true) } } }
        compose.onNodeWithContentDescription("التسجيل متوقف مؤقتًا").assertExists()
        compose.onNodeWithText("0:12").assertExists()
    }

    @Test fun lockedMediaOffersExplicitPurchaseWithoutExposingAttachment() {
        var requested=false
        compose.setContent { MyApplicationTheme { Surface { ChatBubble(JSONObject().put("id",1).put("body","").put("media_locked",true).put("media_price_cents",100).put("attachment_mime","image/jpeg"),false,{}, {},unlock={requested=true}) } } }
        compose.onNodeWithText("فتح مقابل 100 رصيد").performClick()
        org.junit.Assert.assertTrue(requested)
        compose.onNodeWithContentDescription("صورة في المحادثة").assertDoesNotExist()
    }

    @Test fun liveCardShowsRealMetadataAndEntryAction(){
        var opened=false
        val room = JSONObject().put("owner_name", "حساب الاختبار").put("title", "جلسة مباشرة")
            .put("mode", "audio").put("viewers", 12).put("private", true).put("price_cents", 100)
        compose.setContent { MyApplicationTheme {
            Surface(Modifier.width(320.dp)) { Column(Modifier.padding(16.dp)) {
                LiveBroadcastCard(room) { opened=true }
            } }
        } }
        compose.onNodeWithText("جلسة مباشرة").performClick()
        org.junit.Assert.assertTrue(opened)
        compose.onNodeWithText("حساب الاختبار").assertExists()
        compose.onNodeWithText("غرفة صوتية · 12 مشاهد").assertExists()
        compose.onNodeWithText("100 كوينز").assertExists()
        screenshot("15-live-card-small-screen")
    }


    @Test @Config(qualifiers="ar-rSA-w320dp-h760dp-port-mdpi")
    fun emailLoginHasNoDisplayNameOrHandleField() {
        var submitted=false
        compose.setContent {
            var email by remember{mutableStateOf("")};var password by remember{mutableStateOf("")}
            MyApplicationTheme {ReferenceLogin(false,false,"","ignored-name",password,email,true,{}, {password=it},{email=it},{},{},{submitted=true})}
        }
        compose.onNodeWithText("الاسم الظاهر").assertDoesNotExist()
        compose.onNodeWithText("دخول").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("البريد الإلكتروني").performScrollTo().performTextInput("member@example.com")
        compose.onNodeWithText("كلمة المرور").performScrollTo().performTextInput("AccountPass!875")
        compose.onNodeWithText("دخول").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle{org.junit.Assert.assertTrue(submitted)}
        screenshot("16-petroleum-email-login-320")
    }

    @Test fun coinPackageIsLegibleInLightAndDarkMode() {
        var dark by mutableStateOf(false)
        compose.setContent {
            MyApplicationTheme(darkTheme = dark) {
                Surface(Modifier.width(138.dp)) {
                    CoinPackage(coins = 1000, bonus = 150, dollars = "10.00", selected = true, badge = "أكبر مكافأة") {}
                }
            }
        }
        compose.onNodeWithText("1,000 كوين").assertExists()
        compose.onNodeWithText("USD 10.00").assertDoesNotExist()
        screenshot("18-coin-package-light")
        compose.runOnIdle { dark = true }
        compose.onNodeWithText("1,000 كوين").assertExists()
        compose.onNodeWithText("USD 10.00").assertDoesNotExist()
        screenshot("19-coin-package-dark")
    }

    @Test fun bothThemesUseTheRequestedRoyalBluePalette() {
        var dark by mutableStateOf(false)
        var observed: androidx.compose.material3.ColorScheme? = null
        compose.setContent {
            MyApplicationTheme(darkTheme = dark) {
                val colors = MaterialTheme.colorScheme
                SideEffect { observed = colors }
                Surface { androidx.compose.material3.Text("Relaxia") }
            }
        }
        fun checkPalette(background: Long, accent: Long) {
            val colors = requireNotNull(observed)
            org.junit.Assert.assertEquals(androidx.compose.ui.graphics.Color(background), colors.background)
            org.junit.Assert.assertEquals(androidx.compose.ui.graphics.Color(accent), colors.primary)
            val textPairs = listOf(
                colors.onBackground to colors.background, colors.onPrimary to colors.primary,
                colors.onSurface to colors.surface, colors.onSurfaceVariant to colors.surfaceVariant,
                colors.onPrimaryContainer to colors.primaryContainer
            )
            textPairs.forEach { (fg, bg) ->
                val a = fg.luminance()
                val b = bg.luminance()
                val contrast = (maxOf(a, b) + .05f) / (minOf(a, b) + .05f)
                org.junit.Assert.assertTrue("Text contrast is $contrast:1", contrast >= 4.5f)
            }
        }
        compose.runOnIdle { checkPalette(0xFFF2F5FC, 0xFF244DB3); dark = true }
        compose.runOnIdle { checkPalette(0xFF0B1528, 0xFFADC1FF) }
    }

    @Test fun profileDisplaysPublicNumberAndIndependentHandle() {
        val user=JSONObject().put("id",2).put("public_id","58321").put("display_name","اسم ظاهر").put("username","independent_handle")
        var dark by mutableStateOf(false)
        compose.setContent{MyApplicationTheme(darkTheme=dark) {Surface(Modifier.fillMaxSize(), color=MaterialTheme.colorScheme.background) {Column {ProfileHero(user,true,{},{},{})}}}}
        compose.onNodeWithText("@independent_handle").assertDoesNotExist()
        compose.onNodeWithText("ID: 58321").assertExists()
        compose.onNodeWithText("ID: 2").assertDoesNotExist()
        screenshot("17-petroleum-profile-identity")
        compose.runOnIdle { dark = true }
        compose.waitForIdle()
        screenshot("18-profile-dark")
    }
    @Test fun purchaseSubmissionShowsPendingStateWithoutCountdown() {
        compose.setContent { MyApplicationTheme { PurchaseStatusCard("test-order",100,"pending") } }
        compose.onNodeWithText("تم تقديم الطلب، انتظر قليلًا").assertExists()
        compose.onNodeWithText("مدة صلاحية طلب الشراء").assertDoesNotExist()
        screenshot("19-purchase-submitted")
    }
    @Test fun newFramePickerDoesNotOfferUnearnedFrames() {
        var chosen=-1
        compose.setContent { MyApplicationTheme { LazyColumn { item { RelaxiaFramePicker(0,"نور",""){chosen=it} } } } }
        compose.onNodeWithText("مقفل · مستوى 10").assertExists().performClick()
        org.junit.Assert.assertEquals(-1,chosen)
    }

    @Test fun retiredFramesAreNotOfferedEvenWhenServerReturnsOwnership() {
        compose.setContent { MyApplicationTheme { LazyColumn { item {
            RelaxiaFramePicker(5,"نور","",1,(0..100).toSet()) {}
        } } } }
        compose.onNodeWithText("Lv.100").performScrollTo().assertExists()
        compose.onNodeWithText("إطاراتك السابقة").assertDoesNotExist()
        for (id in 1..100) org.junit.Assert.assertFalse(isMilestoneFrame(id))
    }

    @Test fun allMilestoneOpeningsHaveConsistentPortraitAlignment() {
        compose.mainClock.autoAdvance = false
        compose.setContent { MyApplicationTheme { Surface(color=MaterialTheme.colorScheme.background) {
            Column {
                (0..9).chunked(2).forEach { pair -> Row {
                    pair.forEach { index -> Column(horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally) {
                        MilestoneAvatar("ن",110+index*10,128,"")
                        androidx.compose.material3.Text("Lv.${(index+1)*10}")
                    } }
                } }
            }
        } } }
        compose.mainClock.advanceTimeBy(100)
        screenshot("20-all-frame-alignment")
    }

    @Test @Config(qualifiers = "ar-rSA-w360dp-h760dp-port-mdpi")
    fun outageDoesNotHideTheRtlActionsAndRetryDoesNotStartBroadcast() {
        var retries = 0
        var starts = 0
        compose.setContent {
            MyApplicationTheme(darkTheme = true) {
                CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(1f, 1.3f)
                ) {
                    renderHostSetup(audio = true, offline = true, retry = { retries++ }, start = { starts++ })
                }
            }
        }

        compose.onNodeWithText("إعداد البث").assertIsDisplayed()
        compose.onNodeWithText("الميكروفون فقط").assertIsDisplayed()
        compose.onNodeWithText("تعذّر الاتصال بخدمة الصوت والصورة. حاول بعد قليل.").assertIsDisplayed()
        compose.onNodeWithText("إعادة التحقق").performScrollTo().performClick()
        compose.onNodeWithText("بدء الغرفة الصوتية").assertIsDisplayed().assertIsNotEnabled()
        listOf("دخول مدفوع", "للمدعوين فقط", "خيارات متقدمة").forEach {
            compose.onNodeWithText(it).performScrollTo().assertIsDisplayed().assertHasClickAction()
        }
        compose.onNodeWithText("خيارات متقدمة").performClick()
        compose.onNodeWithText("إعدادات البث المتقدمة").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("المقاعد شاملة المضيف").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("9").performScrollTo().assertIsDisplayed().assertIsSelected()
        compose.onNodeWithText("هدف الهدايا (0 دون هدف)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("بدء الغرفة الصوتية").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("تم").performScrollTo().performClick()
        compose.onNodeWithText("إعدادات البث المتقدمة").assertDoesNotExist()
        compose.runOnIdle {
            org.junit.Assert.assertEquals(1, retries)
            org.junit.Assert.assertEquals(0, starts)
        }
    }

    @Test @Config(qualifiers = "ar-rSA-w360dp-h760dp-port-mdpi")
    fun selectingVideoShowsAnExplicitPreviewActionWithoutStarting() {
        var starts = 0
        compose.setContent {
            MyApplicationTheme { renderHostSetup(audio = false, offline = false, start = { starts++ }) }
        }
        compose.onNodeWithText("بث فيديو").assertIsSelected()
        compose.onNodeWithText("معاينة الكاميرا").assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithText("إيقاف المعاينة").assertDoesNotExist()
        compose.runOnIdle { org.junit.Assert.assertEquals(0, starts) }
    }

    @androidx.compose.runtime.Composable
    private fun renderHostSetup(
        audio: Boolean, offline: Boolean, retry: (() -> Unit)? = null, start: () -> Unit,
        onAudioChange: (Boolean) -> Unit = {}, paid: Boolean = false, onPaidChange: (Boolean) -> Unit = {}
    ) {
        LiveHostSetupScreen(
            onClose = {}, audioOnly = audio, onAudioOnlyChange = onAudioChange, title = "", onTitleChange = {},
            privateLive = paid, onPrivateLiveChange = onPaidChange, price = "100", onPriceChange = {},
            inviteOnly = false, onInviteOnlyChange = {}, invites = "", onInvitesChange = {},
            speakers = if (audio) "9" else "1", onSpeakersChange = {}, limit = "25",
            onLimitChange = {}, minimum = "30", onMinimumChange = {}, gifts = true, onGiftsChange = {},
            giftGoal = "0", onGiftGoalChange = {}, maximumLimit = 25, busy = offline,
            error = if (offline) "تعذّر الاتصال بخدمة الصوت والصورة. حاول بعد قليل." else "",
            retryReadiness = retry, onStartStream = start
        )
    }
}
