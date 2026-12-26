package com.example.ui.screens

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class ConversationSearchIdentityTest {
    private fun row(name:String="نور", publicId:String="23456") = JSONObject()
        .put("id",8).put("display_name",name).put("public_id",publicId)
        .put("username","member_deadbeefdeadbeef").put("last_message","secret conversation")

    @Test fun visibleNameAndArabicDigitsMatch() {
        val peer=row()
        assertTrue(conversationMatches(peer," نور "))
        assertTrue(conversationMatches(peer,"٢٣٤٥٦"))
        assertTrue(conversationMatches(peer,"345"))
        assertTrue(conversationMatches(peer,""))
        assertFalse(conversationMatches(peer,"8"))
    }
    @Test fun hiddenHandleAndMessageBodyNeverMatch() {
        assertFalse(conversationMatches(row(),"member"))
        assertFalse(conversationMatches(row(),"secret"))
        assertFalse(conversationMatches(row("member_deadbeefdeadbeef"),"deadbeef"))
        assertTrue(conversationMatches(row("member_deadbeefdeadbeef"),"23456"))
        assertFalse(conversationMatches(row("نور","0"),"0"))
    }
    @Test fun onlyExactPublicIdsNormalizeArabicAndPersianDigits() {
        assertEquals("23456", normalizeTypedPublicId("٢٣٤٥٦"))
        assertEquals("23456", normalizeTypedPublicId("۲۳۴۵۶"))
        assertEquals("23456", publicAccountSearchTerm(" ٢٣٤٥٦ "))
        assertEquals("نور ٢٣٤٥٦", publicAccountSearchTerm("نور ٢٣٤٥٦"))
        assertEquals("@٢٣٤٥٦", publicAccountSearchTerm("@٢٣٤٥٦"))
        assertEquals("", normalizeTypedPublicId("٠٢٣٤٥"))
        assertEquals("", normalizeTypedPublicId("٢٣٤٥"))
        assertEquals("", normalizeTypedPublicId("٢٣٤٥٦x"))
        assertEquals("", publicAccountId("٢٣٤٥٦")) // canonical server value stays strict
    }

    @Test fun exactConfirmedPeerOnlyNotSelfOrPublicNumber() {
        assertEquals(8, confirmedConversationPeer(row(),8,5))
        assertNull(confirmedConversationPeer(row(),23456,5))
        assertNull(confirmedConversationPeer(row(),8,8))
        assertNull(confirmedConversationPeer(row(),8,0))
        assertNull(confirmedConversationPeer(null,8,5))
        assertNull(confirmedConversationPeer(row().put("id",8.9),8,5))
    }
}
