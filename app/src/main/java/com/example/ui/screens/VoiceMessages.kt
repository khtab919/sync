package com.example.ui.screens

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription

internal class VoicePlayback(private val context:Context) {
    var url by mutableStateOf("");private set
    var playing by mutableStateOf(false);private set
    var loading by mutableStateOf(false);private set
    var position by mutableIntStateOf(0);private set
    var duration by mutableIntStateOf(0);private set
    var error by mutableStateOf("");private set
    private var player:MediaPlayer?=null
    fun identity(source:String):String=source.substringBefore('?')
    fun toggle(source:String,messageKey:String=""){
        val key=messageKey.ifBlank{identity(source)}
        if(key==url&&loading)return
        if(key==url&&player!=null&&!loading){if(playing){player?.pause();playing=false}else{player?.start();playing=true};return}
        close();url=key;loading=true;error=""
        runCatching { MediaPlayer().also{p->player=p;p.setDataSource(context,Uri.parse(source));p.setOnPreparedListener{duration=it.duration;loading=false;playing=true;it.start()};p.setOnCompletionListener{playing=false;position=0;it.seekTo(0)};p.setOnErrorListener{mp,_,_->mp.release();player=null;loading=false;playing=false;error="تعذّر التشغيل. اضغط لإعادة المحاولة.";true};p.prepareAsync()} }.onFailure{close();url=key;error="تعذّر تحميل التسجيل."}
    }
    fun tick(){if(playing)position=runCatching{player?.currentPosition?:0}.getOrDefault(0)}
    fun seek(value:Int){player?.seekTo(value);position=value}
    fun pause(){runCatching{player?.pause()};playing=false}
    fun close(){runCatching{player?.release()};player=null;playing=false;loading=false;position=0;duration=0}
}
internal val LocalVoicePlayback=staticCompositionLocalOf<VoicePlayback?>{null}

@Composable
internal fun VoiceMessage(url:String,messageKey:String="") {
    val context=LocalContext.current
    val own=remember{VoicePlayback(context)}
    val shared=LocalVoicePlayback.current
    val controller=shared?:own
    val identity=messageKey.ifBlank{controller.identity(url)}
    val active=controller.url==identity
    val envelope by produceState<AudioEnvelope?>(null,identity){value=withContext(Dispatchers.IO){decodeAudioEnvelope(context,url)}}
    DisposableEffect(Unit){onDispose{own.close()}}
    LaunchedEffect(controller,controller.playing){if(shared==null)while(controller.playing){controller.tick();delay(200)}}
    Column(Modifier.widthIn(min=205.dp,max=255.dp)) {
        CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
            Row(verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                FilledIconButton({controller.toggle(url,identity)}, modifier=Modifier.size(42.dp), shape=androidx.compose.foundation.shape.CircleShape,
                    colors=IconButtonDefaults.filledIconButtonColors(containerColor=LocalContentColor.current.copy(alpha=.16f),contentColor=LocalContentColor.current)) {
                    if(active&&controller.loading) CircularProgressIndicator(Modifier.size(20.dp),strokeWidth=2.dp,color=LocalContentColor.current)
                    else Icon(if(active&&controller.playing)Icons.Rounded.Pause else Icons.Rounded.PlayArrow,"تشغيل أو إيقاف الرسالة الصوتية",Modifier.size(28.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(uiText(com.example.R.string.ui_voice_message),style=MaterialTheme.typography.labelSmall)
                    val progress=if(active&&controller.duration>0)controller.position.toFloat()/controller.duration else 0f
                    val tint=LocalContentColor.current
                    Canvas(Modifier.fillMaxWidth().height(32.dp).semantics{contentDescription="موجة التسجيل الصوتي"}.pointerInput(identity,active,controller.duration){detectTapGestures { point -> if(active&&controller.duration>0)controller.seek((point.x/size.width*controller.duration).toInt().coerceIn(0,controller.duration)) }}) {
                        val values=envelope?.peaks
                        if(values!=null) values.forEachIndexed { i, amplitude ->
                            val x=(i+.5f)*size.width/values.size
                            val height=(size.height*.43f*amplitude).coerceAtLeast(1.dp.toPx())
                            drawLine(tint.copy(alpha=if(i.toFloat()/values.size<=progress)1f else .35f),Offset(x,size.height/2-height),Offset(x,size.height/2+height),strokeWidth=2.dp.toPx(),cap=StrokeCap.Round)
                        } else drawLine(tint.copy(alpha=.3f),Offset(0f,size.height/2),Offset(size.width,size.height/2),strokeWidth=2.dp.toPx())
                    }
                }
                val value=if(active)if(controller.playing)controller.position else controller.duration else envelope?.durationMs?:0
                Text(if(active||envelope!=null)"${value/60000}:${((value/1000)%60).toString().padStart(2,'0')}"else"تشغيل",style=MaterialTheme.typography.labelSmall)
            }
        }
        if(active&&controller.error.isNotBlank()) Text(controller.error,style=MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun RecordingIndicator(seconds:Int,amplitude:Float, samples:List<Float> = emptyList(), paused:Boolean=false){
    val color=MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Icon(if(paused)Icons.Rounded.Pause else Icons.Rounded.Mic,if(paused)"التسجيل متوقف مؤقتًا"else"جارٍ تسجيل الصوت",tint=color)
        Text("${seconds/60}:${(seconds%60).toString().padStart(2,'0')}")
        Canvas(Modifier.weight(1f).height(30.dp)){
            val center=size.height/2
            val history=samples.takeLast(40)
            history.forEachIndexed { i, peak -> val x=(i+.5f)*size.width/40;val h=(peak.coerceIn(0f,1f)*center).coerceAtLeast(1.dp.toPx());drawLine(color,Offset(x,center-h),Offset(x,center+h),strokeWidth=3.dp.toPx(),cap=StrokeCap.Round) }
        }
        Text(uiText(com.example.R.string.ui_voice_max_length),style=MaterialTheme.typography.labelSmall)
    }
}
