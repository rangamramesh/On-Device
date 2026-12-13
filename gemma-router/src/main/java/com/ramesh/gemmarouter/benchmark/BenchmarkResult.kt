package com.ramesh.gemmarouter.benchmark

import com.ramesh.gemmarouter.ComputeBackend

/**
 * One phase of generation: how many tokens and how long it took.
 *
 * Prefill = reading the prompt. Decode = writing the answer.
 */
data class TokenPhase(
    val tokens: Int,
    val durationMs: Double,
) {
    init {
        require(tokens >= 0) { "tokens must not be negative, was $tokens" }
        require(durationMs >= 0.0) { "durationMs must not be negative, was $durationMs" }
    }

    /** Tokens per second, or 0 when nothing was measured. */
    val tokensPerSecond: Double
        get() = if (tokens == 0 || durationMs == 0.0) 0.0 else tokens / (durationMs / 1000.0)

    companion object {
        val EMPTY = TokenPhase(tokens = 0, durationMs = 0.0)

        /** Builds a phase from a token count and a rate, as runtimes often report rates. */
        fun fromRate(tokens: Int, tokensPerSecond: Double): TokenPhase {
            require(tokensPerSecond >= 0.0) { "tokensPerSecond must not be negative, was $tokensPerSecond" }
            val durationMs = if (tokens == 0 || tokensPerSecond == 0.0) 0.0 else tokens / tokensPerSecond * 1000.0
            return TokenPhase(tokens, durationMs)
        }
    }
}

/** Android's thermal status levels (PowerManager.THERMAL_STATUS_*), plus UNKNOWN. */
enum class ThermalLevel {
    NONE, LIGHT, MODERATE, SEVERE, CRITICAL, EMERGENCY, SHUTDOWN, UNKNOWN;

    /** True from SEVERE up: the phone is throttling and results are not representative. */
    val isThrottling: Boolean get() = this in SEVERE..SHUTDOWN

    companion object {
        /** Maps PowerManager.THERMAL_STATUS_* (0..6) to a level. */
        fun fromAndroidStatus(status: Int): ThermalLevel = entries.getOrNull(status)?.takeIf { it != UNKNOWN } ?: UNKNOWN
    }
}

/** The phone a benchmark ran on. */
data class DeviceInfo(
    val manufacturer: String,
    val model: String,
    /** SoC name (Build.SOC_MODEL), only on Android 12+. */
    val socModel: String?,
    val androidSdk: Int,
    val totalRamMb: Long,
    val abi: String,
)

/**
 * The result of benchmarking one model with one backend on one phone.
 *
 * @property modelId Name of the model file or catalog id.
 * @property initMs Time to load the model, in milliseconds.
 * @property timeToFirstTokenMs From sending the prompt to the first answer token.
 * @property prefill Reading the prompt.
 * @property decode Writing the answer.
 * @property peakMemoryMb Highest memory use seen during the run, if measured.
 * @property worstThermal Hottest thermal level seen during the run.
 * @property timestampMs When the run finished (epoch milliseconds).
 * @property promptId Which benchmark prompt was used (see [BenchmarkPrompts]).
 * @property repeats How many measured runs the numbers are the median of.
 */
data class BenchmarkResult(
    val modelId: String,
    val backend: ComputeBackend,
    val initMs: Double,
    val timeToFirstTokenMs: Double,
    val prefill: TokenPhase,
    val decode: TokenPhase,
    val peakMemoryMb: Long?,
    val worstThermal: ThermalLevel,
    val device: DeviceInfo,
    val timestampMs: Long,
    val promptId: String = "custom",
    val repeats: Int = 1,
) {
    init {
        require(modelId.isNotBlank()) { "modelId must not be blank" }
        require(initMs >= 0.0) { "initMs must not be negative, was $initMs" }
        require(timeToFirstTokenMs >= 0.0) { "timeToFirstTokenMs must not be negative, was $timeToFirstTokenMs" }
    }

    val prefillTokensPerSecond: Double get() = prefill.tokensPerSecond
    val decodeTokensPerSecond: Double get() = decode.tokensPerSecond

    /** Generation time after loading: prefill plus decode. */
    val generationMs: Double get() = prefill.durationMs + decode.durationMs

    /** False when the phone throttled during the run, so numbers are lower than normal. */
    val isRepresentative: Boolean get() = !worstThermal.isThrottling
}
