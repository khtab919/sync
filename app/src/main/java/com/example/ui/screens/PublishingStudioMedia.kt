package com.example.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.request.ImageRequest
import coil.request.CachePolicy
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.data.api.ApiException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.coroutines.coroutineContext

internal data class StudioMedia(val uri:String,val bytes:Long,val seconds:Long,val video:Boolean)

private fun studioDir(context:Context,account:Int,mode:String):File {
    require(account>0 && mode in setOf("photo","reel","service"))
    return File(context.filesDir,"publishing-private/$account/$mode").apply{mkdirs()}
}

internal fun discardStudioFile(context:Context,account:Int,mode:String,raw:String){
    if(raw.isBlank()||account<=0)return
    runCatching {
        val uri=Uri.parse(raw)
        if(uri.scheme!="file")return
        val file=File(uri.path ?: return).canonicalFile
        val dir=studioDir(context,account,mode).canonicalFile
        if(file.parentFile==dir && file.name.startsWith("source-"))file.delete()
    }
}

internal suspend fun importStudioFile(context:Context,account:Int,mode:String,source:Uri):StudioMedia = withContext(Dispatchers.IO){
    val reel=mode=="reel"
    val maximum=if(reel)96L*1024*1024 else 8L*1024*1024
    val file=File.createTempFile("source-",if(reel)".mp4" else ".img",studioDir(context,account,mode))
    try {
        var bytes=0L
        context.contentResolver.openInputStream(source)?.use{input->
            file.outputStream().use{output->
                val buffer=ByteArray(65536)
                while(true){
                    coroutineContext.ensureActive()
                    val n=input.read(buffer);if(n<0)break
                    bytes+=n; if(bytes>maximum)throw ApiException("file_too_large")
                    output.write(buffer,0,n)
                }
            }
        }?:throw ApiException("invalid_file")
        val info=inspectStudioFile(context,Uri.fromFile(file),reel)
        if(bytes<16 || info==null)throw ApiException("invalid_media")
        info
    }catch(e:Throwable){file.delete();throw e}
}

internal suspend fun inspectStudioFile(context:Context,uri:Uri,video:Boolean):StudioMedia?=withContext(Dispatchers.IO){
    try {
        coroutineContext.ensureActive()
        val size=context.contentResolver.openAssetFileDescriptor(uri,"r")?.use{it.length}?:-1
        if(size==0L || size>(if(video)96L*1024*1024 else 8L*1024*1024))return@withContext null
        if(video){
            val r=MediaMetadataRetriever()
            try{
                r.setDataSource(context,uri)
                val duration=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?:0L
                val mime=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE).orEmpty()
                val width=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()?:0
                val height=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()?:0
                if(duration<=0 || width<=0 || height<=0 || (mime.isNotBlank()&&!mime.contains("mp4",true)))null
                else StudioMedia(uri.toString(),size,(duration+999L)/1000L,true)
            }finally{r.release()}
        }else{
            val options=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            context.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,options)}
            if(options.outWidth<=0||options.outHeight<=0||options.outMimeType !in setOf("image/jpeg","image/png","image/webp"))null
            else StudioMedia(uri.toString(),size,0,false)
        }
    }catch(e:kotlinx.coroutines.CancellationException){throw e}
    catch(_:Exception){null}
}

