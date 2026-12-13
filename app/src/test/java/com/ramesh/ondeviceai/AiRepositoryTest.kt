package com.ramesh.ondeviceai

import com.ramesh.gemmarouter.EngineState
import com.ramesh.gemmarouter.InferenceConfig
import com.ramesh.gemmarouter.InferenceEngine
import com.ramesh.gemmarouter.Prompt
import com.ramesh.gemmarouter.benchmark.GenerationStats
import com.ramesh.ondeviceai.data.AiRepository
import com.ramesh.ondeviceai.data.SystemPersona
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiRepositoryTest {

    private class FakeEngine : InferenceEngine {
        override val state: StateFlow<EngineState> = MutableStateFlow(EngineState.Ready)
        val prompts = mutableListOf<Prompt>()
        var resets = 0
        override suspend fun load(config: InferenceConfig) = Unit
        override fun generate(prompt: Prompt): Flow<String> {
            prompts += prompt
            return listOf("Hel", "lo").asFlow()
        }
        override fun lastStats(): GenerationStats? = null
        override fun resetConversation() { resets++ }
        override fun close() = Unit
    }

    private val engine = FakeEngine()
    private val repository = AiRepository(engine)

    @Test
    fun `emits the growing answer after each chunk`() = runTest {
        val emissions = repository.sendMessage("hi", imageBytes = null).toList()
        assertEquals(listOf("Hel", "Hello"), emissions)
    }

    @Test
    fun `persona is added to the first message only`() = runTest {
        repository.sendMessage("first", imageBytes = null).toList()
        repository.sendMessage("second", imageBytes = null).toList()

        assertTrue(engine.prompts[0].text.startsWith(SystemPersona.REQUIREMENTS))
        assertFalse(engine.prompts[1].text.contains(SystemPersona.REQUIREMENTS))
    }

    @Test
    fun `reset clears the engine conversation and re-sends the persona`() = runTest {
        repository.sendMessage("first", imageBytes = null).toList()
        repository.resetConversation()
        repository.sendMessage("again", imageBytes = null).toList()

        assertEquals(1, engine.resets)
        assertTrue(engine.prompts[1].text.startsWith(SystemPersona.REQUIREMENTS))
    }

    @Test
    fun `image bytes are passed through`() = runTest {
        repository.sendMessage("what is this?", imageBytes = byteArrayOf(1, 2, 3)).toList()
        assertEquals(1, engine.prompts.single().images.size)
    }
}
