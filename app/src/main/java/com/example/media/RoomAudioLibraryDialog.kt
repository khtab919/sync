package com.example.media

import com.example.ui.screens.uiText

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.RelaxiaLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

internal sealed interface AudioLibraryState {
    data object Unsupported:AudioLibraryState
    data class PermissionNeeded(val denied:Boolean,val legacy:Boolean):AudioLibraryState
    data object Loading:AudioLibraryState
    data class Results(val page:AudioLibraryPage):AudioLibraryState
    data object Failed:AudioLibraryState
}

// Audio library stays dark, but uses the exact shared Relaxia color scheme,
 // typography, shapes and spacing rather than a competing palette.
@Composable internal fun RoomAudioLibraryTheme(content:@Composable ()->Unit){
    MyApplicationTheme(darkTheme=true,content=content)
}

internal fun audioDuration(ms:Long?):String =
    ms?.takeIf{it>0}?.let{String.format(Locale.ROOT,"%d:%02d",it/60000,(it/1000)%60)}?:"—"

/** Pure UI for real MediaStore state; selecting is not playing. */
@Composable internal fun RoomAudioLibraryContent(
    state:AudioLibraryState,search:String,onSearch:(String)->Unit,
    selecting:Boolean=false,selectionError:String="",onAllow:()->Unit,onSaf:()->Unit,onRetry:()->Unit,
    onSelect:(AudioLibraryTrack)->Unit,onDismiss:()->Unit,confirmRightsOnSelection:Boolean=true
){
    var selected by remember(search){mutableStateOf<AudioLibraryTrack?>(null)}
    val available=(state as? AudioLibraryState.Results)?.page?.tracks.orEmpty()
    val current=selected?.let{candidate->available.firstOrNull{it.uri==candidate.uri&&it.selectable}}
    var rights by remember(current?.uri){mutableStateOf(false)}
    LaunchedEffect(state){if(state !is AudioLibraryState.Results){selected=null;rights=false}}
    val colors=MaterialTheme.colorScheme
    val LibraryBackground=colors.surface
    val LibraryPanel=colors.surfaceVariant
    val LibraryBorder=colors.outlineVariant
    val LibraryAccent=colors.primary
    val LibraryText=colors.onSurface
    val LibrarySecondary=colors.onSurfaceVariant
    val focus=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    val scroll=rememberScrollState()
    val stateModifier=if(available.isEmpty())Modifier.verticalScroll(scroll)else Modifier
    Column(Modifier.fillMaxWidth().then(stateModifier).padding(RelaxiaLayout.rowInset),verticalArrangement=Arrangement.spacedBy(RelaxiaLayout.gap)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Surface(shape=RoundedCornerShape(RelaxiaLayout.fieldRadius),color=LibraryPanel){
                Icon(Icons.Rounded.MusicNote,null,Modifier.padding(12.dp).size(26.dp),tint=LibraryAccent)
            }
            Column(Modifier.weight(1f).padding(horizontal=12.dp)){
                Text(uiText(com.example.R.string.ui_music_library),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold,color=LibraryText)
                Text(uiText(com.example.R.string.ui_phone_tracks),style=MaterialTheme.typography.bodySmall,color=LibrarySecondary,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            IconButton(onClick=onDismiss){Icon(Icons.Rounded.Close, uiText(com.example.R.string.ui_music_library_close),tint=LibraryText)}
        }
        when(state){
            AudioLibraryState.Unsupported->{
                Text(uiText(com.example.R.string.ui_music_android_requirement),color=LibrarySecondary)
                Text(uiText(com.example.R.string.ui_music_pick_alternative),color=LibrarySecondary)
            }
            is AudioLibraryState.PermissionNeeded->{
                Text(if(state.denied)uiText(com.example.R.string.ui_music_permission_denied)
                    else "نحتاج إذن القراءة لعرض مقاطع الموسيقى على جهازك فقط.",color=LibraryText)
                if(state.legacy)Text(uiText(com.example.R.string.ui_music_permission_legacy),style=MaterialTheme.typography.bodySmall,color=LibrarySecondary)
                Button(onClick=onAllow,enabled=!selecting,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(RelaxiaLayout.fieldRadius)){
                    Text(uiText(com.example.R.string.ui_music_allow))
                }
            }
            AudioLibraryState.Failed->{
                Text(uiText(com.example.R.string.ui_music_read_error),color=LibraryText)
                OutlinedButton(onClick=onRetry,modifier=Modifier.fillMaxWidth()){Text(uiText(com.example.R.string.ui_retry))}
            }
            else->{
                OutlinedTextField(
                    value=search,onValueChange={onSearch(it.take(80));selected=null},
                    label={Text(uiText(com.example.R.string.ui_music_search),maxLines=1,overflow=TextOverflow.Ellipsis)},
                    leadingIcon={Icon(Icons.Rounded.Search,null)},
                    trailingIcon={if(search.isNotEmpty())IconButton(onClick={onSearch("");selected=null}){Icon(Icons.Rounded.Close, uiText(com.example.R.string.ui_clear_search))}},
                    singleLine=true,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(RelaxiaLayout.fieldRadius)
                )
                if(state==AudioLibraryState.Loading){
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        CircularProgressIndicator(Modifier.size(24.dp),strokeWidth=2.dp)
                        Text(uiText(com.example.R.string.ui_music_reading),color=LibrarySecondary)
                    }
                }else if(state is AudioLibraryState.Results){
                    val page=state.page
                    Text(if(page.tracks.isEmpty())uiText(com.example.R.string.ui_music_no_match)
                        else if(page.truncated)"أول ${page.tracks.size} نتيجة • ابحث باسم المقطع"
                        else "${page.tracks.size} مقطع",style=MaterialTheme.typography.bodySmall,color=LibrarySecondary)
                    if(page.tracks.isNotEmpty()){
                        LazyColumn(Modifier.weight(1f,fill=false),verticalArrangement=Arrangement.spacedBy(6.dp)){
                            items(page.tracks,key={it.uri.toString()}){track->
                                val isSelected=current?.uri==track.uri
                                Surface(
                                    shape=RoundedCornerShape(RelaxiaLayout.rowRadius),color=if(isSelected)LibraryPanel else LibraryBackground,
                                    border=BorderStroke(1.dp,if(isSelected)LibraryAccent else LibraryBorder),
                                    modifier=Modifier.fillMaxWidth().selectable(selected=isSelected,enabled=track.selectable&&!selecting,
                                        role=Role.RadioButton,onClick={focus.clearFocus();keyboard?.hide();selected=track;rights=false})
                                ){
                                    Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                        Box(Modifier.size(44.dp).background(LibraryPanel,CircleShape),contentAlignment=Alignment.Center){
                                            Icon(Icons.Rounded.MusicNote,null,tint=LibraryAccent,modifier=Modifier.size(23.dp))
                                        }
                                        Column(Modifier.weight(1f)){
                                            Text(track.title,color=LibraryText,maxLines=2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Medium)
                                            val meta=listOfNotNull(track.artist,track.album).distinct().joinToString(" · ")
                                            if(meta.isNotBlank())Text(meta,style=MaterialTheme.typography.bodySmall,color=LibrarySecondary,maxLines=2,overflow=TextOverflow.Ellipsis)
                                            if(!track.selectable)Text(uiText(com.example.R.string.ui_music_file_limit),style=MaterialTheme.typography.bodySmall,color=LibrarySecondary)
                                        }
                                        Text(audioDuration(track.durationMs),style=MaterialTheme.typography.labelMedium,color=LibrarySecondary)
                                        RadioButton(selected=isSelected,onClick=null,enabled=track.selectable)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if(current!=null){
            Text(current.title,fontWeight=FontWeight.SemiBold,color=LibraryText,maxLines=1,overflow=TextOverflow.Ellipsis)
            if(confirmRightsOnSelection){
                Row(Modifier.fillMaxWidth().toggleable(value=rights,role=Role.Checkbox,
                    enabled=!selecting,onValueChange={rights=it}),verticalAlignment=Alignment.CenterVertically){
                    Checkbox(checked=rights,onCheckedChange=null,enabled=!selecting)
                    Text(uiText(com.example.R.string.ui_music_rights),color=LibraryText,modifier=Modifier.weight(1f))
                }
            }else{
                Text(uiText(com.example.R.string.ui_music_rights_next),style=MaterialTheme.typography.bodySmall,color=LibrarySecondary)
            }
            Button(enabled=(!confirmRightsOnSelection||rights)&&!selecting,onClick={onSelect(current)},modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(RelaxiaLayout.fieldRadius)){
                Text(if(selecting)uiText(com.example.R.string.ui_music_prepare) else "اختيار المقطع")
            }
        }
        if(selectionError.isNotBlank())Text(selectionError,color=colors.error,style=MaterialTheme.typography.bodySmall)
        Text(uiText(com.example.R.string.ui_music_no_upload),style=MaterialTheme.typography.bodySmall,color=LibrarySecondary)
        OutlinedButton(onClick=onSaf,enabled=!selecting,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(RelaxiaLayout.fieldRadius)){
            Text(if(confirmRightsOnSelection)uiText(com.example.R.string.ui_music_choose_another)else"اختيار ملف غير موجود في المكتبة (بديل)")
        }
        if(current==null)Text(uiText(com.example.R.string.ui_music_share_other),style=MaterialTheme.typography.bodySmall,color=LibrarySecondary)
    }
}

/** Permission is only requested by the user's Allow button, never on mount. */
@Composable internal fun RoomAudioLibraryDialog(
    foreground:Boolean,canUse:()->Boolean,authorize:((()->Unit)->Unit),onChosen:(AudioLibraryTrack)->Unit,
    onSaf:()->Unit,onDismiss:()->Unit,confirmRightsOnSelection:Boolean=true
){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val permission=remember{RoomAudioLibrary.permissionFor(android.os.Build.VERSION.SDK_INT)}
    var granted by remember{mutableStateOf(RoomAudioLibrary.hasPermission(context))}
    var denied by remember{mutableStateOf(false)}
    var search by remember{mutableStateOf("")}
    var retry by remember{mutableIntStateOf(0)}
    var selecting by remember{mutableStateOf(false)}
    var permissionPending by remember{mutableStateOf(false)}
    var selectionError by remember{mutableStateOf("")}
    val currentAllowed by rememberUpdatedState(canUse)
    var result by remember{mutableStateOf<AudioLibraryState>(if(permission==null)AudioLibraryState.Unsupported else AudioLibraryState.Loading)}
    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){
        granted=RoomAudioLibrary.hasPermission(context);denied=!granted;permissionPending=false
    }
    LaunchedEffect(foreground){
        if(foreground)granted=RoomAudioLibrary.hasPermission(context)
        else result=AudioLibraryState.Loading
    }
    LaunchedEffect(foreground,granted,search,retry,denied){
        if(permission==null){result=AudioLibraryState.Unsupported;return@LaunchedEffect}
        if(!foreground||!currentAllowed()){result=AudioLibraryState.Loading;return@LaunchedEffect}
        if(!granted){result=AudioLibraryState.PermissionNeeded(denied,android.os.Build.VERSION.SDK_INT<33);return@LaunchedEffect}
        result=AudioLibraryState.Loading
        if(search.isNotBlank())delay(220)
        try{
            val page=RoomAudioLibrary.load(context,search)
            if(currentAllowed())result=AudioLibraryState.Results(page)
        }catch(e:CancellationException){throw e}
        catch(_:Exception){result=AudioLibraryState.Failed}
    }
    val maxHeight=(LocalConfiguration.current.screenHeightDp*0.86f).coerceIn(260f,640f).dp
    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false)){
        RoomAudioLibraryTheme{
            Surface(Modifier.fillMaxWidth().padding(RelaxiaLayout.rowInset).heightIn(max=maxHeight),shape=MaterialTheme.shapes.extraLarge,
                color=MaterialTheme.colorScheme.surface, border=BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant)){
                RoomAudioLibraryContent(result,search,onSearch={search=it;selectionError=""},selecting=selecting||permissionPending,selectionError=selectionError,
                    onAllow={
                        if(permission!=null&&foreground&&currentAllowed()&&!permissionPending){
                            permissionPending=true
                            authorize{
                                if(currentAllowed())try{request.launch(permission)}catch(_:Exception){permissionPending=false;denied=true}
                            }
                        }
                    },
                    onSaf=onSaf,onRetry={retry++},onDismiss=onDismiss,confirmRightsOnSelection=confirmRightsOnSelection,
                    onSelect={track->
                        if(!foreground||!currentAllowed()||selecting)return@RoomAudioLibraryContent
                        selecting=true;selectionError=""
                        scope.launch{
                            try{
                                val valid=RoomAudioLibrary.revalidate(context,track)
                                if(valid!=null&&currentAllowed())onChosen(valid)
                                else selectionError="الملف غير متاح أو تغيّر إذن القراءة."
                            }catch(e:CancellationException){throw e}
                            catch(_:Exception){selectionError="تعذّر فتح هذا المقطع. اختر ملفًا آخر."}
                            finally{selecting=false}
                        }
                    })
            }
        }
    }
}
