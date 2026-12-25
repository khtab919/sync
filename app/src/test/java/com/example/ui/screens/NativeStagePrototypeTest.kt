package com.example.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSA-w320dp-h760dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeStagePrototypeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val fixture = NativeStageIdentity(null, "مضيف تجريبي")

    @Test fun unknownBattleStatsDoNotInventPoints() {
        assertNull(nativeBattleRatio(null, 1))
        assertNull(nativeBattleRatio(0, 0))
        assertNull(nativeBattleRatio(-1, 10))
        assertEquals(.5f, nativeBattleRatio(Long.MAX_VALUE, Long.MAX_VALUE) ?: -1f, .001f)
        assertEquals("—", nativeStageClock(null))
        assertEquals("1:05", nativeStageClock(65))
    }

    @Test fun videoPreviewHasExplicitMarkerAndNoUnprovidedCapabilities() {
        var closes = 0
        compose.setContent {
            MyApplicationTheme(darkTheme=true) {
                NativeStagePrototype(NativeStageUiState(NativeStageMode.Video, fixture, "معاينة",
                    NativeStageLink.Connecting, viewerCount = null, previewOnly = true),
                    NativeStageActions(onExit = { closes++ })) { _, bounds -> Box(bounds) }
            }
        }
        compose.onNodeWithText("معاينة · ليست بثًا").assertIsDisplayed()
        compose.onNodeWithContentDescription("المشاهدون —", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("فتح الهدايا").assertDoesNotExist()
        compose.onNodeWithContentDescription("كتم الميكروفون").assertDoesNotExist()
        compose.onNodeWithContentDescription("مغادرة الغرفة").performClick()
        compose.runOnIdle { assertEquals(1, closes) }
    }

    @Test fun giftReviewOnlyAndSelectionDoNotInventWalletBalance() {
        var reviewId = ""
        val tray = NativeStageGiftTrayState(
            listOf(NativeStageGift("example", "هدية تجريبية", 5, available = true)), "example",source=NativeGiftCatalogSource.SyntheticFixture)
        compose.setContent {
            MyApplicationTheme(darkTheme = true) {
                NativeStagePrototype(NativeStageUiState(NativeStageMode.Video, fixture, "معاينة",
                    NativeStageLink.Active, viewerCount = null, previewOnly = true, giftTray = tray),
                    NativeStageActions(onExit = {}, onDismissGifts = {}, onReviewGift = { reviewId = it })) { _, bounds -> Box(bounds) }
            }
        }
        compose.onNodeWithText("معاينة محلية · قيم افتراضية").assertIsDisplayed()
        compose.onNodeWithContentDescription("شبكة الهدايا: 4 أعمدة").assertExists()
        compose.onNodeWithContentDescription("إرسال تجريبي هدية تجريبية").performClick()
        compose.runOnIdle { assertEquals("example", reviewId) }
    }

    @Test fun chatComboDedupAndBoundary(){
        val sender=NativeStageIdentity(10,"مرسل",selectedFrame=120)
        val a=NativeStageGiftAnnouncement("10",sender,11,"gift_heart","قلب",1,1000)
        val b=a.copy(eventId="11",quantity=2,createdAtMs=3000)
        val fake=b.copy(eventId="demo",synthetic=true)
        val grouped=nativeStageChatRows(emptyList(),listOf(a,b,b,fake),false)
        assertEquals(1,grouped.size)
        val gift=grouped.single() as NativeStageChatRow.Gift
        assertEquals("gift:10",gift.key);assertEquals(3L,gift.count)
        val separated=nativeStageChatRows(listOf(NativeStageComment("c",sender,"سلام",2000)),listOf(a,b),false)
        assertEquals(3,separated.size)
        assertEquals(emptyList<NativeStageChatRow>(),nativeStageChatRows(emptyList(),listOf(a),true))
    }
    @Test fun syntheticCannotEnterServerCatalogAndOfflineCannotReview(){
        val fixtureTray=NativeStageGiftTrayState(listOf(NativeStageGift("demo","قلب",3,available=true)),"demo",source=NativeGiftCatalogSource.SyntheticFixture)
        assertTrue(nativeVisibleGifts(fixtureTray,false).isEmpty())
        assertNull(nativeReviewedGift(fixtureTray,true,NativeStageLink.Offline,true))
        assertNull(nativeReviewedGift(fixtureTray,true,NativeStageLink.Active,false))
        assertNull(nativeReviewedGift(fixtureTray.copy(pending=true),true,NativeStageLink.Active,true))
        assertFalse(nativeSafeGiftArt("file:///private"))
        assertTrue(nativeSafeGiftArt("https://example.invalid/static/gift.webp"))
    }
    @Test fun emptyAndUnsupportedArtworkAreExplicit(){
        val tray=NativeStageGiftTrayState(emptyList(),"missing")
        compose.setContent{MyApplicationTheme(darkTheme=true){
            NativeStageGiftSheet(tray,false,NativeStageLink.Offline,NativeStageActions(onExit={}),sheetHeight=420.dp)
        }}
        compose.onNodeWithText("لا توجد هدايا متاحة").assertIsDisplayed()
        compose.onNodeWithText("مراجعة الإرسال").assertDoesNotExist()
    }
    @Test fun selectedOnlyAndUnsupportedPosterDoNotDebitReadOnly(){
        val tray=NativeStageGiftTrayState(listOf(
            NativeStageGift("gift_heart","قلب",5,"file:///bad",available=true),
            NativeStageGift("gift_star","نجمة",7,available=true)),"gift_heart")
        compose.setContent{MyApplicationTheme(darkTheme=true){
            NativeStageGiftSheet(tray,false,NativeStageLink.Active,NativeStageActions(onExit={},onGiftSelection={}),sheetHeight=420.dp)
        }}
        compose.onNodeWithContentDescription("مراجعة إرسال قلب",useUnmergedTree=true).assertExists()
        compose.onNodeWithContentDescription("مراجعة إرسال نجمة",useUnmergedTree=true).assertDoesNotExist()
        compose.onNodeWithText("غير متاح").assertIsDisplayed()
        compose.onNodeWithContentDescription("صورة غير متاحة: قلب",useUnmergedTree=true).assertExists()
    }
    @Test fun hostCancelKeepsRoomConfirmCallsExactlyOnce(){
        var ended=0;var exited=0
        compose.setContent{MyApplicationTheme(darkTheme=true){
            NativeStagePrototype(NativeStageUiState(NativeStageMode.Video,fixture,"الغرفة",NativeStageLink.Active,null,
                hostMayEnd=true),NativeStageActions(onExit={exited++},onConfirmEnd={ended++})){_,bounds->Box(bounds)}
        }}
        compose.onNodeWithContentDescription("إنهاء البث").performClick()
        compose.onNodeWithText("إلغاء").performClick()
        compose.runOnIdle{assertEquals(0,ended);assertEquals(0,exited)}
        compose.onNodeWithContentDescription("إنهاء البث").performClick()
        compose.onNodeWithText("تأكيد الإنهاء").performClick()
        compose.onNodeWithText("تأكيد الإنهاء").assertIsNotEnabled()
        compose.runOnIdle{assertEquals(1,ended);assertEquals(0,exited)}
    }
}
