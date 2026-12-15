package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

/** The real production home hub. All actions invoke existing server-backed routes. */
@Composable
internal fun RelaxiaHomeDashboard(
    profile: JSONObject,
    balanceCents: Long?,
    onProfile: () -> Unit,
    onWallet: () -> Unit,
    onLive: () -> Unit,
    onAudio: () -> Unit
) {
    // One raised brand surface; the feed below it remains visually flat.
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = MaterialTheme.shapes.large,
        color = Color(0xFF142850),
        contentColor = Color(0xFFF2F5FC),
        shadowElevation = 4.dp
    ) {
        Column(
            Modifier.background(Brush.linearGradient(listOf(Color(0xFF142850), Color(0xFF213F88))))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = onProfile,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = MaterialTheme.shapes.small,
                    color = Color.Transparent,
                    contentColor = Color.White
                ) {
                    Row(
                        Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ReferenceAvatar(profile.optString("display_name"), profile.optInt("selected_frame"),
                            40, profile.optString("avatar_url"))
                        Column(Modifier.weight(1f)) {
                            Text("أهلًا بك", color = Color(0xFFD7E4FF), style = MaterialTheme.typography.labelMedium)
                            Text(profile.optString("display_name").ifBlank { "حسابي" },
                                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Surface(
                    onClick = onWallet, modifier = Modifier.weight(.73f, fill = false).heightIn(min = 48.dp),
                    shape = MaterialTheme.shapes.small, color = Color(0xFF111F42), contentColor = Color.White
                ) {
                    Row(Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.AccountBalanceWallet, null, Modifier.size(18.dp),
                            tint = Color(0xFFD7E4FF))
                        Column {
                            Text("الرصيد", color = Color(0xFFD7E4FF), style = MaterialTheme.typography.labelMedium)
                            Text(if (balanceCents == null) "—" else usd(balanceCents),
                                style = MaterialTheme.typography.labelLarge, maxLines = 2,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HomeDestinationCard("بث مباشر", Icons.Rounded.Sensors, Modifier.weight(1f), onLive)
                HomeDestinationCard("غرف صوتية", Icons.Rounded.Mic, Modifier.weight(1f), onAudio)
            }
        }
    }
}

/** Compact destination row: use the home screen for the real feed, not giant shortcuts. */
@Composable
private fun HomeDestinationCard(
    title: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 51.dp),
        shape = MaterialTheme.shapes.small,
        color = Color(0xFF243F78), contentColor = Color.White,
        border = BorderStroke(1.dp, Color(0xFF5776AE))
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFF162C58)) {
                Box(Modifier.size(35.dp), contentAlignment = Alignment.Center) {
                    Icon(icon, null, Modifier.size(20.dp), tint = Color(0xFFD7E4FF))
                }
            }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
