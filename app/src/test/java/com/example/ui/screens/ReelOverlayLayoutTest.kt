package com.example.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.IconButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.ui.theme.MyApplicationTheme
import com.example.data.api.LayaliApi
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w320dp-h640dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReelOverlayLayoutTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()

    private fun assertRowsDisjoint(withTransport:Boolean){
        val meta=compose.onNodeWithTag("reel-overlay-metadata")
        val actions=compose.onNodeWithTag("reel-overlay-actions")
        meta.assertIsDisplayed()
        actions.assertIsDisplayed()
        val m=meta.getUnclippedBoundsInRoot()
        val a=actions.getUnclippedBoundsInRoot()
        assertTrue("metadata and rail must occupy separate horizontal bounds",m.right<=a.left||a.right<=m.left)
        if(withTransport){
            val bar=compose.onNodeWithTag("reel-overlay-transport")
            bar.assertIsDisplayed()
            val t=bar.getUnclippedBoundsInRoot()
            assertTrue("transport must be below the taller metadata/rail column",maxOf(m.bottom,a.bottom)<=t.top)
        } else compose.onNodeWithTag("reel-overlay-transport").assertDoesNotExist()
    }

    private fun actualSlots(direction:LayoutDirection,language:String){
        compose.setContent{
            val d=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density,1.6f),LocalRelaxiaLanguage provides language){
                MyApplicationTheme(layoutDirection=direction){
                    Box(Modifier.fillMaxSize()){
                        ReelOverlayStack(Modifier.align(Alignment.BottomCenter),true,
                            metadata={
                                Text("Fixture long caption, booking and creator metadata",maxLines=2)
                                Button({},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Fixture booking")}
                                Button({},modifier=Modifier.heightIn(min=48.dp)){Text("Fixture follow")}
                            },
                            actions={
                                repeat(3){
                                    Button({},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Fixture action")}
                                }
                            },
                            transport={
                                Row(Modifier.fillMaxWidth().heightIn(min=72.dp),verticalAlignment=Alignment.CenterVertically){
                                    IconButton({}){Text("Ⅱ")}
                                    Text("02:15 / 15:45")
                                }
                            })
                    }
                }
            }
        }
        assertRowsDisjoint(true)
    }

    @Test fun rtl320LargeFontMetadataAndRailNeverOverlapTransport(){actualSlots(LayoutDirection.Rtl,"ar")}
    @Test fun ltr320LargeFontMetadataAndRailNeverOverlapTransport(){actualSlots(LayoutDirection.Ltr,"de")}

    @Test fun actualLockedReelUsesTheStackWithoutPlaybackOrUnlockRequest(){
        var profileOpens=0;var requests=0
        val origin="https://fixture.invalid"
        val api=LayaliApi(origin,fixtureRequest={_,_,_->
            requests++
            error("No actual request expected in a locked fixture render")
        })
        val row=JSONObject().put("id",31).put("owner_id",82).put("owner_name","Fixture author")
            .put("locked",true).put("price_cents",100).put("comments_allowed",true).put("comment_count",7)
            .put("caption","Fixture long caption showing protected content").put("like_count",128)
            .put("following",false).put("video_url","").put("preview_url","")
        compose.setContent{
            val d=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density,1.6f)){
                MyApplicationTheme(layoutDirection=LayoutDirection.Rtl){
                    ReelItemView(row,true,{}, {profileOpens++}, api=api,viewerId=71)
                }
            }
        }
        assertRowsDisjoint(false)
        compose.onNodeWithText("فتح الريلز").assertIsDisplayed()
        compose.onNodeWithContentDescription("فتح ملف صاحب الريل").assertIsDisplayed().performClick()
        compose.runOnIdle{assertEquals(1,profileOpens);assertEquals(0,requests)}
    }

    @Test fun germanReelProfileActionUsesRealLocalizedAccessibilitySemantics(){
        var opened=0;var requests=0
        val api=LayaliApi("https://fixture.invalid",fixtureRequest={_,_,_-> requests++;error("Unexpected request") })
        val row=JSONObject().put("id",31).put("owner_id",82).put("owner_name","Fixture author")
            .put("locked",true).put("price_cents",100).put("comments_allowed",true).put("comment_count",7)
            .put("caption","Fixture caption").put("following",false).put("video_url","").put("preview_url","")
        compose.setContent{
            CompositionLocalProvider(LocalRelaxiaLanguage provides "de"){
                MyApplicationTheme(layoutDirection=LayoutDirection.Ltr){
                    ReelItemView(row,true,{}, {opened++},api=api,viewerId=71)
                }
            }
        }
        compose.onNodeWithContentDescription("Profil des Reels-Erstellers öffnen").assertIsDisplayed().performClick()
        compose.runOnIdle{assertEquals(1,opened);assertEquals(0,requests)}
    }
}
