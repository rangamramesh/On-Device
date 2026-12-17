package com.ramesh.ondeviceai

import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.models.KeyValueStore
import com.ramesh.ondeviceai.data.LoadGuard
import com.ramesh.ondeviceai.telemetry.ExitReasons
import org.junit.Assert.assertNull
import com.ramesh.ondeviceai.ui.components.sampleSizeFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoadGuardTest {
    private class MapStore : KeyValueStore {
        val m = mutableMapOf<String, String>()
        override fun get(key: String) = m[key]
        override fun put(key: String, value: String?) { if (value == null) m.remove(key) else m[key] = value }
    }

    private val path = "/data/models/gemma-3n/model.litertlm"

    @Test
    fun `a load that crashed the app is skipped next time`() {
        val kv = MapStore()
        assertEquals(listOf(ComputeBackend.GPU, ComputeBackend.CPU), LoadGuard(kv, "1.0", pid = 100).backendsToTry(path, gpuFirst = true))

        LoadGuard(kv, "1.0", pid = 100).begin(path, ComputeBackend.GPU) // process 100 dies here
        var guard = LoadGuard(kv, "1.0", pid = 200) // next start, unknown reason (older Android)
        assertEquals("GPU", guard.recordCrashIfAny()!!.backend)
        assertEquals(listOf(ComputeBackend.CPU), guard.backendsToTry(path, gpuFirst = true))

        guard.begin(path, ComputeBackend.CPU) // process 200 is killed for memory
        guard = LoadGuard(kv, "1.0", pid = 300, exitReason = { if (it == 200) ExitReasons.LOW_MEMORY else null })
        assertEquals(ExitReasons.LOW_MEMORY, guard.recordCrashIfAny()!!.reason)
        assertTrue(guard.backendsToTry(path, gpuFirst = true).isEmpty()) // paused: the app opens anyway

        guard.forget(path) // Retry
        assertEquals(listOf(ComputeBackend.GPU, ComputeBackend.CPU), guard.backendsToTry(path, gpuFirst = true))
    }

    @Test
    fun `a load still running in this process is not a crash`() {
        val kv = MapStore()
        val worker = LoadGuard(kv, "1.0", pid = 100)
        worker.begin(path, ComputeBackend.GPU) // background benchmark loading
        val chat = LoadGuard(kv, "1.0", pid = 100) // the chat opens in the same process
        assertNull(chat.recordCrashIfAny())
        assertEquals(2, chat.backendsToTry(path, true).size)
    }

    @Test
    fun `closing the app during a load is not a crash`() {
        val kv = MapStore()
        LoadGuard(kv, "1.0", pid = 100).begin(path, ComputeBackend.GPU)
        val next = LoadGuard(kv, "1.0", pid = 200, exitReason = { ExitReasons.USER_REQUESTED })
        assertNull(next.recordCrashIfAny())
        assertEquals(2, next.backendsToTry(path, true).size)
        assertNull(next.recordCrashIfAny()) // the marker is gone
    }

    @Test
    fun `a load that finished leaves no crash, and an app update clears old ones`() {
        val kv = MapStore()
        val guard = LoadGuard(kv, "1.0", pid = 100)
        guard.begin(path, ComputeBackend.GPU); guard.end()
        assertNull(LoadGuard(kv, "1.0", pid = 200).recordCrashIfAny())
        assertEquals(2, guard.backendsToTry(path, true).size)

        guard.begin(path, ComputeBackend.GPU)
        LoadGuard(kv, "1.0", pid = 200).recordCrashIfAny()
        assertEquals(listOf(ComputeBackend.CPU), LoadGuard(kv, "1.0", pid = 200).backendsToTry(path, true))
        assertEquals(2, LoadGuard(kv, "1.1", pid = 200).backendsToTry(path, true).size) // a new version may fix it
    }

    @Test
    fun `markers from older versions without a process id still count`() {
        val kv = MapStore()
        kv.put("loading", "1.0|$path|GPU")
        assertEquals("GPU", LoadGuard(kv, "1.0", pid = 5).recordCrashIfAny()!!.backend)
    }

    @Test
    fun `big photos are decoded at a reasonable size`() {
        assertEquals(1, sampleSizeFor(1200, 900))
        assertEquals(2, sampleSizeFor(4000, 3000))  // 12 MP -> 2000 px
        assertEquals(4, sampleSizeFor(8160, 6120))  // 50 MP -> 2040 px
    }
}
