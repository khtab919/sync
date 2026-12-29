package com.example.media

import com.example.ui.screens.uiText

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable internal fun RoomAudioSharePrompt(
    fileName:String,onPrepare:()->Unit,onCancel:()->Unit
){
    var rights by remember(fileName){mutableStateOf(false)}
    AlertDialog(
        onDismissRequest=onCancel,
        title={Text(uiText(com.example.R.string.ui_music_other_app))},
        text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
            Text(fileName,fontWeight=FontWeight.SemiBold)
            Text(uiText(com.example.R.string.ui_music_prepare_not_play))
            Text(uiText(com.example.R.string.ui_music_file_not_upload),style=MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth().toggleable(value=rights,role=Role.Checkbox,onValueChange={rights=it}),
                verticalAlignment=Alignment.CenterVertically){
                Checkbox(checked=rights,onCheckedChange=null)
                Text(uiText(com.example.R.string.ui_music_file_rights))
            }
        }},
        confirmButton={Button(enabled=rights,onClick=onPrepare){Text(uiText(com.example.R.string.ui_music_prepare_audio))}},
        dismissButton={TextButton(onClick=onCancel){Text(uiText(com.example.R.string.ui_cancel))}}
    )
}