internal suspend fun studioFrame(context:Context,uri:Uri,second:Float):Bitmap?=withContext(Dispatchers.IO){
    try{
        coroutineContext.ensureActive()
        val r=MediaMetadataRetriever()
        try{
            r.setDataSource(context,uri)
            val time=(second.coerceAtLeast(0f)*1_000_000L).toLong()
            val w=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()?:0
            val h=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()?:0
            if(w<=0||h<=0)return@withContext null
            val factor=minOf(1f,640f/maxOf(w,h))
            val targetW=(w*factor).toInt().coerceAtLeast(1);val targetH=(h*factor).toInt().coerceAtLeast(1)
            if(Build.VERSION.SDK_INT>=27)r.getScaledFrameAtTime(time,MediaMetadataRetriever.OPTION_CLOSEST,targetW,targetH)
            else if(w.toLong()*h>1920L*1080L)null else r.getFrameAtTime(time,MediaMetadataRetriever.OPTION_CLOSEST)?.let{b->
                if(b.width==targetW && b.height==targetH)b else Bitmap.createScaledBitmap(b,targetW,targetH,true).also{b.recycle()}
            }
        }finally{r.release()}
    }catch(e:kotlinx.coroutines.CancellationException){throw e}
    catch(_:Exception){null}
}

internal suspend fun writeStudioCover(context:Context,uri:Uri,second:Float):File=withContext(Dispatchers.IO){
    val bitmap=studioFrame(context,uri,second)?:throw ApiException("invalid_image")
    val file=File.createTempFile("relaxia-cover-",".jpg",context.cacheDir)
    try{
        file.outputStream().use{if(!bitmap.compress(Bitmap.CompressFormat.JPEG,88,it))throw ApiException("invalid_image")}
        file
    }catch(e:Throwable){file.delete();throw e}
}

internal fun studioTrimSeconds(seconds:Long,start:Int,end:Int):Pair<Int,Int>? {
    if(seconds<=0||start<0||end<0)return null
    if(start==0&&end==0)return 0 to 0
    // The existing API also accepts a positive start with end=0 (to the end).
    if(start>600||end>600||start.toLong()>=seconds||(end!=0&&(end<=start||end.toLong()>seconds)))return null
    return start to end
}
internal fun studioCoverSecond(seconds:Long,start:Int,end:Int,chosen:Float):Float {
    val a=start.coerceAtLeast(0).toFloat()
    val b=(if(end>0)end.toLong()else seconds).coerceAtLeast(start.toLong()).toFloat()
    return chosen.coerceIn(a,(b-.1f).coerceAtLeast(a))
}
internal fun studioTime(seconds:Long):String=(seconds.coerceAtLeast(0)/60).toString()+":"+(seconds.coerceAtLeast(0)%60).toString().padStart(2,'0')
internal fun studioFileMeta(info:StudioMedia?):String=if(info==null)"" else listOfNotNull(
    if(info.video)studioTime(info.seconds)else null,
    info.bytes.takeIf{it>=0}?.let{String.format(Locale.US,"%.1f MB",it/1048576.0)}
).joinToString(" · ")

