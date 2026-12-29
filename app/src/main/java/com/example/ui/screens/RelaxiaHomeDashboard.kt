package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

/** Compact profile entry. Balance stays in its own wallet, not in the feed. */
@Composable
internal fun RelaxiaHomeGreeting(profile: JSONObject, onProfile: () -> Unit) {
    val name = profile.publicAccountName().trim()
    TextButton(
        onClick = onProfile,
        modifier = Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
    ) {
        ReferenceAvatar(name, profile.optInt("selected_frame"), 34, profile.optString("avatar_url"))
        Spacer(Modifier.width(8.dp))
        Text(name.ifBlank { uiText(com.example.R.string.ui_my_account) }, style = MaterialTheme.typography.titleSmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(4.dp))
        Icon(Icons.Rounded.ChevronLeft, null, Modifier.size(17.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal const val HomeBroadcastSetupRoute = "إعداد البث"

/** Open the actual setup screen; do not start capture or create a room. */
@Composable
internal fun HomeStartBroadcastButton(onOpenSetup: () -> Unit) {
    val startLabel = uiText(com.example.R.string.ui_start_live)
    ExtendedFloatingActionButton(
        onClick = onOpenSetup,
        modifier = Modifier.testTag("home-live-fab").semantics { contentDescription = startLabel },
        icon = { Icon(Icons.Rounded.Sensors, null, Modifier.size(21.dp)) },
        text = { Text(uiText(com.example.R.string.ui_start_live), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold) },
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp)
    )
}

/** Always visible on the home feed; opens the existing creation chooser, not a publish request. */
@Composable
internal fun HomePublishingPencil(onCreate:()->Unit){
    SmallFloatingActionButton(
        onClick=onCreate,modifier=Modifier.size(48.dp).testTag("home-publish-fab"),
        shape=CircleShape,containerColor=MaterialTheme.colorScheme.primary,
        contentColor=MaterialTheme.colorScheme.onPrimary
    ){Icon(Icons.Rounded.Edit,uiText(com.example.R.string.ui_publish_pencil))}
}

@Composable
internal fun CompactHomeEmpty(onPublish: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(uiText(com.example.R.string.ui_no_posts), style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold)
        Text(uiText(com.example.R.string.ui_posts_here), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = onPublish) {
            Icon(Icons.Rounded.Edit, null, Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text(uiText(com.example.R.string.ui_create))
        }
    }
}

@Composable
internal fun RelaxiaProfileShortcut(
    title: String, subtitle: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit
) {
    ReferenceCard(modifier = modifier, onClick = onClick) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, fontSize = 11.sp)
        }
    }
}
