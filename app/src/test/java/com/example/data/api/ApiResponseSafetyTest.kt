package com.example.data.api

import java.io.ByteArrayInputStream
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class ApiResponseSafetyTest {
    private fun bytes(value:String) = ByteArrayInputStream(value.toByteArray(Charsets.UTF_8))

    @Test fun validResponseAtLimitIsAccepted() {
        val json="{\"ok\":true}"
        assertTrue(readApiResponseJson(bytes(json),200,json.toByteArray().size).getBoolean("ok"))
    }

    @Test fun malformedSuccessNeverBecomesAnEmptySuccessfulObject() {
        listOf("", "<html>proxy response</html>", "[]", "{").forEach {
            try {
                readApiResponseJson(bytes(it),200)
                fail("Malformed successful response must fail")
            } catch (error:ApiException) {
                assertEquals("server_unavailable",error.code)
            }
        }
    }

    @Test fun oversizedSuccessFailsAndMalformedErrorUsesHttpStatus() {
        try {
            readApiResponseJson(bytes("{\"ok\":true}"),200,8)
            fail("Oversized success must fail")
        } catch(error:ApiException) {
            assertEquals("server_unavailable",error.code)
        }
        val error=readApiResponseJson(bytes("proxy error"),401,4)
        assertEquals(0,error.length())
        assertEquals("server_error_401",httpApiErrorCode("/api/me",401,error.optString("error","server_error_401")))
        val known=readApiResponseJson(bytes("{\"error\":\"calls_setup_required\"}"),503)
        assertEquals("calls_setup_required",httpApiErrorCode("/api/calls",503,known.optString("error")))
    }
}
