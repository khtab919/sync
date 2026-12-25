package com.example.media

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.annotation.MainThread
import androidx.core.content.IntentCompat
import com.example.MainActivity

/**
 * Explicit Sharesheet handoff of one readable audio document from a cooperating
 * application. No broad storage permission, recording, fetching, or persisted URI.
 * The receiving live room must separately verify rights and publish manually.
 */
internal data class RoomAudioShareRequest(val uri: Uri, val mime: String, val expiresAt: Long)
internal data class RoomAudioShareItem(val request: RoomAudioShareRequest, val displayName: String)

internal object RoomAudioShares {
    const val ACTION_FORWARD="com.example.relaxia.FORWARD_ROOM_AUDIO"
    const val MAX_BYTES=24L*1024*1024
    private const val VALID_MS=120_000L
    private var active: ((RoomAudioShareRequest)->Boolean)?=null

    fun validShape(action: String?,mime: String?,readGrant: Boolean,scheme: String?,authority: String?,
                   ownPackage: String,single: Boolean,expectedAction: String): Boolean =
        action==expectedAction&&mime?.startsWith("audio/")==true&&readGrant&&
            scheme=="content"&&!authority.isNullOrBlank()&&authority!=ownPackage&&
            !authority.startsWith("$ownPackage.")&&single

    fun readRequest(context: Context,intent: Intent,expectedAction: String): RoomAudioShareRequest? = runCatching {
        val uri=IntentCompat.getParcelableExtra(intent,Intent.EXTRA_STREAM,Uri::class.java)?:return@runCatching null
        val clip=intent.clipData
        val single=(clip==null||(clip.itemCount==1&&clip.getItemAt(0).uri==uri))&&(intent.data==null||intent.data==uri)
        if(!validShape(intent.action,intent.type,intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION!=0,
                uri.scheme,uri.authority,context.packageName,single,expectedAction))return@runCatching null
        if(context.checkUriPermission(uri,Process.myPid(),Process.myUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION)
            !=PackageManager.PERMISSION_GRANTED)return@runCatching null
        RoomAudioShareRequest(uri,intent.type!!,SystemClock.elapsedRealtime()+VALID_MS)
    }.getOrNull()

    /** Provider metadata and permission are checked on IO, again on consume. */
    fun validate(context: Context,request: RoomAudioShareRequest): RoomAudioShareItem? = runCatching {
        if(SystemClock.elapsedRealtime()>=request.expiresAt)return@runCatching null
        val uri=request.uri
        if(!validShape(Intent.ACTION_SEND,request.mime,true,uri.scheme,uri.authority,context.packageName,true,Intent.ACTION_SEND))
            return@runCatching null
        if(context.checkUriPermission(uri,Process.myPid(),Process.myUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION)
            !=PackageManager.PERMISSION_GRANTED)return@runCatching null
        val resolver=context.contentResolver
        val mime=resolver.getType(uri)
        if(mime?.startsWith("audio/")!=true||mime=="audio/*")return@runCatching null
        resolver.query(uri,arrayOf(OpenableColumns.SIZE,OpenableColumns.DISPLAY_NAME),null,null,null)?.use { cursor ->
            if(!cursor.moveToFirst())return@use null
            val sizeIndex=cursor.getColumnIndex(OpenableColumns.SIZE)
            val nameIndex=cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val size=if(sizeIndex>=0&&!cursor.isNull(sizeIndex))cursor.getLong(sizeIndex)else null
            if(size==null||size !in 1L..MAX_BYTES)return@use null
            val name=if(nameIndex>=0&&!cursor.isNull(nameIndex))cursor.getString(nameIndex)else ""
            val display=name.filterNot{Character.isISOControl(it)||Character.getType(it)==Character.FORMAT.toInt()}
                .take(80).ifBlank{"ملف صوتي من تطبيق آخر"}
            RoomAudioShareItem(request,display)
        }
    }.getOrNull()

    @MainThread fun register(listener: (RoomAudioShareRequest)->Boolean): AutoCloseable {
        active=listener
        return AutoCloseable { if(active===listener)active=null }
    }
    @MainThread fun hasRecipient(): Boolean=active!=null
    @MainThread fun acceptForward(context: Context,intent: Intent): Boolean {
        if(intent.action!=ACTION_FORWARD)return false
        val request=readRequest(context,intent,ACTION_FORWARD)
        if(request==null||active?.invoke(request)!=true)
            Toast.makeText(context,"افتح غرفة صوتية عامة باسمك ثم شارك ملفًا صوتيًا صالحًا.",Toast.LENGTH_LONG).show()
        return true
    }
}

/** Only visible in Android's audio Sharesheet. Forward one temporary grant to
 * the existing app task, then finish. Cold starts never queue a media request. */
class RoomAudioShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val request=RoomAudioShares.readRequest(this,intent,Intent.ACTION_SEND)
        if(request==null||!RoomAudioShares.hasRecipient()){
            Toast.makeText(this,"افتح غرفة صوتية عامة باسمك أولًا. لا يمكن مشاركة الروابط أو الملفات المحمية.",Toast.LENGTH_LONG).show()
            finish();return
        }
        val forward=Intent(this,MainActivity::class.java).setAction(RoomAudioShares.ACTION_FORWARD)
            .setType(request.mime).putExtra(Intent.EXTRA_STREAM,request.uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        forward.clipData=ClipData.newRawUri("audio",request.uri)
        try{startActivity(forward)}catch(_:Exception){
            Toast.makeText(this,"تعذّر فتح المشاركة الصوتية.",Toast.LENGTH_SHORT).show()
        }finally{finish()}
    }
}
