package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HeadsetMic
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** Only server-reported, active streams. Opening uses the same room admission route. */
@Composable
internal fun RelaxiaActiveHomeStreams(
    rooms: List<JSONObject>,
    loading: Boolean,
    unavailable: Boolean,
    onOpenRoom: (JSONObject) -> Unit,
    onBrowse: () -> Unit
) {
    val visible = rooms.filter { it.optString("id").isNotBlank() }
        .distinctBy { it.optString("id") }.take(12)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text(if (visible.isEmpty()) "البث والغرف" else "مباشر الآن", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (visible.isNotEmpty()) Text(
                    "${rooms.distinctBy { it.optString("id") }.size} بث متاح للمشاهدة",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = onBrowse) { Text(if (visible.isEmpty()) "استكشف" else "عرض الكل") }
        }
        when {
            visible.size == 1 -> ActiveStreamPreview(
                visible.first(), Modifier.fillMaxWidth().padding(horizontal = 16.dp), onOpenRoom
            )
            visible.isNotEmpty() -> LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                items(visible, key = { it.optString("id") }) { room ->
                    ActiveStreamPreview(room, Modifier.width(192.dp), onOpenRoom)
                }
            }
        }
        if (unavailable) {
            Text(
                if (visible.isEmpty()) "تعذّر تحديث البثوث الآن."
                else "تعذّر التحديث. تظهر آخر البثوث المتاحة.",
                Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else if (loading && visible.isEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Text("جارٍ التحقق من البثوث", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun ActiveStreamPreview(room: JSONObject, modifier: Modifier, onOpenRoom: (JSONObject) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val audio = room.optString("mode") == "audio"
    val name = room.publicAccountName("owner_name").ifBlank { "صاحب البث" }
    val mode = if (audio) "غرفة صوتية" else "بث فيديو"
    Surface(
        onClick = { onOpenRoom(room) },
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReferenceAvatar(name, room.optInt("selected_frame"), 38, room.optString("avatar_url"))
                Column(Modifier.weight(1f)) {
                    Text(room.optString("title").ifBlank { mode },
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(name, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(
                Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(if (audio) Icons.Rounded.HeadsetMic else Icons.Rounded.LiveTv,
                    contentDescription = mode, modifier = Modifier.size(16.dp), tint = colors.primary)
                Text(if (room.optBoolean("private")) "مدفوع" else "مباشر",
                    Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                    color = colors.primary, fontWeight = FontWeight.SemiBold)
                Icon(Icons.Rounded.Visibility, "عدد المشاهدين", Modifier.size(14.dp), tint = colors.onSurfaceVariant)
                Text(room.optInt("viewers").toString(), style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant)
            }
        }
    }
}
