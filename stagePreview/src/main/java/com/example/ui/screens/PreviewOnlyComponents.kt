package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R

/** Local replacements for the three shared stage UI helpers, never load a URL
 * or resolve an account. The native stage itself is copied unchanged. */
@Composable internal fun RelaxiaAvatar(name: String, frame: Int, size: Int, imageUrl: String = "") {
    val art = when(name) {
        "مضيف تجريبي" -> R.drawable.stage_host
        "ضيف تجريبي", "زائر تجريبي" -> R.drawable.stage_guest
        else -> null
    }
    Box(Modifier.size(size.dp).clip(CircleShape).background(
        if(frame!=0) Brush.sweepGradient(listOf(Color(0xFF9CB7FF),Color(0xFF254AD0),Color(0xFFD5E7FF),Color(0xFF3257B1),Color(0xFF9CB7FF)))
        else Brush.linearGradient(listOf(Color(0xFF435D82),Color(0xFF14233D)))
    ).padding(if(frame!=0) 3.dp else 1.dp),contentAlignment=Alignment.Center) {
        if(art!=null) Image(painterResource(art),null,Modifier.fillMaxSize().clip(CircleShape),contentScale=ContentScale.Crop)
        else Icon(Icons.Rounded.Person,null,tint=Color(0xFFC9D7F0))
    }
}
@Composable internal fun ReferenceImage(url:String,modifier:Modifier=Modifier,contentScale:ContentScale=ContentScale.Crop) {
    // No HTTP loader in this module, even if a future fixture includes a URL.
    Box(modifier,contentAlignment=Alignment.Center){Icon(Icons.Rounded.CardGiftcard,null,tint=Color(0xFF9CB7FF))}
}
@Composable internal fun RelaxiaCoin(modifier:Modifier=Modifier) {
    Box(modifier.clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFFE6D39B),Color(0xFFB8924B)))).padding(3.dp)) {
        Image(painterResource(R.drawable.relaxia_logo),null,Modifier.fillMaxSize().clip(CircleShape))
    }
}
