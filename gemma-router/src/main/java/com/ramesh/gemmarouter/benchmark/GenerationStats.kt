package com.ramesh.gemmarouter.benchmark

/** Where the numbers in [GenerationStats] came from. */
enum class StatsSource {
    /** Measured inside the runtime: exact token counts and rates. */
    NATIVE,

    /** Measured with a clock around the stream: no token counts. */
    WALL_CLOCK,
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
            decode = null,
        )
    }
}
