package com.example.media

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class AudioLibraryTrack(
    val uri:Uri,val title:String,val artist:String?,val album:String?,val durationMs:Long?,val bytes:Long?
){
    val selectable:Boolean get()=bytes!=null&&bytes in 1L..RoomAudioShares.MAX_BYTES
}
internal data class AudioLibraryPage(val tracks:List<AudioLibraryTrack>,val truncated:Boolean)
internal data class AudioLibraryQuery(val selection:String,val args:Array<String>)

/** Read-only OS-indexed MUSIC collection. No paths, arbitrary app storage,
 * audio recording, DRM decoding, server upload or retained library index. */
internal object RoomAudioLibrary {
    const val MAX_RESULTS=300
    // IS_DRM is public starting API 30. Older phones use the existing scoped
    // system document picker instead of querying unavailable DRM metadata.
    fun permissionFor(sdk:Int):String?=when{
        sdk>=33->Manifest.permission.READ_MEDIA_AUDIO
        sdk>=30->Manifest.permission.READ_EXTERNAL_STORAGE
        else->null
    }
    fun hasPermission(context:Context,sdk:Int=Build.VERSION.SDK_INT):Boolean =
        permissionFor(sdk)?.let{ContextCompat.checkSelfPermission(context,it)==PackageManager.PERMISSION_GRANTED}==true

