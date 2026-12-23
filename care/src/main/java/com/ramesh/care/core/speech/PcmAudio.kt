package com.ramesh.care.core.speech

/**
 * Mono audio as floating-point samples in [-1, 1].
 *
 * Speech models in this module expect [SAMPLE_RATE] (16 kHz) mono audio; [AudioRecorder] records
 * exactly that, and [WavReader] resamples nothing, so files must already be 16 kHz.
 */
class PcmAudio(val samples: FloatArray, val sampleRate: Int = SAMPLE_RATE) {

    init {
        require(sampleRate > 0) { "sampleRate must be positive, was $sampleRate" }
    }

    val durationSeconds: Double get() = samples.size.toDouble() / sampleRate

    val isEmpty: Boolean get() = samples.isEmpty()

    /** The samples from [fromSample] (inclusive) to [toSample] (exclusive). */
    fun slice(fromSample: Int, toSample: Int): PcmAudio {
        require(fromSample in 0..toSample && toSample <= samples.size) {
            "Invalid slice $fromSample..$toSample of ${samples.size} samples"
        }
        return PcmAudio(samples.copyOfRange(fromSample, toSample), sampleRate)
    }

    override fun toString(): String = "PcmAudio(${"%.1f".format(durationSeconds)} s @ $sampleRate Hz)"

    companion object {
        const val SAMPLE_RATE = 16_000

        /** Converts signed 16-bit PCM (what Android's AudioRecord delivers) to [PcmAudio]. */
        fun fromPcm16(pcm: ShortArray, count: Int = pcm.size, sampleRate: Int = SAMPLE_RATE): PcmAudio {
            require(count in 0..pcm.size) { "count $count is outside 0..${pcm.size}" }
            val out = FloatArray(count) { pcm[it] / 32768f }
            return PcmAudio(out, sampleRate)
        }

        /** Joins pieces recorded one after another. All pieces must share one sample rate. */
        fun concat(parts: List<PcmAudio>, sampleRate: Int = SAMPLE_RATE): PcmAudio {
            require(parts.all { it.sampleRate == sampleRate }) { "All parts must be $sampleRate Hz" }
            val out = FloatArray(parts.sumOf { it.samples.size })
            var at = 0
            for (p in parts) {
                p.samples.copyInto(out, at)
                at += p.samples.size
            }
            return PcmAudio(out, sampleRate)
        }
    }
}
