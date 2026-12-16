package com.ramesh.ondeviceai

import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.models.KeyValueStore
import com.ramesh.ondeviceai.data.LoadGuard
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
        var guard = LoadGuard(kv, "1.0")
        assertEquals(listOf(ComputeBackend.GPU, ComputeBackend.CPU), guard.backendsToTry(path, gpuFirst = true))

        guard.begin(path, ComputeBackend.GPU) // app dies here: end() never runs
        guard = LoadGuard(kv, "1.0") // next start
        guard.recordCrashIfAny()
        assertEquals(listOf(ComputeBackend.CPU), guard.backendsToTry(path, gpuFirst = true))

        guard.begin(path, ComputeBackend.CPU) // crashes again
        guard = LoadGuard(kv, "1.0")
        guard.recordCrashIfAny()
        assertTrue(guard.backendsToTry(path, gpuFirst = true).isEmpty()) // paused: the app opens anyway

        guard.forget(path) // Retry
        assertEquals(listOf(ComputeBackend.GPU, ComputeBackend.CPU), guard.backendsToTry(path, gpuFirst = true))
    }

    @Test
    fun `a load that finished leaves no crash, and an app update clears old ones`() {
        val kv = MapStore()
        val guard = LoadGuard(kv, "1.0")
        guard.begin(path, ComputeBackend.GPU); guard.end()
        guard.recordCrashIfAny()
        assertEquals(2, guard.backendsToTry(path, true).size)

        guard.begin(path, ComputeBackend.GPU)
        LoadGuard(kv, "1.0").recordCrashIfAny()
        assertEquals(listOf(ComputeBackend.CPU), LoadGuard(kv, "1.0").backendsToTry(path, true))
        assertEquals(2, LoadGuard(kv, "1.1").backendsToTry(path, true).size) // a new version may fix it
    }

    @Test
    fun `big photos are decoded at a reasonable size`() {
        assertEquals(1, sampleSizeFor(1200, 900))
        assertEquals(2, sampleSizeFor(4000, 3000))  // 12 MP -> 2000 px
        assertEquals(4, sampleSizeFor(8160, 6120))  // 50 MP -> 2040 px
    }
}
