package com.ramesh.ondeviceai

import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.models.KeyValueStore
import com.ramesh.ondeviceai.background.BackgroundPlan
import com.ramesh.ondeviceai.background.BackgroundStore
import com.ramesh.ondeviceai.background.RoundState
import com.ramesh.ondeviceai.ui.components.shareQuestionText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundPlanTest {

    private class MapStore : KeyValueStore {
        val m = mutableMapOf<String, String>()
        override fun get(key: String) = m[key]
        override fun put(key: String, value: String?) { if (value == null) m.remove(key) else m[key] = value }
    }

    private val day = 24L * 60 * 60 * 1000

    @Test
    fun `measures CPU then GPU, then stops until something changes`() {
        var r = BackgroundPlan.current(RoundState(null, 0, emptySet(), 0), "model|app-1|android", nowMs = 100 * day)
        assertEquals(ComputeBackend.CPU, BackgroundPlan.next(r, gpuUsable = true))
        r = r.finish(ComputeBackend.CPU)
        assertEquals(ComputeBackend.GPU, BackgroundPlan.next(r, gpuUsable = true))
        r = r.finish(ComputeBackend.GPU)
        assertNull(BackgroundPlan.next(r, gpuUsable = true))

        // Same model, app and Android a week later: nothing to do
        assertNull(BackgroundPlan.next(BackgroundPlan.current(r, "model|app-1|android", 107 * day), true))
        // App updated: measure again
        assertEquals(ComputeBackend.CPU, BackgroundPlan.next(BackgroundPlan.current(r, "model|app-2|android", 107 * day), true))
        // Over 30 days old: measure again
        assertEquals(ComputeBackend.CPU, BackgroundPlan.next(BackgroundPlan.current(r, "model|app-1|android", 131 * day), true))
    }

    @Test
    fun `no GPU run where the GPU isn't usable`() {
        val r = RoundState("fp", 0, setOf(ComputeBackend.CPU), 0)
        assertNull(BackgroundPlan.next(r, gpuUsable = false))
    }

    @Test
    fun `finishing a backend resets the attempt count`() {
        assertEquals(0, RoundState("fp", 0, emptySet(), 3).finish(ComputeBackend.CPU).attempts)
    }

    @Test
    fun `background is on by default and the round survives a restart`() {
        val kv = MapStore()
        val store = BackgroundStore(kv)
        assertTrue(store.enabled)
        assertFalse(store.consentAsked)
        store.enabled = false
        assertFalse(BackgroundStore(kv).enabled)

        store.setRound("/data/models/gemma3-1b/a.litertlm", RoundState("fp", 42, setOf(ComputeBackend.CPU, ComputeBackend.GPU), 2))
        assertEquals(RoundState("fp", 42, setOf(ComputeBackend.CPU, ComputeBackend.GPU), 2), BackgroundStore(kv).round("/data/models/gemma3-1b/a.litertlm"))
        // Another model has its own progress
        assertEquals(emptySet<ComputeBackend>(), BackgroundStore(kv).round("/data/models/gemma-4-e2b/b.litertlm").done)
        store.priorityModelPath = "/data/models/gemma-4-e2b/b.litertlm"
        assertEquals("/data/models/gemma-4-e2b/b.litertlm", BackgroundStore(kv).priorityModelPath)
    }

    @Test
    fun `share question speaks in words, not tokens`() {
        assertEquals(23, BackgroundPlan.wordsPerSecond(30.8))
        assertTrue(shareQuestionText("Gemma 3 1B", 30.8).startsWith("Gemma 3 1B wrote about 23 words a second on this phone."))
        assertTrue(shareQuestionText("model.litertlm", 7.5).startsWith("Your model wrote about 6 words a second"))
    }

    @Test
    fun `status card says what happened in plain words`() {
        val now = 10L * 60 * 60 * 1000
        val never = com.ramesh.ondeviceai.background.statusLines(0, "", null, 0, false, 0, null, now)
        assertTrue(never.lines[0].second.startsWith("Not yet"))
        assertEquals("Off. Results stay on this phone.", never.lines[1].second)
        assertFalse(never.canShare)

        val waiting = com.ramesh.ondeviceai.background.statusLines(now - 12 * 60_000, "Gemma 3 1B · CPU · about 23 words a second", null, 1, false, 0, null, now)
        assertEquals("12 min ago · Gemma 3 1B · CPU · about 23 words a second", waiting.lines[0].second)
        assertTrue(waiting.lines[1].second.startsWith("1 result waiting"))
        assertTrue(waiting.canShare)

        val failed = com.ramesh.ondeviceai.background.statusLines(now - 3 * 3_600_000, "Gemma 3n E2B · CPU", "out of memory", 0, true, now - 60_000, null, now)
        assertEquals(true, failed.lines[0].third)
        assertEquals("Sent to Firebase 1 min ago", failed.lines.last().second)
    }
}
