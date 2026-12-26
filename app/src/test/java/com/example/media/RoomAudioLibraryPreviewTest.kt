package com.example.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.ui.theme.MyApplicationTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w390dp-h844dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RoomAudioLibraryPreviewTest{
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private fun snapshot(name:String){
        val output=File("build/reference-previews/$name.png")
        output.parentFile?.mkdirs()
        compose.runOnIdle{
            val v=compose.activity.findViewById<View>(android.R.id.content)
            val bitmap=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888)
            v.draw(Canvas(bitmap))
            output.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            bitmap.recycle()
        }
    }
    @Composable private fun Preview(state:AudioLibraryState){
        var search by remember{mutableStateOf("")}
        MyApplicationTheme{
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl){
                RoomAudioLibraryTheme{
                    Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
                        Box(Modifier.fillMaxSize().padding(12.dp),contentAlignment=Alignment.Center){
                            Surface(Modifier.fillMaxWidth().heightIn(max=640.dp),shape=MaterialTheme.shapes.extraLarge,
                                color=MaterialTheme.colorScheme.surface,border=BorderStroke(1.dp,MaterialTheme.colorScheme.outline)){
                                RoomAudioLibraryContent(state,search,{search=it},onAllow={},onSaf={},onRetry={},onSelect={},onDismiss={})
                            }
                        }
                    }
                }
            }
        }
    }
    @Test fun syntheticLibraryResultsAndRightsPreview(){
        val tracks=(1L..4L).map{n->AudioLibraryTrack(
            Uri.parse("content://media/external_primary/audio/media/$n"),"مقطع صوتي تجريبي $n","بيانات اختبار فقط","مكتبة تجريبية",66000L+n*1000,4096L)}
        compose.setContent{Preview(AudioLibraryState.Results(AudioLibraryPage(tracks,false)))}
        compose.onNodeWithText("مكتبة الموسيقى").assertIsDisplayed()
        snapshot("31-native-music-library-synthetic")
        compose.onNodeWithText("مقطع صوتي تجريبي 1").performClick()
        compose.onNodeWithText("اختيار المقطع").assertIsNotEnabled()
        snapshot("32-native-music-library-rights")
    }
    @Test fun syntheticPermissionDeniedPreview(){
        compose.setContent{Preview(AudioLibraryState.PermissionNeeded(true,false))}
        compose.onNodeWithText("السماح بقراءة الموسيقى").assertIsDisplayed()
        snapshot("33-native-music-library-denied")
    }
}
