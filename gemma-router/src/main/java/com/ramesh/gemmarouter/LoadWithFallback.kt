package com.ramesh.gemmarouter

import android.util.Log

/** What [loadWithCpuFallback] ended up with. */
data class LoadOutcome(
    /** The backend that loaded, or null if every attempt failed. */
    val backend: ComputeBackend?,
    /** One message per failed attempt, oldest first. */
    val failures: List<String>,
) {
    val loaded: Boolean get() = backend != null
    val fellBackToCpu: Boolean get() = backend == ComputeBackend.CPU && failures.isNotEmpty()
}

/**
 * Loads [config]; if a GPU load fails (missing OpenCL driver, unsupported GPU, out of GPU memory —
 * common on low-end and older phones), closes the engine and tries again on CPU.
 * The vision encoder moves to CPU too. A missing model file is not retried.
 */
suspend fun InferenceEngine.loadWithCpuFallback(config: InferenceConfig): LoadOutcome {
    load(config)
    val first = state.value
    if (first == EngineState.Ready) return LoadOutcome(config.backend, emptyList())
    val firstError = (first as? EngineState.Error)?.message ?: "state $first"
    if (config.backend == ComputeBackend.CPU || firstError.startsWith(MODEL_NOT_FOUND)) {
        return LoadOutcome(null, listOf(firstError))
    }

    Log.w("LoadWithFallback", "${config.backend} load failed ($firstError); retrying on CPU")
    close()
    val cpu = config.copy(backend = ComputeBackend.CPU, visionBackend = config.visionBackend?.let { ComputeBackend.CPU })
    load(cpu)
    val second = state.value
    return if (second == EngineState.Ready) {
        LoadOutcome(ComputeBackend.CPU, listOf(firstError))
    } else {
        LoadOutcome(null, listOf(firstError, (second as? EngineState.Error)?.message ?: "state $second"))
    }
}

internal const val MODEL_NOT_FOUND = "Model not found"
