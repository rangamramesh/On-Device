package com.ramesh.gemmarouter

import com.ramesh.gemmarouter.benchmark.GenerationStats
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Runs a language model and keeps one ongoing conversation.
 *
 * Typical use:
 * ```
 * val engine: InferenceEngine = LiteRtEngine()
 * engine.load(InferenceConfig(modelPath = path))
 * engine.generate(Prompt("Hello")).collect { chunk -> print(chunk) }
 * engine.close()
 * ```
 */
interface InferenceEngine : AutoCloseable {

    /** True when the loaded model accepts images (its image part loaded). */
    val imagesEnabled: Boolean get() = false

    /** Current lifecycle state. Starts as [EngineState.Idle]. */
    val state: StateFlow<EngineState>

    /**
     * Loads the model described by [config] and starts a conversation.
     * Never throws for a bad model: failures end in [EngineState.Error].
     * Calling it while already [EngineState.Ready] does nothing.
     */
    suspend fun load(config: InferenceConfig)

    /**
     * Sends [prompt] as the next turn and streams the answer as text chunks
     * (each emission is new text, not the whole answer so far).
     *
     * @throws IllegalStateException if the engine is not [EngineState.Ready],
     *   or [prompt] has images but the engine was loaded without a vision backend.
     */
    fun generate(prompt: Prompt): Flow<String>

    /**
     * Timing of the last completed answer, or null before the first one.
     * Exact token counts need [InferenceConfig.collectStats].
     */
    fun lastStats(): GenerationStats?

    /** Forgets the conversation so far. The model stays loaded. */
    fun resetConversation()

    /** Frees the model and returns to [EngineState.Idle]. Safe to call more than once. */
    override fun close()
}
