package com.ramesh.ondeviceai

import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.benchmark.BenchmarkResult
import com.ramesh.gemmarouter.benchmark.DeviceInfo
import com.ramesh.gemmarouter.benchmark.ThermalLevel
import com.ramesh.gemmarouter.benchmark.TokenPhase
import com.ramesh.ondeviceai.benchmark.benchmarkFileName
import com.ramesh.ondeviceai.benchmark.benchmarkSummaryLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchmarkScreenTest {

    private val result = BenchmarkResult(
        modelId = "model.litertlm",
        backend = ComputeBackend.GPU,
        initMs = 2_500.0,
        timeToFirstTokenMs = 312.0,
        prefill = TokenPhase(120, 300.0),
        decode = TokenPhase(64, 4_000.0),
        peakMemoryMb = 1_500,
        worstThermal = ThermalLevel.LIGHT,
        device = DeviceInfo("Google", "Pixel 9 Pro", null, 35, 12_000, "arm64-v8a"),
        timestampMs = 1L,
        promptId = "short",
        repeats = 3,
    )

    @Test
    fun `file name is a safe slug`() {
        assertEquals("bench-pixel-9-pro-gpu-1.json", benchmarkFileName("Pixel 9 Pro", ComputeBackend.GPU, 1))
        assertEquals("bench-device-cpu-5.json", benchmarkFileName("???", ComputeBackend.CPU, 5))
    }

    @Test
    fun `summary lines show the key numbers`() {
        val lines = benchmarkSummaryLines(result)
        assertEquals("Load 2.5 s · first token 312 ms", lines[0])
        assertEquals("Prompt 120 tok at 400.0 tok/s", lines[1])
        assertEquals("Answer 64 tok at 16.0 tok/s", lines[2])
        assertEquals("Peak memory 1500 MB · heat LIGHT", lines[3])
    }

    @Test
    fun `throttled runs are flagged`() {
        val lines = benchmarkSummaryLines(result.copy(worstThermal = ThermalLevel.SEVERE, peakMemoryMb = null))
        assertTrue(lines[3], lines[3].contains("n/a") && lines[3].contains("throttled"))
    }
}
