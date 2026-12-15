package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.ui.theme.*
import org.json.JSONObject
import java.util.Locale

internal fun JSONObject.rows(): List<JSONObject> {
    val rows = optJSONArray("items") ?: return emptyList()
    return (0 until rows.length()).map { rows.getJSONObject(it) }
}
internal fun usd(cents: Long): String = "${cents} كوين"

@Composable
internal fun ReferenceCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .99f else 1f, spring(stiffness = 550f), label = "card-depth")
    val layered = modifier.graphicsLayer { scaleX = scale; scaleY = scale }
    val elevation = CardDefaults.cardElevation(defaultElevation = 3.dp, pressedElevation = 0.dp)
    if (onClick != null) Card(onClick = onClick, interactionSource = interaction, modifier = layered.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = colors, elevation = elevation, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f)), content = content)
    else Card(modifier = layered.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = colors, elevation = elevation, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f)), content = content)
}

@Composable
internal fun ReferenceAvatar(name: String, frame: Int = 0, size: Int = 52, imageUrl: String = "") {
    RelaxiaAvatar(name, frame, size, imageUrl)
}

@Composable
internal fun ReferenceImage(url: String, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    val colors = MaterialTheme.colorScheme
    val available = url.startsWith("https://")
    var failed by remember(url) { mutableStateOf(false) }
    var loaded by remember(url) { mutableStateOf(false) }
    Box(
        modifier.clip(MaterialTheme.shapes.medium).background(colors.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (!loaded) {
            if (available && !failed) LinearProgressIndicator(
                Modifier.width(28.dp).height(2.dp).clip(CircleShape), color = colors.primary
            ) else Icon(
                if (failed) Icons.Rounded.BrokenImage else Icons.Rounded.Image,
                if (failed) "تعذّر عرض الصورة" else null,
                Modifier.size(26.dp), tint = colors.onSurfaceVariant
            )
        }
        if (available) AsyncImage(
            model = url, contentDescription = null,
            modifier = Modifier.matchParentSize(), contentScale = contentScale,
            onLoading = { loaded = false; failed = false },
            onSuccess = { loaded = true; failed = false },
            onError = { loaded = false; failed = true }
        )
    }
}

@Composable
internal fun ReferenceEmpty(icon: ImageVector, title: String, detail: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 22.dp, horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(64.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(24.dp)), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary) }
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
internal fun ReferenceRow(icon: ImageVector, title: String, subtitle: String = "", onClick: () -> Unit) {
    Surface(onClick = onClick, color = Color.Transparent, shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 15.dp, horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(42.dp).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = .55f), RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(21.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Rounded.ChevronLeft, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun ReferencePrimary(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .99f else 1f, spring(stiffness = 550f), label = "button-depth")
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 52.dp).graphicsLayer { scaleX = scale; scaleY = scale }.background(if (enabled) Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primary.copy(alpha = .86f))) else Brush.linearGradient(listOf(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surfaceVariant)), RoundedCornerShape(20.dp)), enabled = enabled, interactionSource = interaction,
        shape = RoundedCornerShape(20.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 3.dp, pressedElevation = 0.dp)) { Text(text, fontWeight = FontWeight.SemiBold) }
}
