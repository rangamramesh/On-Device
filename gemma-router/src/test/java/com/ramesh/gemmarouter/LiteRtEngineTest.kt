package com.ramesh.gemmarouter

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Covers the paths that don't need the native runtime. */
class LiteRtEngineTest {

    @Test
    fun `starts idle`() {
        assertEquals(EngineState.Idle, LiteRtEngine().state.value)
    }

    @Test
    fun `missing model ends in Error without touching the runtime`() = runTest {
        val engine = LiteRtEngine(StandardTestDispatcher(testScheduler), fileExists = { false })

        engine.load(InferenceConfig(modelPath = "/nope/model.litertlm"))

        val state = engine.state.value
        assertTrue("expected Error, was $state", state is EngineState.Error)
        assertTrue((state as EngineState.Error).message.contains("/nope/model.litertlm"))
    }

    @Test(expected = IllegalStateException::class)
    fun `generate before load fails`() = runTest {
        LiteRtEngine().generate(Prompt("hi")).toList()
    }

    @Test
    fun `no stats before the first answer`() {
        assertEquals(null, LiteRtEngine().lastStats())
    }

    @Test
    fun `close is safe when nothing is loaded`() {
        val engine = LiteRtEngine()
        engine.close()
        engine.close()
        assertEquals(EngineState.Idle, engine.state.value)
    }
}
