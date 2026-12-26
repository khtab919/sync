package com.example.media

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class RoomAudioLibraryTest{
    private val app=ApplicationProvider.getApplicationContext<Application>()
    private val columns=arrayOf("_id","volume_name","title","_display_name","artist","album","duration",
        "_size","mime_type","is_music","is_drm","is_pending","is_trashed")
    private fun record(id:Long=1,title:String?="Synthetic tone",artist:String?="Synthetic artist",
                       album:String?="Synthetic album",size:Long?=4096L,mime:String="audio/wav",
                       music:Int=1,drm:Int?=0,pending:Int=0,trashed:Int=0,volume:String="external_primary")=
        arrayOf<Any?>(id,volume,title,"synthetic-test.wav",artist,album,65000L,size,mime,music,drm,pending,trashed)
    private fun cursor(vararg records:Array<Any?>)=MatrixCursor(columns).apply{records.forEach{addRow(it)}}
    @Test fun exactVersionPermissionAndBoundSearchParameters(){
        assertNull(RoomAudioLibrary.permissionFor(29))
        assertEquals(Manifest.permission.READ_EXTERNAL_STORAGE,RoomAudioLibrary.permissionFor(30))
        assertEquals(Manifest.permission.READ_EXTERNAL_STORAGE,RoomAudioLibrary.permissionFor(32))
        assertEquals(Manifest.permission.READ_MEDIA_AUDIO,RoomAudioLibrary.permissionFor(33))
        assertEquals(Manifest.permission.READ_MEDIA_AUDIO,RoomAudioLibrary.permissionFor(36))
        val input="a%_' OR 1=1"
        val q=RoomAudioLibrary.plan(input)
        assertFalse(q.selection.contains(input));assertTrue(q.selection.contains("is_drm = 0"))
        assertArrayEquals(arrayOf("audio/%","%a\\%\\_' OR 1=1%","%a\\%\\_' OR 1=1%","%a\\%\\_' OR 1=1%","%a\\%\\_' OR 1=1%"),q.args)
    }
    @Test fun cursorFiltersProtectedPendingTrashedNonMusicAndBoundsSelection(){
        val p=cursor(record(),record(2,drm=1),record(3,drm=null),record(4,pending=1),
            record(5,trashed=1),record(6,music=0),record(7,mime="video/mp4"),
            record(8,volume="internal"),record(9,size=RoomAudioShares.MAX_BYTES+1),
            record(10,size=null),record(11,title=null,artist="<unknown>",album=null)).use{RoomAudioLibrary.rows(it)}
        assertEquals(4,p.tracks.size)
        assertEquals("content://media/external_primary/audio/media/1",p.tracks[0].uri.toString())
        assertEquals("Synthetic album",p.tracks[0].album)
        assertEquals("1:05",audioDuration(p.tracks[0].durationMs))
        assertFalse(p.tracks[1].selectable);assertFalse(p.tracks[2].selectable)
        assertEquals("synthetic-test",p.tracks[3].title);assertNull(p.tracks[3].artist)
        assertFalse(RoomAudioLibrary.isLocalAudioUri(Uri.parse("https://example.invalid/audio")))
        assertFalse(RoomAudioLibrary.isLocalAudioUri(Uri.parse("content://media/internal/audio/media/1")))
        assertFalse(RoomAudioLibrary.isLocalAudioUri(Uri.parse("content://media/external_primary/video/media/1")))
        assertTrue(RoomAudioLibrary.isLocalAudioUri(p.tracks[0].uri))
        val truncated=cursor(record(),record(2)).use{RoomAudioLibrary.rows(it,limit=1)}
        assertTrue(truncated.truncated);assertEquals(1,truncated.tracks.size)
    }
    @Test fun actualResolverQueryOnlyAfterPermissionAndOnlyAudioCollection()=runBlocking {
        var calls=0;var lastArgs:Array<out String>?=null;var suppliedUri:Uri?=null
        val provider=object:ContentProvider(){
            override fun onCreate()=true
            override fun getType(uri:Uri)="audio/wav"
            override fun query(uri:Uri,p:Array<out String>?,s:String?,a:Array<out String>?,sort:String?):Cursor{
                calls++;lastArgs=a;suppliedUri=uri
                assertTrue(s?.contains("is_drm = 0")==true)
                return cursor(record())
            }
            override fun insert(uri:Uri,values:ContentValues?):Uri?=error("read only")
            override fun update(uri:Uri,values:ContentValues?,s:String?,a:Array<out String>?)=error("read only")
            override fun delete(uri:Uri,s:String?,a:Array<out String>?)=error("read only")
        }
        ShadowContentResolver.registerProviderInternal("media",provider)
        shadowOf(app).denyPermissions(Manifest.permission.READ_MEDIA_AUDIO)
        val denied=runCatching{RoomAudioLibrary.load(app,"TONE")}
        assertTrue(denied.isFailure);assertEquals(0,calls)
        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_AUDIO)
        val result=RoomAudioLibrary.load(app,"TONE")
        assertEquals(1,result.tracks.size);assertEquals(1,calls)
        assertEquals("content://media/external/audio/media",suppliedUri.toString())
        assertEquals("%TONE%",lastArgs?.get(1))
        shadowOf(app).denyPermissions(Manifest.permission.READ_MEDIA_AUDIO)
        assertNull(RoomAudioLibrary.revalidate(app,result.tracks.single()))
        assertEquals(1,calls)
    }
}