    private val projection=arrayOf(
        MediaStore.Audio.Media._ID,MediaStore.MediaColumns.VOLUME_NAME,MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.DISPLAY_NAME,MediaStore.Audio.Media.ARTIST,MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.DURATION,MediaStore.MediaColumns.SIZE,MediaStore.MediaColumns.MIME_TYPE,
        MediaStore.Audio.Media.IS_MUSIC,MediaStore.MediaColumns.IS_DRM,MediaStore.MediaColumns.IS_PENDING,
        MediaStore.MediaColumns.IS_TRASHED
    )
    private const val baseSelection="is_music != 0 AND is_drm = 0 AND is_pending = 0 AND is_trashed = 0 AND mime_type LIKE ?"
    private fun escapeLike(input:String)=input.replace("\\","\\\\").replace("%","\\%").replace("_","\\_")
    fun plan(search:String):AudioLibraryQuery {
        val clean=search.trim().take(80)
        if(clean.isEmpty())return AudioLibraryQuery(baseSelection,arrayOf("audio/%"))
        val term="%"+escapeLike(clean)+"%"
        return AudioLibraryQuery(
            baseSelection+" AND (title LIKE ? ESCAPE '\\' OR _display_name LIKE ? ESCAPE '\\' OR artist LIKE ? ESCAPE '\\' OR album LIKE ? ESCAPE '\\')",
            arrayOf("audio/%",term,term,term,term)
        )
    }
    private fun Cursor.string(name:String):String?=getColumnIndex(name).let{if(it>=0&&!isNull(it))getString(it)else null}
    private fun Cursor.number(name:String):Long?=getColumnIndex(name).let{if(it>=0&&!isNull(it))getLong(it)else null}
    private fun cleanText(text:String?):String?=text?.filterNot{
        Character.isISOControl(it)||Character.getType(it)==Character.FORMAT.toInt()
    }?.trim()?.take(100)?.takeUnless{it.isBlank()||it=="<unknown>"}
    fun isLocalAudioUri(uri:Uri):Boolean {
        val s=uri.pathSegments
        return uri.scheme=="content"&&uri.authority==MediaStore.AUTHORITY&&s.size==4&&
            validVolume(s[0])&&s[1]=="audio"&&s[2]=="media"&&(s[3].toLongOrNull()?:0)>0
    }
    private fun validVolume(volume:String)=volume.matches(Regex("[a-zA-Z0-9_-]{1,64}"))&&volume!="internal"
    private fun isPlainAudio(mime:String?)=mime?.startsWith("audio/")==true&&mime!="audio/*"
    internal fun row(cursor:Cursor):AudioLibraryTrack?{
        val id=cursor.number(MediaStore.Audio.Media._ID)?:return null
        val volume=cursor.string(MediaStore.MediaColumns.VOLUME_NAME)?:return null
        if(id<=0||!validVolume(volume)||cursor.number(MediaStore.Audio.Media.IS_MUSIC)?.let{it!=0L}!=true||
            cursor.number(MediaStore.MediaColumns.IS_DRM)!=0L||
            cursor.number(MediaStore.MediaColumns.IS_PENDING)!=0L||
            cursor.number(MediaStore.MediaColumns.IS_TRASHED)!=0L||
            !isPlainAudio(cursor.string(MediaStore.MediaColumns.MIME_TYPE)))return null
        val uri=ContentUris.withAppendedId(MediaStore.Audio.Media.getContentUri(volume),id)
        val title=cleanText(cursor.string(MediaStore.Audio.Media.TITLE))
            ?:cleanText(cursor.string(MediaStore.Audio.Media.DISPLAY_NAME)?.substringBeforeLast('.'))
            ?:"مقطع صوتي"
        return AudioLibraryTrack(uri,title,cleanText(cursor.string(MediaStore.Audio.Media.ARTIST)),
            cleanText(cursor.string(MediaStore.Audio.Media.ALBUM)),
            cursor.number(MediaStore.Audio.Media.DURATION)?.takeIf{it>0},cursor.number(MediaStore.MediaColumns.SIZE))
    }
    internal fun rows(cursor:Cursor,limit:Int=MAX_RESULTS):AudioLibraryPage{
        val tracks=ArrayList<AudioLibraryTrack>()
        while(cursor.moveToNext()){
            val entry=row(cursor)?:continue
            if(tracks.size>=limit)return AudioLibraryPage(tracks,true)
            tracks.add(entry)
        }
        return AudioLibraryPage(tracks,false)
    }
    // Cancel an outstanding provider query if the dialog/room closes or search changes.
    private suspend fun <T> io(block:(CancellationSignal)->T):T=suspendCancellableCoroutine { cont->
        val signal=CancellationSignal()
        cont.invokeOnCancellation{signal.cancel()}
        Dispatchers.IO.dispatch(cont.context,Runnable {
            if(!cont.isActive)return@Runnable
            try{val result=block(signal);if(cont.isActive)cont.resume(result)}
            catch(e:Exception){if(cont.isActive)cont.resumeWithException(e)}
        })
    }
    suspend fun load(context:Context,search:String):AudioLibraryPage=io { signal->
        check(hasPermission(context))
        val q=plan(search)
        val uri=MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        context.contentResolver.query(uri,projection,q.selection,q.args,"title ASC, _id ASC",signal)
            ?.use{rows(it)}?:AudioLibraryPage(emptyList(),false)
    }
    /** Re-read only the selected entry: no URI is returned on a revoked grant,
     * changed classification, inaccessible file or stale/out-of-limit size. */
    suspend fun revalidate(context:Context,track:AudioLibraryTrack):AudioLibraryTrack?=io { signal->
        if(!hasPermission(context)||!isLocalAudioUri(track.uri)||!track.selectable)return@io null
        val resolver=context.contentResolver
        val current=resolver.query(track.uri,projection,null,null,null,signal)?.use{
            if(it.moveToFirst())row(it)else null
        }?:return@io null
        if(current.uri!=track.uri||!current.selectable||!isPlainAudio(resolver.getType(current.uri)))return@io null
        // Verify a readable descriptor without reading or persisting audio bytes.
        val readable=resolver.openFileDescriptor(current.uri,"r",signal)?.use{
            val actual=it.statSize
            actual<0||actual in 1L..RoomAudioShares.MAX_BYTES
        }?:false
        current.takeIf{readable&&hasPermission(context)}
    }
}
