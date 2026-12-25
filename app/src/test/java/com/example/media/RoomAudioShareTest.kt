package com.example.media

import org.junit.Assert.*
import org.junit.Test

class RoomAudioShareTest {
    private val pkg="com.aistudio.layalilounge.x9m4kp"
    private val send="android.intent.action.SEND"
    private fun allowed(action:String?=send,mime:String?="audio/wav",grant:Boolean=true,scheme:String?="content",
                        authority:String?="org.example.cooperating.audio",single:Boolean=true)=
        RoomAudioShares.validShape(action,mime,grant,scheme,authority,pkg,single,send)

    @Test fun onlySingleExplicitlyGrantedAudioUri(){
        assertTrue(allowed());assertTrue(allowed(mime="audio/*"))
        assertFalse(allowed(action="android.intent.action.SEND_MULTIPLE"))
        assertFalse(allowed(action="android.intent.action.VIEW"))
        assertFalse(allowed(mime="text/plain"));assertFalse(allowed(mime="*/*"))
        assertFalse(allowed(scheme="https"));assertFalse(allowed(scheme="file"))
        assertFalse(allowed(grant=false));assertFalse(allowed(single=false))
        assertFalse(allowed(authority=null));assertFalse(allowed(authority=pkg))
        assertFalse(allowed(authority="$pkg.publish.files"))
    }

    @Test fun registrationIsEphemeralAndPreviousDisposalCannotRemoveCurrent(){
        assertFalse(RoomAudioShares.hasRecipient())
        val a=RoomAudioShares.register{true}
        assertTrue(RoomAudioShares.hasRecipient())
        val b=RoomAudioShares.register{false}
        a.close();assertTrue(RoomAudioShares.hasRecipient())
        b.close();assertFalse(RoomAudioShares.hasRecipient())
    }
}
