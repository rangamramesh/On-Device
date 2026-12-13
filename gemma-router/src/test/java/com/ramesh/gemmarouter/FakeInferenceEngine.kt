package com.ramesh.gemmarouter

import com.ramesh.gemmarouter.benchmark.GenerationStats
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asFlow

/** Test double: replies with fixed chunks and records what it was asked. */
class FakeInferenceEngine(
    private val reply: List<String> = listOf("Hello", ", ", "world"),
    private val failLoad: Boolean = false,
) : InferenceEngine {

    private val _state = MutableStateFlow<EngineState>(EngineState.Idle)
    override val state: StateFlow<EngineState> = _state

    val prompts = mutableListOf<Prompt>()
    var resets = 0
        private set

    override suspend fun load(config: InferenceConfig) {
        _state.value = EngineState.Loading
        _state.value = if (failLoad) EngineState.Error("boom") else EngineState.Ready
    }

    override fun generate(prompt: Prompt): Flow<String> {
        check(_state.value == EngineState.Ready) { "not ready" }
        prompts += prompt
        return reply.asFlow()
    }

    override fun lastStats(): GenerationStats? = null

    override fun resetConversation() {
        resets++
    }

    override fun close() {
        _state.value = EngineState.Idle
    }
}
