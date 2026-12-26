package com.example.media

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w320dp-h760dp-port-mdpi")
class RoomAudioLibraryUiTest{
    @get:Rule val compose=createComposeRule()
    @Test fun searchableTrackSelectionRequiresExplicitPerTrackRights(){
        val song=AudioLibraryTrack(Uri.parse("content://media/external_primary/audio/media/1"),
            "Synthetic tone","Synthetic artist","Synthetic album",65000L,4096L)
        var chosen:AudioLibraryTrack?=null
        var term=""
        compose.setContent{
            var query by remember{mutableStateOf("")}
            val density=LocalDensity.current
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl,LocalDensity provides Density(density.density,1.6f)){
                RoomAudioLibraryTheme{Box(Modifier.size(320.dp,720.dp)){
                    RoomAudioLibraryContent(AudioLibraryState.Results(AudioLibraryPage(listOf(song),false)),query,
                        onSearch={term=it;query=it},onAllow={},onSaf={},onRetry={},onSelect={chosen=it},onDismiss={})
                }}
            }
        }
        compose.onNodeWithText("مكتبة الموسيقى").assertIsDisplayed()
        compose.onNodeWithText("ابحث بالاسم أو الفنان أو الألبوم").performTextInput("Synthetic")
        compose.runOnIdle{assertEquals("Synthetic",term);assertNull(chosen)}
        compose.onNodeWithText("Synthetic tone").performClick()
        compose.onNodeWithText("اختيار المقطع").assertIsNotEnabled()
        compose.onNodeWithText("أؤكد أن لدي حق بث هذا المقطع").performClick()
        compose.onNodeWithText("اختيار المقطع").assertIsEnabled().performClick()
        compose.runOnIdle{assertEquals(song,chosen)}
    }
    @Test fun negotiatedDirectLibrarySelectsTrackWithoutDuplicateRightsPromptOrPlayback(){
        val song=AudioLibraryTrack(Uri.parse("content://media/external_primary/audio/media/2"),
            "Synthetic direct tone",null,null,5000L,4096L)
        var chosen:AudioLibraryTrack?=null
        compose.setContent{
            val density=LocalDensity.current
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl,LocalDensity provides Density(density.density,1.6f)){
                RoomAudioLibraryTheme{Box(Modifier.size(320.dp,720.dp)){
                    RoomAudioLibraryContent(AudioLibraryState.Results(AudioLibraryPage(listOf(song),false)),"",
                        onSearch={},onAllow={},onSaf={},onRetry={},onSelect={chosen=it},onDismiss={},confirmRightsOnSelection=false)
                }}
            }
        }
        compose.runOnIdle{assertNull(chosen)}
        compose.onNodeWithText("Synthetic direct tone").performClick()
        compose.runOnIdle{assertNull(chosen)}
        compose.onNodeWithText("أؤكد أن لدي حق بث هذا المقطع").assertDoesNotExist()
        compose.onNodeWithText("بعد اختيار المقطع، أكّد حق بثه ثم اضغط تشغيل في الغرفة.").assertIsDisplayed()
        compose.onNodeWithText("اختيار المقطع").assertIsEnabled().performClick()
        compose.runOnIdle{assertEquals(song,chosen)}
        compose.onNodeWithText("تشغيل",substring=false).assertDoesNotExist()
    }
    @Test fun deniedPermissionOffersFallbackWithoutAutomaticRequest(){
        var allow=0;var saf=0
        compose.setContent{
            RoomAudioLibraryTheme{RoomAudioLibraryContent(AudioLibraryState.PermissionNeeded(true,false),"",{},
                onAllow={allow++},onSaf={saf++},onRetry={},onSelect={},onDismiss={})}
        }
        compose.runOnIdle{assertEquals(0,allow)}
        compose.onNodeWithText("اختيار ملف آخر من الهاتف").performClick()
        compose.runOnIdle{assertEquals(1,saf);assertEquals(0,allow)}
        compose.onNodeWithText("السماح بقراءة الموسيقى").performClick()
        compose.runOnIdle{assertEquals(1,allow)}
    }
}