@Composable
internal fun StudioLocalMedia(raw:String,reel:Boolean,frame:Bitmap?,modifier:Modifier=Modifier){
    Box(modifier.clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center){
        if(reel && frame!=null)Image(frame.asImageBitmap(),"غلاف الفيديو",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
        else if(!reel && raw.isNotBlank())AsyncImage(ImageRequest.Builder(LocalContext.current).data(Uri.parse(raw)).diskCachePolicy(CachePolicy.DISABLED).memoryCachePolicy(CachePolicy.DISABLED).build(),"معاينة الصورة",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
        else Text(if(reel)uiText(com.example.R.string.ui_preview_video) else "معاينة الصورة",color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A local publishing preview may auto-start once after the user's explicit
 * preview tap, but a delayed decoder callback must never start media after
 * the Activity has been paused or after a previous playback attempt. */
internal class StudioPreviewPlaybackGate(initiallyResumed:Boolean){
    private var resumed=initiallyResumed
    private var pendingAutoplay=true
    fun resume(){resumed=true}
    fun pause(){resumed=false;pendingAutoplay=false}
    fun prepared():Boolean {
        val start=resumed&&pendingAutoplay
        pendingAutoplay=false
        return start
    }
}

@Composable
internal fun StudioVideoPlayer(raw:String,start:Int,end:Int,modifier:Modifier=Modifier){
    val owner=LocalLifecycleOwner.current
    val gate=remember(raw,owner){StudioPreviewPlaybackGate(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
    var error by remember(raw,owner){mutableStateOf(false)}
    var player by remember(raw,owner){mutableStateOf<VideoView?>(null)}
    var mediaControls by remember(raw,owner){mutableStateOf<MediaController?>(null)}
    var prepared by remember(raw,owner){mutableStateOf(false)}
    val currentStart by rememberUpdatedState(start)
    DisposableEffect(owner,gate){
        val observer=LifecycleEventObserver{_,event->
            when(event){
                Lifecycle.Event.ON_RESUME->gate.resume()
                Lifecycle.Event.ON_PAUSE,Lifecycle.Event.ON_STOP->{
                    gate.pause()
                    player?.pause()
                    mediaControls?.hide()
                }
                else->Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose{
            owner.lifecycle.removeObserver(observer)
            gate.pause()
            player?.pause()
            mediaControls?.hide()
        }
    }
    if(error)Text(uiText(com.example.R.string.ui_studio_preview_error),color=MaterialTheme.colorScheme.error)
    // A changed draft must not retain the old AndroidView or decoder.
    key(raw,owner){
        AndroidView(factory={ctx->VideoView(ctx).apply{
            val controls=MediaController(ctx);controls.setAnchorView(this);setMediaController(controls)
            mediaControls=controls
            setOnPreparedListener{
                prepared=true
                seekTo(currentStart.coerceIn(0,600)*1000)
                if(gate.prepared()){this@apply.start();controls.show()}
            }
            setOnErrorListener{_,_,_->error=true;prepared=false;true}
            setVideoURI(Uri.parse(raw));player=this
        }},modifier=modifier,onReset=null,onRelease={
            // Ignore delayed native callbacks from a released preview; hide any overlay.
            it.setOnPreparedListener(null);it.setOnErrorListener(null)
            val wasCurrent=player===it
            if(wasCurrent){mediaControls?.hide();mediaControls=null;player=null;prepared=false}
            it.stopPlayback()
        })
    }
    LaunchedEffect(player,start,end,prepared){
        val view=player ?: return@LaunchedEffect
        if(!prepared)return@LaunchedEffect
        while(true){
            kotlinx.coroutines.delay(250L)
            if(end>0 && view.currentPosition>=end.coerceIn(0,600)*1000){view.pause();view.seekTo(start.coerceIn(0,600)*1000)}
        }
    }
}

/** Fail closed on damaged saved create payloads. A retry keeps the exact body;
 * do not permit a paid/private cover or a paid/private booking reel. */
internal fun studioPendingCreateValid(mode:String,body:org.json.JSONObject):Boolean {
    fun id(name:String)=publicationMediaReady(org.json.JSONObject().put("id",body.optString(name)))
    if(body.opt("owner_only") !is Boolean||body.opt("comments_allowed") !is Boolean)return false
    val price=body.opt("price_cents") as? Int ?: return false
    if(mode=="service")return id("publish_key")&&id("image_id")&&price>0&&
        price<=1000000&&body.opt("title") is String&&body.optString("title").length in 3..150&&body.opt("description") is String&&body.optString("description").length in 10..600&&
        body.optString("category") in setOf("خدمة","جلسة","منتج")&&
        body.optInt("duration_minutes") in 1..1440&&body.optString("terms").length<=600
    if(mode !in setOf("photo","reel")||!id("media_id")||price !in 0..1000000||
        body.opt("caption") !is String||body.optString("caption").length>500)return false
    val cover=body.optString("cover_id")
    if(cover.isNotBlank()&&(mode!="reel"||price>0||body.optBoolean("owner_only")||!id("cover_id")))return false
    if(body.has("booking_service_id")&&(mode!="reel"||price!=0||body.optBoolean("owner_only")||body.positiveServerId("booking_service_id")==null))return false
    return true
}
