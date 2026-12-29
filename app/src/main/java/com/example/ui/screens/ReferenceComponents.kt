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
import androidx.compose.ui.platform.LocalContext
import coil.request.CachePolicy
import coil.request.ImageRequest
import android.net.Uri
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
    val scheme=MaterialTheme.colorScheme
    val colors=CardDefaults.cardColors(containerColor=scheme.surface,contentColor=scheme.onSurface)
    val shape=MaterialTheme.shapes.medium
    val border=BorderStroke(1.dp,scheme.outlineVariant)
    val elevation=CardDefaults.cardElevation(defaultElevation=RelaxiaLayout.cardElevation,pressedElevation=0.dp)
    if(onClick!=null){
        val interaction=remember{MutableInteractionSource()}
        val pressed by interaction.collectIsPressedAsState()
        val scale by animateFloatAsState(if(pressed).99f else 1f,spring(stiffness=550f),label="card-depth")
        Card(onClick=onClick,interactionSource=interaction,modifier=modifier.fillMaxWidth().graphicsLayer{scaleX=scale;scaleY=scale},
            shape=shape,colors=colors,elevation=elevation,border=border,content=content)
    }else Card(modifier=modifier.fillMaxWidth(),shape=shape,colors=colors,elevation=elevation,border=border,content=content)
}

@Composable
internal fun ReferenceAvatar(name: String, frame: Int = 0, size: Int = 52, imageUrl: String = "") {
    RelaxiaAvatar(name, frame, size, imageUrl)
}

@Composable
internal fun ReferenceImage(url: String, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop, onNaturalAspect:(Float)->Unit = {}) {
    val colors = MaterialTheme.colorScheme
    val available = url.startsWith("https://")
    val context=LocalContext.current
    // Signed, short-lived media access must not be repopulated from a disk or
    // memory cache after logout/revocation. Public preview/avatar cache remains.
    val model = remember(context,url) {
        if(isPrivateMediaGrant(url)) ImageRequest.Builder(context).data(url)
            .memoryCachePolicy(CachePolicy.DISABLED).diskCachePolicy(CachePolicy.DISABLED).build()
        else url
    }
    var failed by remember(url) { mutableStateOf(false) }
    var loaded by remember(url) { mutableStateOf(false) }
    Box(
        modifier.clip(MaterialTheme.shapes.medium).background(colors.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (!loaded) {
            // A stable placeholder avoids a separate animated progress bar for every image.
            Icon(if(failed)Icons.Rounded.BrokenImage else Icons.Rounded.Image,
                if(failed)"تعذّر عرض الصورة"else null,
                Modifier.size(24.dp),tint=colors.onSurfaceVariant.copy(alpha=if(available&&!failed).65f else 1f))
        }
        if (available) AsyncImage(
            model = model, contentDescription = null,
            modifier = Modifier.matchParentSize(), contentScale = contentScale,
            onLoading = { loaded = false; failed = false },
            onSuccess = { state ->
                loaded = true; failed = false
                val drawable=state.result.drawable
                if(drawable.intrinsicWidth>0&&drawable.intrinsicHeight>0)
                    onNaturalAspect(drawable.intrinsicWidth.toFloat()/drawable.intrinsicHeight)
            },
            onError = { loaded = false; failed = true }
        )
    }
}

@Composable
internal fun ReferenceEmpty(icon: ImageVector, title: String, detail: String) {
    Column(Modifier.fillMaxWidth().padding(vertical=18.dp,horizontal=RelaxiaLayout.pageInset),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(RelaxiaLayout.gap)){
        Box(Modifier.size(52.dp).background(MaterialTheme.colorScheme.primaryContainer,MaterialTheme.shapes.medium),contentAlignment=Alignment.Center){
            Icon(icon,null,Modifier.size(24.dp),tint=MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Text(title,style=MaterialTheme.typography.titleMedium,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
        Text(detail,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
internal fun ReferenceRow(icon: ImageVector, title: String, subtitle: String = "", onClick: () -> Unit) {
    Surface(onClick=onClick,color=Color.Transparent,shape=MaterialTheme.shapes.small){
        Row(Modifier.fillMaxWidth().heightIn(min=RelaxiaLayout.controlMin).padding(vertical=9.dp,horizontal=RelaxiaLayout.rowInset),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(RelaxiaLayout.gap)){
            Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.primaryContainer,MaterialTheme.shapes.small),contentAlignment=Alignment.Center){
                Icon(icon,null,Modifier.size(20.dp),tint=MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Rounded.ChevronLeft,null,Modifier.size(18.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun ReferencePrimary(text:String,enabled:Boolean=true,onClick:()->Unit){
    val colors=MaterialTheme.colorScheme
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed).99f else 1f,spring(stiffness=550f),label="button-depth")
    Button(onClick=onClick,enabled=enabled,interactionSource=interaction,
        modifier=Modifier.fillMaxWidth().heightIn(min=RelaxiaLayout.controlMin).graphicsLayer{scaleX=scale;scaleY=scale},
        shape=MaterialTheme.shapes.medium,
        colors=ButtonDefaults.buttonColors(containerColor=colors.primary,contentColor=colors.onPrimary,
            disabledContainerColor=colors.surfaceVariant,disabledContentColor=colors.onSurfaceVariant),
        elevation=ButtonDefaults.buttonElevation(defaultElevation=RelaxiaLayout.cardElevation,pressedElevation=0.dp)){
        Text(text,fontWeight=FontWeight.SemiBold)
    }
}

/** Compact status surface: only pass error=true for a verified error, not a generic notice. */
@Composable
internal fun ReferenceStatusBanner(message:String,error:Boolean=false,modifier:Modifier=Modifier,actionLabel:String?=null,onAction:(()->Unit)?=null,actionEnabled:Boolean=true){
    if(message.isBlank())return
    val colors=MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth(),shape=MaterialTheme.shapes.small,
        color=if(error)colors.errorContainer else colors.surfaceVariant,
        contentColor=if(error)colors.onErrorContainer else colors.onSurfaceVariant){
        Row(Modifier.padding(horizontal=RelaxiaLayout.rowInset,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(RelaxiaLayout.tightGap)){
            Icon(if(error)Icons.Rounded.ErrorOutline else Icons.Rounded.Info,null,Modifier.size(18.dp))
            Text(localizedAppNotice(message),Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
            if(actionLabel!=null&&onAction!=null)TextButton(onClick=onAction,enabled=actionEnabled){Text(actionLabel)}
        }
    }
}

internal fun isPrivateMediaGrant(url:String):Boolean = runCatching {
    val parsed=Uri.parse(url)
    parsed.path?.startsWith("/api/media/")==true && parsed.query!=null
}.getOrDefault(false)
