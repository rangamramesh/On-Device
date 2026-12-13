package com.ramesh.gemmarouter.benchmark

import com.google.ai.edge.litertlm.BenchmarkInfo
import com.ramesh.gemmarouter.toGenerationStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GenerationStatsTest {

    private fun info(ttft: Double) = BenchmarkInfo(
        initTimeInSecond = 1.0,
        timeToFirstTokenInSecond = ttft,
        lastPrefillTokenCount = 10,
        lastDecodeTokenCount = 20,
        lastPrefillTokensPerSecond = 100.0,
        lastDecodeTokensPerSecond = 10.0,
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
        val info = BenchmarkInfo(
            initTimeInSecond = 2.5,
            timeToFirstTokenInSecond = 0.3,
            lastPrefillTokenCount = 120,
            lastPrefillTokensPerSecond = 400.0,
            lastDecodeTokenCount = 64,
            lastDecodeTokensPerSecond = 16.0,
        )

        val stats = info.toGenerationStats(totalMs = 4_400.0)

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
        val line = info(ttft = 0.25).toGenerationStats(null).summary()
        assertTrue(line, line.contains("ttft=250.0ms") && line.contains("decode=20tok@10.0tok/s"))
    }
}
