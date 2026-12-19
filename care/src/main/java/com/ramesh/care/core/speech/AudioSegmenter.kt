package com.ramesh.care.core.speech

import kotlin.math.sqrt

/** A piece of a recording, by sample index (end exclusive). */
data class AudioSpan(val start: Int, val end: Int) {
    val length: Int get() = end - start
}

/**
 * Splits a recording into pieces a speech model can handle, cutting at pauses.
 *
 * Whisper accepts at most 30 seconds at a time, and long inputs make every model slower and
 * hungrier, so pieces are kept under [maxSegmentSeconds]. Cuts are placed in the quietest stretch
 * near the limit, so words are not split. Leading and trailing silence is dropped, and a recording
 * that is silence throughout gives no pieces at all.
 *
 * Pure Kotlin on purpose: it runs in plain JVM tests.
 *
 * @param frameMillis Length of the frames whose loudness is measured.
 * @param silenceThreshold RMS level (0..1) below which a frame counts as silence. Quiet rooms sit
 *   near 0.002, normal speech near 0.03 or more; 0.008 keeps soft speakers without picking up hum.
 * @param minSilenceMillis How long a pause must be to count as a cut point.
 * @param paddingMillis Audio kept before and after speech, so first and last sounds are not cut.
 */
class AudioSegmenter(
    private val maxSegmentSeconds: Double = 25.0,
    private val frameMillis: Int = 30,
    private val silenceThreshold: Float = 0.008f,
    private val minSilenceMillis: Int = 300,
    private val paddingMillis: Int = 200,
) {
    init {
        require(maxSegmentSeconds >= 1.0) { "maxSegmentSeconds must be at least 1, was $maxSegmentSeconds" }
        require(frameMillis in 5..100) { "frameMillis must be 5..100, was $frameMillis" }
        require(silenceThreshold > 0f) { "silenceThreshold must be positive" }
    }

    fun split(audio: PcmAudio): List<AudioSpan> {
        val rate = audio.sampleRate
        val frame = (rate * frameMillis / 1000).coerceAtLeast(1)
        val frames = audio.samples.size / frame + if (audio.samples.size % frame != 0) 1 else 0
        if (frames == 0) return emptyList()

        val loud = BooleanArray(frames) { i -> rms(audio.samples, i * frame, minOf((i + 1) * frame, audio.samples.size)) >= silenceThreshold }
        val firstLoud = loud.indexOfFirst { it }
        if (firstLoud < 0) return emptyList()
        val lastLoud = loud.indexOfLast { it }

        val pad = paddingMillis / frameMillis
        val startFrame = (firstLoud - pad).coerceAtLeast(0)
        val endFrame = (lastLoud + pad + 1).coerceAtMost(frames)
        val maxFrames = (maxSegmentSeconds * 1000 / frameMillis).toInt().coerceAtLeast(1)
        val minSilenceFrames = (minSilenceMillis / frameMillis).coerceAtLeast(1)

        val spans = mutableListOf<AudioSpan>()
        var segStart = startFrame
        while (endFrame - segStart > maxFrames) {
            val cut = bestCut(loud, segStart, segStart + maxFrames, minSilenceFrames)
            spans += AudioSpan(segStart * frame, minOf(cut * frame, audio.samples.size))
            // Skip the pause itself, but keep a little padding before the next words
            var next = cut
            while (next < endFrame && !loud[next]) next++
            segStart = (next - pad).coerceAtLeast(cut)
        }
        if (endFrame > segStart) spans += AudioSpan(segStart * frame, minOf(endFrame * frame, audio.samples.size))
        return spans.filter { it.length > 0 }
    }

    /**
     * Frame index to cut at, before [limit]: the middle of the longest pause in the second half of
     * the window, else the quietest single frame there, else [limit] itself (continuous speech).
     */
    private fun bestCut(loud: BooleanArray, from: Int, limit: Int, minSilenceFrames: Int): Int {
        val searchFrom = from + (limit - from) / 2
        var bestStart = -1
        var bestLen = 0
        var runStart = -1
        for (i in searchFrom until limit) {
            if (!loud[i]) {
                if (runStart < 0) runStart = i
                val len = i - runStart + 1
                if (len >= bestLen) { bestLen = len; bestStart = runStart }
            } else {
                runStart = -1
            }
        }
        return when {
            bestLen >= minSilenceFrames -> bestStart + bestLen / 2
            bestLen > 0 -> bestStart
            else -> limit
        }
    }

    private fun rms(samples: FloatArray, from: Int, to: Int): Float {
        if (to <= from) return 0f
        var sum = 0.0
        for (i in from until to) sum += samples[i] * samples[i]
        return sqrt(sum / (to - from)).toFloat()
    }
}
