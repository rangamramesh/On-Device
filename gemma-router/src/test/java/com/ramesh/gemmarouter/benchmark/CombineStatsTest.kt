package com.ramesh.gemmarouter.benchmark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class CombineStatsTest {

    private fun native(prefill: Int, decode: Int, ttft: Double = 845.7) = GenerationStats(
        source = StatsSource.NATIVE, initMs = 3001.83, timeToFirstTokenMs = ttft, totalMs = 5000.0,
        prefill = TokenPhase.fromRate(prefill, if (prefill > 0) 400.0 else 0.0),
        decode = TokenPhase.fromRate(decode, if (decode > 0) 25.0 else 0.0),
    )

    /** 1 + 50 chunks: first at 900 ms, last at 2900 ms → 50 tokens in 2 s = 25 tok/s. */
    private fun clock(): GenerationStats {
        var now = 0L
        val t = GenerationTimer { now }
        t.start()
        now = 900_000_000; t.onChunk()
        repeat(50) { i -> now = 900_000_000L + (i + 1) * 40_000_000L; t.onChunk() }
        return t.stats()!!
    }

    @Test
    fun `clock estimates decode from streamed chunks`() {
        val d = clock().decode!!
        assertEquals(50, d.tokens)
        assertEquals(2000.0, d.durationMs, 1e-6)
        assertEquals(25.0, d.tokensPerSecond, 1e-6)
    }

    @Test
    fun `complete native stats are used as they are`() {
        val n = native(prefill = 120, decode = 64)
        assertSame(n, combineStats(n, clock()))
    }

    @Test
    fun `zero native token counts fall back to the clock (Galaxy S24 FE case)`() {
        val s = combineStats(native(prefill = 0, decode = 0), clock())!!
        assertEquals(StatsSource.MIXED, s.source)
        assertEquals(3001.83, s.initMs!!, 1e-9)       // native load time kept
        assertEquals(845.7, s.timeToFirstTokenMs, 1e-9) // native first token kept
        assertNull(s.prefill)                            // not measured, rather than 0
        assertEquals(25.0, s.decode!!.tokensPerSecond, 1e-6)
    }

    @Test
    fun `no native stats means clock only`() {
        val c = clock()
        assertSame(c, combineStats(null, c))
        assertNull(combineStats(null, null))
    }
}
