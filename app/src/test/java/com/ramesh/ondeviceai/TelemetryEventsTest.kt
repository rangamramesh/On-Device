package com.ramesh.ondeviceai

import com.ramesh.ondeviceai.telemetry.Events
import com.ramesh.ondeviceai.telemetry.ExitReasons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryEventsTest {

    @Test
    fun `only listed events and keys get through`() {
        assertNull(Events.params("chat_text", listOf("text" to "hello")))
        val p = Events.params(Events.ANSWER, listOf("source" to "ON_DEVICE", "has_image" to true, "prompt" to "my secret question", "reason" to null))
        assertEquals(listOf("source" to "ON_DEVICE", "has_image" to 1L), p)
    }

    @Test
    fun `texts become short safe codes, never paths`() {
        assertEquals("gemma3-1b-it-int4", Events.clean("/data/user/0/com.ramesh.ondeviceai/files/models/gemma3-1b/gemma3-1b-it-int4.litertlm"))
        assertEquals(40, Events.clean("x".repeat(200)).length)
        assertEquals("a_b_c", Events.clean("a b@c"))
    }

    @Test
    fun `crash reasons decide whether a model is paused`() {
        listOf(ExitReasons.LOW_MEMORY, ExitReasons.CRASH, ExitReasons.CRASH_NATIVE, ExitReasons.ANR, ExitReasons.SIGNALED)
            .forEach { assertTrue(ExitReasons.isCrash(it)) }
        listOf(ExitReasons.USER_REQUESTED, ExitReasons.USER_STOPPED, ExitReasons.EXIT_SELF, 16 /* package updated */)
            .forEach { assertFalse(ExitReasons.isCrash(it)) }
        assertEquals("low_memory", ExitReasons.name(ExitReasons.LOW_MEMORY))
    }

    @Test
    fun `crashes are left to Crashlytics, memory kills and freezes are reported by us`() {
        assertTrue(Events.isReportedExit(ExitReasons.LOW_MEMORY))
        assertTrue(Events.isReportedExit(ExitReasons.ANR))
        assertFalse(Events.isReportedExit(ExitReasons.CRASH)) // Crashlytics already reports it
        assertFalse(Events.isReportedExit(ExitReasons.USER_REQUESTED))
    }
}
