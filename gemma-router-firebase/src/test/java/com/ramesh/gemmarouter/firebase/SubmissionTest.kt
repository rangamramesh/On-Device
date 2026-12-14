package com.ramesh.gemmarouter.firebase

import org.junit.Assert.assertEquals
import org.junit.Test

class SubmissionTest {
    @Test
    fun `submission holds the exact payload and its version only`() {
        val s = submission("{\"payloadVersion\":1}")
        assertEquals(setOf("payload", "payloadVersion"), s.keys)
        assertEquals("{\"payloadVersion\":1}", s["payload"])
        assertEquals(1, s["payloadVersion"])
    }

    @Test(expected = IllegalArgumentException::class)
    fun `oversized payloads are refused before upload`() {
        submission("x".repeat(MAX_PAYLOAD_CHARS + 1))
    }
}
