package com.example.ui.screens
import org.junit.Assert.*
import org.junit.Test
class RoomAudioPickerTest {
    @Test fun directLibraryRequiresBothNewServerContractAndEligibleAndroidVersion() {
        assertFalse(roomAudioDirectLibraryAllowed(true,29))
        assertFalse(roomAudioDirectLibraryAllowed(false,35))
        assertTrue(roomAudioDirectLibraryAllowed(true,30))
        assertTrue(roomAudioDirectLibraryAllowed(true,35))
        assertEquals(RoomAudioChooserContract.DENIED,roomAudioChooserContract(null,true))
        assertEquals(RoomAudioChooserContract.DENIED,roomAudioChooserContract("true",true))
        assertEquals(RoomAudioChooserContract.DENIED,roomAudioChooserContract("\"direct-v1\"",false))
        assertEquals(RoomAudioChooserContract.LEGACY,roomAudioChooserContract("\"legacy-v1\"",true))
        assertEquals(RoomAudioChooserContract.DIRECT,roomAudioChooserContract("\"direct-v1\"",true))
    }
    @Test fun onlyEnabledTrustedSingleAudioFileChooser() {
        assertTrue(roomAudioChooserAllowed(true,true,arrayOf("audio/*"),true,false))
        for(input in listOf(arrayOf("*/*"),arrayOf("audio/*,image/*"),emptyArray<String>()))
            assertFalse(roomAudioChooserAllowed(true,true,input,true,false))
        assertFalse(roomAudioChooserAllowed(false,true,arrayOf("audio/*"),true,false))
        assertFalse(roomAudioChooserAllowed(true,false,arrayOf("audio/*"),true,false))
        assertFalse(roomAudioChooserAllowed(true,true,arrayOf("audio/*"),false,false))
        assertFalse(roomAudioChooserAllowed(true,true,arrayOf("audio/*"),true,true))
    }
    @Test fun onlyGrantedBoundedContentDocumentNotOwnProvider() {
        val pkg="com.aistudio.layalilounge.x9m4kp"
        fun allowed(s:String?="content",a:String?="com.android.externalstorage.documents",mime:String?="audio/wav",size:Long?=1024L,grant:Boolean=true)=
            roomAudioDocumentAllowed(s,a,mime,size,grant,pkg)
        assertTrue(allowed());assertTrue(allowed(size=ROOM_AUDIO_MAX_BYTES))
        assertFalse(allowed(s="file"));assertFalse(allowed(s="https"))
        assertFalse(allowed(a=pkg));assertFalse(allowed(a="$pkg.fileprovider"));assertFalse(allowed(a=null))
        assertFalse(allowed(mime="application/octet-stream"));assertFalse(allowed(size=null))
        assertFalse(allowed(size=0L));assertFalse(allowed(size=ROOM_AUDIO_MAX_BYTES+1));assertFalse(allowed(grant=false))
    }
}
