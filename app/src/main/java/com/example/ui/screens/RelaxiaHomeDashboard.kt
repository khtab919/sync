package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

/** Compact profile entry. Balance stays in its own wallet, not in the feed. */
@Composable
internal fun RelaxiaHomeGreeting(profile: JSONObject, onProfile: () -> Unit) {
    val name = profile.optString("display_name").trim()
    TextButton(
        onClick = onProfile,
        modifier = Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
    ) {
        ReferenceAvatar(name, profile.optInt("selected_frame"), 34, profile.optString("avatar_url"))
        Spacer(Modifier.width(8.dp))
        Text(name.ifBlank { "حسابي" }, style = MaterialTheme.typography.titleSmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(4.dp))
        Icon(Icons.Rounded.ChevronLeft, null, Modifier.size(17.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal enum class HomeBroadcastMode { Audio, Video }

/** Enter setup only after a mode is chosen; this control never starts a room. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeStartBroadcastButton(onModeSelected: (HomeBroadcastMode) -> Unit) {
    var showChoices by rememberSaveable { mutableStateOf(false) }
    ExtendedFloatingActionButton(
        onClick = { showChoices = true },
        icon = { Icon(Icons.Rounded.Sensors, null, Modifier.size(21.dp)) },
        text = { Text("ابدأ بث", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold) },
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp)
    )
    if (showChoices) {
        ModalBottomSheet(
            onDismissRequest = { showChoices = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
        ) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Text("اختر نوع البث", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                BroadcastModeOption("غرفة صوتية", "بالميكروفون فقط", Icons.Rounded.Mic) {
                    showChoices = false
                    onModeSelected(HomeBroadcastMode.Audio)
                }
                BroadcastModeOption("بث فيديو", "بالكاميرا والميكروفون", Icons.Rounded.Videocam) {
                    showChoices = false
                    onModeSelected(HomeBroadcastMode.Video)
                }
            }
        }
    }
}

@Composable
private fun BroadcastModeOption(title: String, detail: String, icon: ImageVector, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        shape = MaterialTheme.shapes.medium, color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(shape = MaterialTheme.shapes.extraSmall, color = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer) {
                Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(21.dp)) }
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Icon(Icons.Rounded.ChevronLeft, null, Modifier.size(19.dp), tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun CompactHomeEmpty(onPublish: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text("لا منشورات جديدة الآن", style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold)
        Text("المنشورات الجديدة تظهر هنا.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = onPublish) {
            Icon(Icons.Rounded.Edit, null, Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text("إنشاء محتوى")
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
