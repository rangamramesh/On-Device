package com.ramesh.gemmarouter

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Shows how callers use the interface, using the fake engine. */
class InferenceEngineContractTest {

    private val config = InferenceConfig(modelPath = "/m")

    @Test
    fun `load then generate streams chunks`() = runTest {
        val engine: InferenceEngine = FakeInferenceEngine()
        engine.load(config)

        assertEquals(EngineState.Ready, engine.state.value)
        assertEquals("Hello, world", engine.generate(Prompt("hi")).toList().joinToString(""))
    }

    @Test
    fun `failed load reports Error`() = runTest {
        val engine = FakeInferenceEngine(failLoad = true)
        engine.load(config)
        assertEquals(EngineState.Error("boom"), engine.state.value)
    }

    @Test
    fun `close returns to Idle`() = runTest {
        val engine = FakeInferenceEngine()
        engine.load(config)
        engine.close()
        assertEquals(EngineState.Idle, engine.state.value)
    }
}
