package com.example.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.example.ui.theme.RelaxiaLayout
import androidx.compose.ui.unit.dp

@Composable
internal fun LuxuryLoadingStatus(label: String) {
    Row(Modifier.fillMaxWidth().semantics{liveRegion=LiveRegionMode.Polite}.padding(horizontal=RelaxiaLayout.pageInset,vertical=6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(16.dp),strokeWidth=2.dp)
        Text(localizedAppNotice(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun LuxurySkeletonCards() {
    // Keep multiple skeleton cards inert; a single loading indicator supplies progress.
    val base=MaterialTheme.colorScheme.surfaceVariant
    val shimmer=Brush.horizontalGradient(listOf(base,MaterialTheme.colorScheme.primaryContainer,base))
    Column(Modifier.fillMaxWidth().padding(horizontal=RelaxiaLayout.pageInset,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(RelaxiaLayout.gap)) {
        repeat(3) {
            ReferenceCard {
                Column(Modifier.padding(RelaxiaLayout.rowInset),verticalArrangement=Arrangement.spacedBy(RelaxiaLayout.gap)) {
                    Box(Modifier.fillMaxWidth().height(116.dp).clip(RoundedCornerShape(20.dp)).background(shimmer))
                    Box(Modifier.fillMaxWidth(.7f).height(16.dp).clip(RoundedCornerShape(8.dp)).background(shimmer))
                    Box(Modifier.fillMaxWidth(.4f).height(12.dp).clip(RoundedCornerShape(6.dp)).background(shimmer))
                }
            }
        }
    }
}
