package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.drawable.AdaptiveIconDrawable
import android.view.ContextThemeWrapper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.R
import com.example.ui.theme.MyApplicationTheme
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import android.view.View
import kotlin.math.max
import kotlin.math.min

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w320dp-h640dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RelaxiaBrandTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()

    private fun preview(name:String) {
        compose.runOnIdle {
            val view=compose.activity.findViewById<View>(android.R.id.content)
            val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val output=File("build/brand-previews/"+name+".png")
            output.parentFile?.mkdirs()
            output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
            bitmap.recycle()
        }
    }

    private fun render(res:Int,size:Int):Bitmap {
        val drawable=checkNotNull(compose.activity.getDrawable(res))
        val bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888)
        drawable.setBounds(0,0,size,size)
        drawable.draw(Canvas(bitmap))
        return bitmap
    }

    @Test fun vectorBrandMarksRemainLegibleAt24pxAndUseBlueWhiteOnly(){
        for(res in listOf(R.drawable.relaxia_mark_white,R.drawable.relaxia_mark_blue,R.drawable.ic_notification)){
            val b=render(res,24)
            var visible=0
            var left=24;var right=0;var top=24;var bottom=0
            for(y in 0 until 24)for(x in 0 until 24){
                val pixel=b.getPixel(x,y)
                if(AndroidColor.alpha(pixel)>=180){
                    visible++
                    assertTrue("brand must not use warm/gold hues",AndroidColor.blue(pixel)>=AndroidColor.red(pixel)-3)
                    left=min(left,x);right=max(right,x);top=min(top,y);bottom=max(bottom,y)
                }
            }
            assertTrue("24px mark must have real visible geometry",visible>60)
            assertTrue("mark must not be clipped",left>0&&right<23&&top>0&&bottom<23)
            b.recycle()
        }
        val icon=compose.activity.getDrawable(R.drawable.relaxia_launcher_icon)
        assertTrue(icon is AdaptiveIconDrawable)
        val adaptive=icon as AdaptiveIconDrawable
        assertNotNull(adaptive.foreground);assertNotNull(adaptive.background);assertNotNull(adaptive.monochrome)
        val legacy=render(R.drawable.relaxia_logo,48)
        assertTrue(AndroidColor.alpha(legacy.getPixel(24,24))>0)
        legacy.recycle()
    }

    @Test fun platformSplashUsesNavyAndAdaptiveForegroundWithContrast(){
        val themed=ContextThemeWrapper(compose.activity,R.style.Theme_MyApplication)
        val attrs=themed.obtainStyledAttributes(intArrayOf(
            android.R.attr.windowSplashScreenBackground,android.R.attr.windowSplashScreenAnimatedIcon))
        try {
            assertEquals(AndroidColor.parseColor("#0A237A"),attrs.getColor(0,0))
            assertEquals(R.drawable.ic_launcher_foreground,attrs.getResourceId(1,0))
        } finally { attrs.recycle() }
        fun contrast(a:Color,b:Color):Float{
            val l1=a.luminance();val l2=b.luminance()
            return (max(l1,l2)+.05f)/(min(l1,l2)+.05f)
        }
        assertTrue(contrast(RelaxiaBrandWhite,RelaxiaBrandNavy)>=7f)
        assertTrue(contrast(RelaxiaBrandWhite,RelaxiaBrandCobalt)>=4.5f)
    }

    private fun header(language:String,direction:LayoutDirection,noticeLabel:String,menuLabel:String,exploreLabel:String,
                       profileLabel:String,walletLabel:String,rtl:Boolean){
        var notices=0;var explore=0;var profile=0;var wallet=0
        compose.setContent {
            val d=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density,1.6f),LocalRelaxiaLanguage provides language){
                MyApplicationTheme(layoutDirection=direction){
                    RoyalHomeHeader(JSONObject().put("id",42).put("display_name","Fixture member"),3,
                        onNotices={notices++},onExplore={explore++},onProfile={profile++},
                        onBroadcast={},onCreate={},onWallet={wallet++},onSaved={},onRefresh={},onSupport={})
                }
            }
        }
        val brand=compose.onNodeWithTag("relaxia-home-brand").assertIsDisplayed().getUnclippedBoundsInRoot()
        val notice=compose.onNodeWithContentDescription(noticeLabel).assertIsDisplayed()
        val bounds=notice.getUnclippedBoundsInRoot()
        assertTrue("reading direction must govern control order",if(rtl)bounds.left>=brand.right else bounds.right<=brand.left)
        preview(if(rtl)"synthetic-home-header-rtl-320" else "synthetic-home-header-ltr-320")
        notice.performClick()
        compose.onNodeWithText(exploreLabel).assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription(profileLabel,substring=true).assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription(menuLabel).assertIsDisplayed().performClick()
        compose.onNodeWithText(walletLabel).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf(1,1,1,1),listOf(notices,explore,profile,wallet)) }
    }

    @Test fun actualHomeHeaderKeepsRtlControlsReachableAt320dpLargeFont(){
        header("ar",LayoutDirection.Rtl,"الإشعارات","خيارات التصفح","استكشف","حسابي: Fixture member","المحفظة والرصيد",true)
    }

    @Test fun actualHomeHeaderKeepsLtrGermanControlsReachableAt320dpLargeFont(){
        header("de",LayoutDirection.Ltr,"Benachrichtigungen","Optionen zum Durchsuchen","Entdecken","Mein Konto: Fixture member","Geldbörse und Guthaben",false)
    }

    @Test fun actualGermanAuthCoverUsesBrandedMarkAndLocalizedCopyWithoutChangingLoginValidation(){
        var submitted=0
        compose.setContent{
            CompositionLocalProvider(LocalRelaxiaLanguage provides "de"){
                MyApplicationTheme(layoutDirection=LayoutDirection.Ltr){
                    ReferenceLogin(false,false,"","","","",false,{},{},{},{},{},{submitted++})
                }
            }
        }
        compose.onNodeWithTag("relaxia-auth-cover").assertIsDisplayed()
        compose.onNodeWithText("Relaxia").assertIsDisplayed()
        compose.onNodeWithText("Nähere Momente, auf deine Art.").assertIsDisplayed()
        preview("synthetic-auth-german-320")
        compose.onNodeWithText("E-Mail-Adresse").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Passwort").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(0,submitted) }
    }
}
