package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R

// Only the new brand assets use this palette. Status, currency and level colors are not branding.
internal val RelaxiaBrandNavy = Color(0xFF0A237A)
internal val RelaxiaBrandCobalt = Color(0xFF1645C1)
internal val RelaxiaBrandWhite = Color.White

/** An original flowing R, intentionally non-mirrored; the surrounding UI still follows reading direction. */
@Composable
internal fun RelaxiaBrandMark(
    modifier: Modifier=Modifier,
    onNavy: Boolean=MaterialTheme.colorScheme.surface.luminance()<0.28f,
    describe: Boolean=true
) {
    Image(
        painterResource(if(onNavy)R.drawable.relaxia_mark_white else R.drawable.relaxia_mark_blue),
        contentDescription=if(describe)uiText(R.string.ui_logo) else null,
        modifier=modifier.aspectRatio(1f),
        contentScale=ContentScale.Fit
    )
}

/** Relaxia is the product's proper name. All supporting copy remains in the chosen locale. */
@Composable
internal fun RelaxiaBrandLockup(
    modifier: Modifier=Modifier,
    onNavy: Boolean=MaterialTheme.colorScheme.surface.luminance()<0.28f,
    markSize: Dp=44.dp,
    wordSize: TextUnit=22.sp,
    showWordmark: Boolean=true
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(modifier,
            verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            RelaxiaBrandMark(Modifier.size(markSize),onNavy,describe=!showWordmark)
            if(showWordmark)Text("Relaxia", color=if(onNavy)RelaxiaBrandWhite else RelaxiaBrandNavy,
                fontSize=wordSize,fontWeight=FontWeight.ExtraBold,
                letterSpacing=0.8.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun RelaxiaBrandCover(
    modifier: Modifier=Modifier,
    showAgeNotice:Boolean=true
) {
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart=28.dp,bottomEnd=28.dp))
        .background(Brush.linearGradient(listOf(RelaxiaBrandNavy,RelaxiaBrandCobalt)))
        .testTag("relaxia-auth-cover")) {
        Image(painterResource(R.drawable.relaxia_brand_wave),null,
            Modifier.matchParentSize(),contentScale=ContentScale.FillBounds)
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal=20.dp,vertical=16.dp),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                RelaxiaBrandLockup(Modifier.weight(1f),onNavy=true,markSize=60.dp,wordSize=29.sp)
                if(showAgeNotice)Text("18+",color=RelaxiaBrandWhite,fontSize=14.sp)
            }
            Text(uiText(R.string.ui_tagline),color=RelaxiaBrandWhite,fontSize=16.sp,
                modifier=Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun RelaxiaBrandWaiting(message:String) {
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(RelaxiaBrandNavy,RelaxiaBrandCobalt)))
        .testTag("relaxia-brand-waiting")) {
        Image(painterResource(R.drawable.relaxia_brand_wave),null,Modifier.matchParentSize(),contentScale=ContentScale.FillBounds)
        Column(Modifier.align(Alignment.Center).safeDrawingPadding().padding(24.dp),
            horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(16.dp)) {
            RelaxiaBrandMark(Modifier.size(108.dp),onNavy=true,describe=false)
            Text("Relaxia",fontWeight=FontWeight.ExtraBold,color=RelaxiaBrandWhite,fontSize=32.sp,letterSpacing=1.5.sp)
            CircularProgressIndicator(color=RelaxiaBrandWhite,modifier=Modifier.size(26.dp),strokeWidth=2.dp)
            Text(message,color=RelaxiaBrandWhite,style=MaterialTheme.typography.bodyMedium)
        }
    }
}
