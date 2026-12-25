package com.example.media

import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class RoomAudioShareAndroidIntentTest{
    private val app=ApplicationProvider.getApplicationContext<Context>()
    private val uri=Uri.parse("content://org.example.synthetic.audio/tone")
    private fun context(granted:Boolean)=object:ContextWrapper(app){
        override fun checkUriPermission(uri:Uri,pid:Int,uid:Int,modeFlags:Int):Int =
            if(granted)PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
    }
    private fun share()=Intent(Intent.ACTION_SEND).setType("audio/wav")
        .putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply{
            clipData=ClipData.newRawUri("synthetic tone",uri)
        }
    @Test fun actualIntentParserAcceptsOnlyMatchingTemporaryUriGrant(){
        assertEquals(uri,RoomAudioShares.readRequest(context(true),share(),Intent.ACTION_SEND)?.uri)
        assertNull(RoomAudioShares.readRequest(context(false),share(),Intent.ACTION_SEND))
        assertNull(RoomAudioShares.readRequest(context(true),share().setFlags(0),Intent.ACTION_SEND))
        assertNull(RoomAudioShares.readRequest(context(true),share().setType("text/plain"),Intent.ACTION_SEND))
        assertNull(RoomAudioShares.readRequest(context(true),share().setAction(Intent.ACTION_SEND_MULTIPLE),Intent.ACTION_SEND))
        assertNull(RoomAudioShares.readRequest(context(true),share().apply{
            clipData=ClipData.newRawUri("other",Uri.parse("content://org.example.synthetic.audio/other"))
        },Intent.ACTION_SEND))
        assertNull(RoomAudioShares.readRequest(context(true),share().apply{
            clipData?.addItem(ClipData.Item(Uri.parse("content://org.example.synthetic.audio/other")))
        },Intent.ACTION_SEND))
    }
}
