package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * Actual reel player bottom layout. The metadata and action slots are
 * measured as adjacent columns, not independently aligned overlays. The
 * transport occupies a separate measured row so large translated labels
 * and real decoder time never slide under the publisher or actions.
 */
@Composable
internal fun ReelOverlayStack(
    modifier:Modifier=Modifier,
    transportVisible:Boolean,
    metadata:@Composable ColumnScope.()->Unit,
    actions:@Composable ColumnScope.()->Unit,
    transport:@Composable ()->Unit
){
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=7.dp)){
        val largerText=LocalDensity.current.fontScale>=1.3f
        val railWidth=(maxWidth*(if(largerText)0.29f else 0.25f)).coerceIn(64.dp,108.dp)
        Column(Modifier.fillMaxWidth().testTag("reel-overlay-stack"),
            verticalArrangement=Arrangement.spacedBy(6.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Column(Modifier.weight(1f).testTag("reel-overlay-metadata"),
                    verticalArrangement=Arrangement.spacedBy(6.dp),content=metadata)
                Column(Modifier.width(railWidth).testTag("reel-overlay-actions"),
                    horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.spacedBy(9.dp),content=actions)
            }
            if(transportVisible)Box(Modifier.fillMaxWidth().testTag("reel-overlay-transport")){transport()}
        }
    }
}
