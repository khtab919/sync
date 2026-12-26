package com.example.data.api

import org.junit.Assert.assertEquals
import org.junit.Test

class CallAvailabilityErrorTest {
    @Test fun onlyExplicitKnownCallSetup503IsPreserved() {
        assertEquals("calls_setup_required", httpApiErrorCode("/api/calls", 503, "calls_setup_required"))
        assertEquals("server_unavailable", httpApiErrorCode("/api/calls", 502, "calls_setup_required"))
        assertEquals("server_unavailable", httpApiErrorCode("/api/messages/1", 503, "calls_setup_required"))
        assertEquals("server_unavailable", httpApiErrorCode("/api/calls", 503, "arbitrary_server_text"))
        assertEquals("server_unavailable", httpApiErrorCode("/api/calls", 500, null))
        assertEquals("call_busy", httpApiErrorCode("/api/calls", 409, "call_busy"))
        assertEquals("server_error_404", httpApiErrorCode("/api/calls", 404, null))
    }
}
