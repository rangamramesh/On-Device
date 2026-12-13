package com.ramesh.gemmarouter.benchmark

import com.ramesh.gemmarouter.nativeGenerationStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GenerationStatsTest {

    // LiteRT-LM classes need a newer JVM than the test runner, so tests use the
    // plain-number mapping that BenchmarkInfo.toGenerationStats() delegates to.
    private fun stats(ttft: Double, totalMs: Double? = null) = nativeGenerationStats(
        initSeconds = 1.0,
        timeToFirstTokenSeconds = ttft,
        prefillTokens = 10,
        prefillTokensPerSecond = 100.0,
        decodeTokens = 20,
        decodeTokensPerSecond = 10.0,
        totalMs = totalMs,
    )

    @Test
    fun `timer measures time to first chunk and total`() {
        var now = 0L
        val timer = GenerationTimer { now }
        timer.start()
        now = 400_000_000   // 400 ms
        timer.onChunk()
        now = 1_000_000_000 // 1 s
        timer.onChunk()

        val stats = timer.stats()!!
        assertEquals(StatsSource.WALL_CLOCK, stats.source)
        assertEquals(400.0, stats.timeToFirstTokenMs, 1e-9)
        assertEquals(1_000.0, stats.totalMs, 1e-9)
        assertEquals(2, timer.chunks)
        assertNull(stats.prefill)
    }

    @Test
    fun `timer without text gives no stats`() {
        val timer = GenerationTimer { 0L }
        timer.start()
        assertNull(timer.stats())
        assertNull(GenerationTimer { 0L }.stats())
    }

    @Test
    fun `native benchmark numbers map to milliseconds and phases`() {
        val stats = nativeGenerationStats(
            initSeconds = 2.5,
            timeToFirstTokenSeconds = 0.3,
            prefillTokens = 120,
            prefillTokensPerSecond = 400.0,
            decodeTokens = 64,
            decodeTokensPerSecond = 16.0,
            totalMs = 4_400.0,
        )

        assertEquals(StatsSource.NATIVE, stats.source)
        assertEquals(2_500.0, stats.initMs!!, 1e-9)
        assertEquals(300.0, stats.timeToFirstTokenMs, 1e-9)
        assertEquals(4_400.0, stats.totalMs, 1e-9)
        assertEquals(120, stats.prefill!!.tokens)
        assertEquals(300.0, stats.prefill!!.durationMs, 1e-9)
        assertEquals(16.0, stats.decode!!.tokensPerSecond, 1e-9)
        assertEquals(4_000.0, stats.decode!!.durationMs, 1e-9)
    }

    @Test
    fun `without a clock total the native total is ttft plus decode`() {
        val info = info(ttft = 0.5)
        assertEquals(2_500.0, info.toGenerationStats(totalMs = null).totalMs, 1e-9)
    }

    @Test
    fun `summary is one readable line`() {
        val line = stats(ttft = 0.25).summary()
        assertTrue(line, line.contains("ttft=250.0ms") && line.contains("decode=20tok@10.0tok/s"))
    }
}
