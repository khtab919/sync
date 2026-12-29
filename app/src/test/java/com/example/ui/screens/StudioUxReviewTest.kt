package com.example.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w320dp-h640dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StudioUxReviewTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun fullDashedPanelIsAccessibleAndOpensTheSamePickerOnlyWhenEnabled() {
        var enabled by mutableStateOf(true)
        var picks = 0
        var cameras = 0
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalRelaxiaLanguage provides "de",
                LocalDensity provides Density(density.density, 1.5f)
            ) {
                MyApplicationTheme(layoutDirection = LayoutDirection.Ltr) {
                    PublishMediaPanel(false,false,true,enabled,false,false,"",{picks++},{cameras++},{})
                }
            }
        }
        val target = compose.onNodeWithTag("studio-media-dropzone")
        target.assertIsDisplayed().assertIsEnabled().assertHasClickAction()
        val panelBounds=target.getUnclippedBoundsInRoot()
        assertTrue(panelBounds.bottom-panelBounds.top >= 48.dp)
        target.performClick()
        compose.runOnIdle {
            assertEquals(1,picks)
            assertEquals(0,cameras)
            enabled=false
        }
        target.assertIsNotEnabled()
    }

    @Test fun draftWithMediaDoesNotOfferInvisibleEmptyPanelAction() {
        var picks=0
        compose.setContent {
            MyApplicationTheme {
                PublishMediaPanel(true,false,false,true,false,false,"",{picks++},{},{})
            }
        }
        compose.onNodeWithTag("studio-media-dropzone").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0,picks) }
    }

    @Test fun wholePublicationToggleRowIsSingleAccessibleSwitchAndChangesOnce() {
        var checked by mutableStateOf(false)
        var enabled by mutableStateOf(true)
        var changes=0
        compose.setContent {
            MyApplicationTheme {
                PublicationToggle("Fixture selection","Fixture description",checked,enabled){
                    checked=it
                    changes++
                }
            }
        }
        val toggle=compose.onNodeWithTag("publication-toggle")
        toggle.assertIsOff().assertIsEnabled().assertHasClickAction()
        val toggleBounds=toggle.getUnclippedBoundsInRoot()
        assertTrue(toggleBounds.bottom-toggleBounds.top >= 48.dp)
        toggle.performClick()
        toggle.assertIsOn()
        compose.runOnIdle {
            assertEquals(1,changes)
            enabled=false
        }
        toggle.assertIsNotEnabled()
    }

    @Test fun previewAutoplayIsSingleUseAfterExplicitOpening() {
        val gate=StudioPreviewPlaybackGate(true)
        assertTrue(gate.prepared())
        assertFalse(gate.prepared())
    }

    @Test fun delayedDecoderCallbackCannotAutoplayAfterBackgrounding() {
        val gate=StudioPreviewPlaybackGate(true)
        gate.pause()
        assertFalse(gate.prepared())
        gate.resume()
        assertFalse(gate.prepared())
    }

    @Test fun decoderReadyWhileNotResumedNeverStartsLaterByItself() {
        val gate=StudioPreviewPlaybackGate(false)
        assertFalse(gate.prepared())
        gate.resume()
        assertFalse(gate.prepared())
    }
}
