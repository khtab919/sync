package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest

/** All opened media uses a single aspect-preserving fit contract; cards may crop. */
internal val OpenedMediaScale = ContentScale.Fit

@Composable
internal fun FullFittedPhotoDialog(url: String, close: () -> Unit) {
    if (!url.startsWith("https://")) return
    val context = LocalContext.current
    val image = remember(context, url) {
        ImageRequest.Builder(context).data(url)
            .memoryCachePolicy(CachePolicy.DISABLED).diskCachePolicy(CachePolicy.DISABLED).build()
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
            AsyncImage(image, "الصورة كاملة", Modifier.fillMaxSize().padding(top = 52.dp, bottom = 12.dp),
                contentScale = OpenedMediaScale)
            IconButton(onClick = close, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                Icon(Icons.Rounded.Close, uiText(com.example.R.string.ui_close_photo), tint = Color.White)
            }
        }
    }
}

/** Preserve the existing thumbnail crop, unless the image is already opened. */
@Composable
internal fun OpenableFittedPhoto(url: String, modifier: Modifier, fittedInline: Boolean = false, onNaturalAspect:(Float)->Unit={}) {
    var opened by remember(url) { mutableStateOf(false) }
    ReferenceImage(url,
        if (url.startsWith("https://")) modifier.clickable { opened = true } else modifier,
        contentScale = if (fittedInline) OpenedMediaScale else ContentScale.Crop,onNaturalAspect=onNaturalAspect)
    if (opened) FullFittedPhotoDialog(url) { opened = false }
}
