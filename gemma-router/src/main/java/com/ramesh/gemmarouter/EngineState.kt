package com.ramesh.gemmarouter

/** Lifecycle of an [InferenceEngine]. */
sealed class EngineState {
    /** Nothing loaded yet, or the engine was closed. */
    data object Idle : EngineState()

    /** A model is being loaded. This can take several seconds. */
    data object Loading : EngineState()

    /** A model is loaded and [InferenceEngine.generate] can be called. */
    data object Ready : EngineState()

    /** Loading failed. [message] says why. */
    data class Error(val message: String) : EngineState()
}
