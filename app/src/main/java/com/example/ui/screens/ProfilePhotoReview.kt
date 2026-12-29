package com.example.ui.screens

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

/** A local preview only. Upload is owned by the explicit decision callback. */
@Composable
internal fun LocalAvatarReviewDialog(uri: Uri, onCancel: () -> Unit, onConfirm: () -> Unit) {
    var ready by remember(uri) { mutableStateOf(false) }
    var failed by remember(uri) { mutableStateOf(false) }
    ProfilePhotoDecisionDialog(deleting=false, ready=ready, onCancel=onCancel,onConfirm=onConfirm) {
        Box(Modifier.fillMaxWidth().heightIn(min=112.dp,max=180.dp).clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center) {
            AsyncImage(model=uri, contentDescription="معاينة الصورة المختارة",modifier=Modifier.fillMaxSize(),
                contentScale=ContentScale.Fit,
                onLoading={ready=false;failed=false},onSuccess={ready=true;failed=false},onError={ready=false;failed=true})
            if(failed)Icon(Icons.Rounded.BrokenImage,null,tint=MaterialTheme.colorScheme.onErrorContainer)
            else if(!ready)CircularProgressIndicator(Modifier.size(28.dp))
        }
        Text(if(failed)uiText(com.example.R.string.ui_profile_photo_error) else if(!ready)"جارٍ تجهيز المعاينة…" else "تظهر الصورة داخل الإطار بعد حفظها.",
            style=MaterialTheme.typography.bodySmall, textAlign=TextAlign.Center,
            modifier=Modifier.fillMaxWidth().semantics{liveRegion=LiveRegionMode.Polite})
    }
}

@Composable
internal fun ProfilePhotoDecisionDialog(deleting:Boolean, ready:Boolean,onCancel:()->Unit,onConfirm:()->Unit,
    preview: @Composable ColumnScope.()->Unit = {}) {
    AlertDialog(onDismissRequest=onCancel,
        title={Text(if(deleting)uiText(com.example.R.string.ui_profile_photo_delete_confirm) else "معاينة صورة الملف")},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if(!deleting)preview()
            Text(if(deleting)uiText(com.example.R.string.ui_profile_photo_remove_note) else "لن تُرفع الصورة إلى الخادم حتى تضغط تأكيد الصورة.",
                style=MaterialTheme.typography.bodyMedium)
        }},
        confirmButton={TextButton(onClick=onConfirm,enabled=ready){Text(if(deleting)uiText(com.example.R.string.ui_delete_confirm) else "تأكيد الصورة")}},
        dismissButton={TextButton(onClick=onCancel){Text(uiText(com.example.R.string.ui_cancel))}})
}
