package com.ramesh.gemmarouter

import com.ramesh.gemmarouter.benchmark.GenerationStats
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoadWithFallbackTest {

    /** Loads unless the backend is in [failOn]; [missingFile] fails every load like a missing model. */
    private class Engine(private val failOn: Set<ComputeBackend>, private val missingFile: Boolean = false) : InferenceEngine {
        private val _state = MutableStateFlow<EngineState>(EngineState.Idle)
        override val state: StateFlow<EngineState> = _state
        val loads = mutableListOf<InferenceConfig>()
        var closes = 0
        override suspend fun load(config: InferenceConfig) {
            loads += config
            _state.value = when {
                missingFile -> EngineState.Error("$MODEL_NOT_FOUND at: ${config.modelPath}")
                config.backend in failOn -> EngineState.Error("Engine init failed: no OpenCL")
                else -> EngineState.Ready
            }
        }
        override fun generate(prompt: Prompt): Flow<String> = emptyFlow()
        override fun lastStats(): GenerationStats? = null
        override fun resetConversation() {}
        override fun close() { closes++; _state.value = EngineState.Idle }
    }

    private val gpu = InferenceConfig(modelPath = "/m.litertlm", backend = ComputeBackend.GPU, visionBackend = ComputeBackend.GPU)

    @Test
    fun `GPU that works is used`() = runTest {
        val e = Engine(emptySet())
        val out = e.loadWithCpuFallback(gpu)
        assertEquals(ComputeBackend.GPU, out.backend)
        assertFalse(out.fellBackToCpu)
        assertEquals(1, e.loads.size)
    }

    @Test
    fun `GPU failure retries on CPU, vision too`() = runTest {
        val e = Engine(setOf(ComputeBackend.GPU))
        val out = e.loadWithCpuFallback(gpu)
        assertEquals(ComputeBackend.CPU, out.backend)
        assertTrue(out.fellBackToCpu)
        assertEquals(listOf("Engine init failed: no OpenCL"), out.failures)
        assertEquals(1, e.closes)
        assertEquals(ComputeBackend.CPU, e.loads[1].backend)
        assertEquals(ComputeBackend.CPU, e.loads[1].visionBackend)
        assertEquals(EngineState.Ready, e.state.value)
    }

    @Test
    fun `text-only model keeps no vision backend on CPU`() = runTest {
        val e = Engine(setOf(ComputeBackend.GPU))
        e.loadWithCpuFallback(gpu.copy(visionBackend = null))
        assertNull(e.loads[1].visionBackend)
    }

    @Test
    fun `both failing reports both errors`() = runTest {
        val out = Engine(setOf(ComputeBackend.GPU, ComputeBackend.CPU)).loadWithCpuFallback(gpu)
        assertFalse(out.loaded)
        assertEquals(2, out.failures.size)
    }

    @Test
    fun `a missing model file is not retried`() = runTest {
        val e = Engine(emptySet(), missingFile = true)
        val out = e.loadWithCpuFallback(gpu)
        assertFalse(out.loaded)
        assertEquals(1, e.loads.size)
    }

    @Test
    fun `a CPU config is not retried`() = runTest {
        val e = Engine(setOf(ComputeBackend.CPU))
        assertFalse(e.loadWithCpuFallback(gpu.copy(backend = ComputeBackend.CPU)).loaded)
        assertEquals(1, e.loads.size)
    }
}
