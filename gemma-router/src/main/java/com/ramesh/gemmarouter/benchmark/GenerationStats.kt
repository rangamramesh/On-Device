package com.ramesh.gemmarouter.benchmark

/** Where the numbers in [GenerationStats] came from. */
enum class StatsSource {
    /** LiteRT-LM's own benchmark counters. */
    NATIVE,
    /** Measured with the clock around the stream; token counts estimated from streamed chunks. */
    WALL_CLOCK,
    /** Native load and first-token times, with clock-based token rates where the runtime reported none. */
    MIXED,
}

/**
 * Timing of the last answer.
 *
 * @property initMs Model load time, when the runtime reports it.
 * @property timeToFirstTokenMs From sending the prompt to the first text.
 * @property totalMs From sending the prompt to the last text.
 * @property prefill Prompt reading, when the runtime reports token counts.
 * @property decode Answer writing, when the runtime reports token counts.
 * @property resources Peak memory and worst heat during the answer, when a monitor was set.
 */
data class GenerationStats(
    val source: StatsSource,
    val initMs: Double?,
    val timeToFirstTokenMs: Double,
    val totalMs: Double,
    val prefill: TokenPhase?,
    val decode: TokenPhase?,
    val resources: ResourceUsage? = null,
) {
    /** One line for logcat. */
    fun summary(): String = buildString {
        append("source=").append(source)
        initMs?.let { append(" init=").append(it.format()).append("ms") }
        append(" ttft=").append(timeToFirstTokenMs.format()).append("ms")
        append(" total=").append(totalMs.format()).append("ms")
        prefill?.let { append(" prefill=").append(it.tokens).append("tok@").append(it.tokensPerSecond.format()).append("tok/s") }
        decode?.let { append(" decode=").append(it.tokens).append("tok@").append(it.tokensPerSecond.format()).append("tok/s") }
        resources?.let { r ->
            r.peakMemoryMb?.let { append(" peakMem=").append(it).append("MB") }
            append(" thermal=").append(r.worstThermal)
        }
    }

    private fun Double.format(): String = "%.1f".format(java.util.Locale.ROOT, this)
}

/**
 * Times one streamed answer with a clock. Not thread-safe: one instance per answer.
 *
 * @param nowNanos Clock, replaceable in tests.
 */
class GenerationTimer(private val nowNanos: () -> Long = System::nanoTime) {
    private var startNanos: Long? = null
    private var firstChunkNanos: Long? = null
    private var lastChunkNanos: Long? = null

    var chunks: Int = 0
        private set

    fun start() {
        startNanos = nowNanos()
    }

    fun onChunk() {
        val now = nowNanos()
        if (firstChunkNanos == null) firstChunkNanos = now
        lastChunkNanos = now
        chunks++
    }

    /**
     * Decode phase estimated from the stream: one chunk per token after the first, timed from the
     * first chunk to the last. LiteRT-LM streams one token per callback, so this is close; null with
     * fewer than two chunks.
     */
    fun decodeEstimate(): TokenPhase? {
        val first = firstChunkNanos ?: return null
        val last = lastChunkNanos ?: return null
        if (chunks < 2 || last <= first) return null
        return TokenPhase(tokens = chunks - 1, durationMs = (last - first) / 1e6)
    }

    /** Wall-clock stats, or null if [start] wasn't called or no text arrived. */
    fun stats(): GenerationStats? {
        val start = startNanos ?: return null
        val first = firstChunkNanos ?: return null
        val last = lastChunkNanos ?: return null
        return GenerationStats(
            source = StatsSource.WALL_CLOCK,
            initMs = null,
            timeToFirstTokenMs = (first - start) / 1e6,
            totalMs = (last - start) / 1e6,
            prefill = null,
            decode = decodeEstimate(),
        )
    }
}

/**
 * Combines the runtime's numbers with clock measurements. Some phones / runtime versions report
 * load and first-token times but zero token counts (seen on a Galaxy S24 FE, LiteRT-LM 0.20.1):
 * then the clock-based decode estimate fills in, and a zero prefill becomes "not measured" (null).
 */
fun combineStats(native: GenerationStats?, clock: GenerationStats?): GenerationStats? {
    if (native == null) return clock
    val nativeDecodeOk = (native.decode?.tokens ?: 0) > 0
    val nativePrefillOk = (native.prefill?.tokens ?: 0) > 0
    if (nativeDecodeOk && nativePrefillOk) return native
    return native.copy(
        source = StatsSource.MIXED,
        prefill = if (nativePrefillOk) native.prefill else null,
        decode = if (nativeDecodeOk) native.decode else clock?.decode,
        timeToFirstTokenMs = if (native.timeToFirstTokenMs > 0) native.timeToFirstTokenMs else clock?.timeToFirstTokenMs ?: 0.0,
    )
}
