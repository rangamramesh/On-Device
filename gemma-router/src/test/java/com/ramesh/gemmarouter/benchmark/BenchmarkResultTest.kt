package com.ramesh.gemmarouter.benchmark

import com.ramesh.gemmarouter.ComputeBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchmarkResultTest {

    private val device = DeviceInfo("Google", "Pixel 9", "Tensor G4", 35, 12_000, "arm64-v8a")

    private fun result(
        prefill: TokenPhase = TokenPhase(256, 500.0),
        decode: TokenPhase = TokenPhase(128, 4_000.0),
        thermal: ThermalLevel = ThermalLevel.NONE,
    ) = BenchmarkResult(
        modelId = "gemma-3-1b",
        backend = ComputeBackend.GPU,
        initMs = 3_000.0,
        timeToFirstTokenMs = 520.0,
        prefill = prefill,
        decode = decode,
        peakMemoryMb = 1_500,
        worstThermal = thermal,
        device = device,
        timestampMs = 0,
    )

    @Test
    fun `tokens per second from count and duration`() {
        assertEquals(512.0, TokenPhase(256, 500.0).tokensPerSecond, 1e-9)
        assertEquals(32.0, TokenPhase(128, 4_000.0).tokensPerSecond, 1e-9)
    }

    @Test
    fun `zero tokens or zero time gives zero rate, not infinity`() {
        assertEquals(0.0, TokenPhase(0, 100.0).tokensPerSecond, 0.0)
        assertEquals(0.0, TokenPhase(10, 0.0).tokensPerSecond, 0.0)
        assertEquals(0.0, TokenPhase.EMPTY.tokensPerSecond, 0.0)
    }

    @Test
    fun `fromRate converts a reported rate back to a duration`() {
        val phase = TokenPhase.fromRate(tokens = 256, tokensPerSecond = 512.0)
        assertEquals(500.0, phase.durationMs, 1e-9)
        assertEquals(512.0, phase.tokensPerSecond, 1e-9)
        assertEquals(0.0, TokenPhase.fromRate(10, 0.0).durationMs, 0.0)
    }

    @Test
    fun `result exposes rates and total generation time`() {
        val r = result()
        assertEquals(512.0, r.prefillTokensPerSecond, 1e-9)
        assertEquals(32.0, r.decodeTokensPerSecond, 1e-9)
        assertEquals(4_500.0, r.generationMs, 1e-9)
    }

    @Test
    fun `throttled runs are not representative`() {
        assertTrue(result(thermal = ThermalLevel.MODERATE).isRepresentative)
        assertFalse(result(thermal = ThermalLevel.SEVERE).isRepresentative)
    }

    @Test
    fun `android thermal status maps to levels`() {
        assertEquals(ThermalLevel.NONE, ThermalLevel.fromAndroidStatus(0))
        assertEquals(ThermalLevel.SEVERE, ThermalLevel.fromAndroidStatus(3))
        assertEquals(ThermalLevel.SHUTDOWN, ThermalLevel.fromAndroidStatus(6))
        assertEquals(ThermalLevel.UNKNOWN, ThermalLevel.fromAndroidStatus(7))
        assertEquals(ThermalLevel.UNKNOWN, ThermalLevel.fromAndroidStatus(-1))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `negative token count is rejected`() {
        TokenPhase(-1, 10.0)
    }
}
