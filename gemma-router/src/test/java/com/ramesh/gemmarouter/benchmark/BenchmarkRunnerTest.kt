package com.ramesh.gemmarouter.benchmark

import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.EngineState
import com.ramesh.gemmarouter.InferenceConfig
import com.ramesh.gemmarouter.InferenceEngine
import com.ramesh.gemmarouter.Prompt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchmarkRunnerTest {

    /** Returns scripted stats, one per generate() call, and records what happened. */
    private class ScriptedEngine(
        private val script: ArrayDeque<GenerationStats>,
        private val failLoad: Boolean = false,
    ) : InferenceEngine {
        private val _state = MutableStateFlow<EngineState>(EngineState.Idle)
        override val state: StateFlow<EngineState> = _state
        var loadedConfig: InferenceConfig? = null
        var generateCalls = 0
        var resets = 0
        var closed = false
        private var last: GenerationStats? = null

        override suspend fun load(config: InferenceConfig) {
            loadedConfig = config
            _state.value = if (failLoad) EngineState.Error("no model") else EngineState.Ready
        }

        override fun generate(prompt: Prompt): Flow<String> = flow {
            generateCalls++
            emit("ok")
            last = script.removeFirst()
        }

        override fun lastStats(): GenerationStats? = last
        override fun resetConversation() { resets++ }
        override fun close() { closed = true }
    }

    private val device = DeviceInfo("Google", "Pixel 9", "Tensor G4", 35, 12_000, "arm64-v8a")
    private val config = InferenceConfig(modelPath = "/models/gemma-3-1b.litertlm", backend = ComputeBackend.CPU)

    private fun stats(ttft: Double, decodeMs: Double, mem: Long, thermal: ThermalLevel, init: Double? = 2_000.0) =
        GenerationStats(
            source = StatsSource.NATIVE,
            initMs = init,
            timeToFirstTokenMs = ttft,
            totalMs = ttft + decodeMs,
            prefill = TokenPhase(100, 200.0),
            decode = TokenPhase(50, decodeMs),
            resources = ResourceUsage(mem, thermal),
        )

    @Test
    fun `warm-up runs are thrown away and the median of the repeats is reported`() = runTest {
        val engine = ScriptedEngine(
            ArrayDeque(
                listOf(
                    stats(ttft = 9_999.0, decodeMs = 9_999.0, mem = 9_999, thermal = ThermalLevel.CRITICAL), // warm-up
                    stats(ttft = 300.0, decodeMs = 2_000.0, mem = 1_400, thermal = ThermalLevel.NONE),
                    stats(ttft = 500.0, decodeMs = 2_500.0, mem = 1_600, thermal = ThermalLevel.LIGHT),
                    stats(ttft = 400.0, decodeMs = 3_000.0, mem = 1_500, thermal = ThermalLevel.NONE),
                ),
            ),
        )
        val runner = BenchmarkRunner({ engine }, device, nowMs = { 42L })

        val result = runner.run(config, prompts = listOf(BenchmarkPrompts.SHORT), repeats = 3, warmupRuns = 1).single()

        assertEquals("gemma-3-1b.litertlm", result.modelId)
        assertEquals(ComputeBackend.CPU, result.backend)
        assertEquals("short", result.promptId)
        assertEquals(3, result.repeats)
        assertEquals(400.0, result.timeToFirstTokenMs, 1e-9)
        assertEquals(2_500.0, result.decode.durationMs, 1e-9)
        assertEquals(20.0, result.decodeTokensPerSecond, 1e-9)
        assertEquals(1_600L, result.peakMemoryMb)          // max of measured runs, not the warm-up
        assertEquals(ThermalLevel.LIGHT, result.worstThermal)
        assertEquals(2_000.0, result.initMs, 1e-9)
        assertEquals(42L, result.timestampMs)
    }

    @Test
    fun `each run starts a fresh conversation, stats are forced on, engine is closed`() = runTest {
        val engine = ScriptedEngine(ArrayDeque(List(12) { stats(300.0, 2_000.0, 1_000, ThermalLevel.NONE) }))
        val results = BenchmarkRunner({ engine }, device).run(config) // 3 prompts x (1 warm-up + 3)

        assertEquals(3, results.size)
        assertEquals(listOf("short", "medium", "long"), results.map { it.promptId })
        assertEquals(12, engine.generateCalls)
        assertEquals(12, engine.resets)
        assertTrue(engine.loadedConfig!!.collectStats)
        assertTrue(engine.closed)
    }

    @Test(expected = IllegalStateException::class)
    fun `a model that fails to load is an error`() = runTest {
        BenchmarkRunner({ ScriptedEngine(ArrayDeque(), failLoad = true) }, device).run(config)
    }

    @Test
    fun `load time falls back to the clock when the runtime gives none`() = runTest {
        var t = 0L
        val engine = ScriptedEngine(ArrayDeque(List(2) { stats(300.0, 2_000.0, 1_000, ThermalLevel.NONE, init = null) }))
        val runner = BenchmarkRunner({ engine }, device, nanoTime = { t.also { t += 1_500_000_000 } })
        val result = runner.run(config, prompts = listOf(BenchmarkPrompts.SHORT), repeats = 1, warmupRuns = 1).single()
        assertEquals(1_500.0, result.initMs, 1e-9)
    }

    @Test
    fun `median handles odd and even counts`() {
        assertEquals(2.0, BenchmarkRunner.median(listOf(3.0, 1.0, 2.0)), 0.0)
        assertEquals(2.5, BenchmarkRunner.median(listOf(4.0, 1.0, 2.0, 3.0)), 0.0)
        assertEquals(TokenPhase.EMPTY, BenchmarkRunner.medianPhase(emptyList()))
    }

    @Test
    fun `benchmark prompts are distinct and the long one is long`() {
        assertEquals(3, BenchmarkPrompts.ALL.map { it.id }.toSet().size)
        assertTrue(BenchmarkPrompts.LONG.text.length > 1_000)
    }
}
