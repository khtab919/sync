package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.ui.theme.MyApplicationTheme

/**
 * Debug tooling fixture only. All identities, counts, comments and gift prices below
 * are fabricated for layout inspection, never connected to a real account/service.
 */
private val sampleHost = NativeStageIdentity(null, "مضيف تجريبي", level = 20, selectedFrame = 120)
private val sampleGuest = NativeStageIdentity(null, "ضيف تجريبي", level = 35)
private val sampleComments = listOf(
    NativeStageComment("demo-1", NativeStageIdentity(null, "زائر تجريبي"), "مساء الخير 👋"),
    NativeStageComment("demo-2", sampleGuest, "أهلًا بكم في المعاينة"),
    NativeStageComment("demo-3", sampleHost, "الطبقات مرئية، لا يتم إرسال أي شيء")
)
private val sampleSeats = listOf(NativeStageSeat(0, sampleHost, host = true, speaking = true),
    NativeStageSeat(1, sampleGuest, microphoneMuted = true)) +
    (2..8).map { NativeStageSeat(it, null, locked = it == 8) }

@Composable internal fun DebugStageFixture(mode: NativeStageMode, gifts: Boolean = false, onExit: () -> Unit = {}) {
    var draft by remember { mutableStateOf("") }
    var following by remember { mutableStateOf(false) }
    var comments by remember { mutableStateOf(true) }
    var showGifts by remember { mutableStateOf(gifts) }
    var picked by remember { mutableStateOf<String?>(null) }
    val state = NativeStageUiState(mode, sampleHost, "غرفة تصميم", NativeStageLink.Active, viewerCount = 127,
        following = following, comments = sampleComments, seats = if (mode == NativeStageMode.Voice) sampleSeats else emptyList(),
        battle = if (mode == NativeStageMode.Battle) NativeStageBattle(sampleGuest, 1250, 950, 87) else null,
        draft = draft, commentsVisible = comments, previewOnly = true,
        microphoneMuted = if (mode == NativeStageMode.Voice) false else null,
        musicPlaying = if (mode == NativeStageMode.Voice) false else null,
        giftTray = if (showGifts) NativeStageGiftTrayState(
            listOf(NativeStageGift("demo-a","هدية اختبار أ",5,available=true),
                NativeStageGift("demo-b","هدية اختبار ب",25,available=true),
                NativeStageGift("demo-c","هدية اختبار ج",100,available=true)), picked, balanceCoins = null, source = NativeGiftCatalogSource.SyntheticFixture
        ) else null)
    NativeStagePrototype(state, NativeStageActions(
        onExit = onExit, onViewers = {}, onFollow = { following = !following }, onDraft = { draft = it.take(500) },
        onSend = { draft = "" }, onToggleComments = { comments = !comments }, onShare = {},
        onMore = {}, onGifts = { showGifts = true }, onDismissGifts = { showGifts = false },
        onGiftSelection = { picked = it }, onReviewGift = {}, onMicrophone = {}, onMusic = {}, onSeat = {}
    )) { slot, bounds ->
        Box(bounds.background(Brush.verticalGradient(listOf(Color(0xFF445876), Color(0xFF142138), Color(0xFF0B1424)))),
            contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.PersonOutline, null, Modifier.size(80.dp), tint = Color(0xFFDCE8FF))
                Text(if (slot == NativeStageFeed.Host) "موضع فيديو المضيف" else "موضع فيديو الطرف الآخر",
                    color = Color(0xFFDCE8FF))
            }
        }
    }
}
@Preview(name="Relaxia design - video", widthDp=360, heightDp=800, showBackground=true, locale="ar")
@Composable private fun VideoDesignPreview() { MyApplicationTheme(darkTheme = true) { DebugStageFixture(NativeStageMode.Video) } }
@Preview(name="Relaxia design - voice", widthDp=360, heightDp=800, showBackground=true, locale="ar")
@Composable private fun VoiceDesignPreview() { MyApplicationTheme(darkTheme = true) { DebugStageFixture(NativeStageMode.Voice) } }
@Preview(name="Relaxia design - battle", widthDp=360, heightDp=800, showBackground=true, locale="ar")
@Composable private fun BattleDesignPreview() { MyApplicationTheme(darkTheme = true) { DebugStageFixture(NativeStageMode.Battle) } }
@Preview(name="Relaxia design - gift tray", widthDp=360, heightDp=800, showBackground=true, locale="ar")
@Composable private fun GiftDesignPreview() { MyApplicationTheme(darkTheme = true) { DebugStageFixture(NativeStageMode.Video, gifts=true) } }
