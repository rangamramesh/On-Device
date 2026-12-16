package com.ramesh.gemmarouter.router

import com.ramesh.gemmarouter.EngineState
import com.ramesh.gemmarouter.InferenceConfig
import com.ramesh.gemmarouter.InferenceEngine
import com.ramesh.gemmarouter.Prompt
import com.ramesh.gemmarouter.benchmark.GenerationStats
import com.ramesh.gemmarouter.benchmark.ThermalLevel
import com.ramesh.gemmarouter.cloud.CloudProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GemmaRouterTest {

    private class Engine(
        state: EngineState = EngineState.Ready,
        private val reply: () -> Flow<String> = { flowOf("on", "-device") },
    ) : InferenceEngine {
        private val _state = MutableStateFlow(state)
        override val state: StateFlow<EngineState> = _state
        var calls = 0
        override suspend fun load(config: InferenceConfig) {}
        override fun generate(prompt: Prompt): Flow<String> { calls++; return reply() }
        override fun lastStats(): GenerationStats? = null
        override fun resetConversation() {}
        override fun close() {}
    }

    private class Cloud(private val available: Boolean = true) : CloudProvider {
        override val name = "fake-cloud"
        var calls = 0
        override fun isAvailable() = available
        override fun generate(prompt: Prompt): Flow<String> { calls++; return flowOf("clo", "ud") }
    }

    private val prompt = Prompt("hi")

    private suspend fun GemmaRouter.answer() = generate(prompt).toList()

    @Test
    fun `answers on-device when everything is fine`() = runTest {
        val cloud = Cloud()
        val out = GemmaRouter(Engine(), cloud).answer()
        assertEquals(listOf("on", "on-device"), out.map { it.text })
        assertTrue(out.all { it.source == AnswerSource.ON_DEVICE && it.fallbackReason == null })
        assertEquals(0, cloud.calls)
    }

    private suspend fun assertCloud(router: GemmaRouter, reason: FallbackReason) {
        val out = router.answer()
        assertEquals("cloud", out.last().text)
        assertTrue(out.all { it.source == AnswerSource.CLOUD })
        assertEquals(reason, out.last().fallbackReason)
    }

    @Test
    fun `model not downloaded goes to the cloud`() = runTest {
        val engine = Engine(EngineState.Idle)
        assertCloud(GemmaRouter(engine, Cloud(), isModelDownloaded = { false }), FallbackReason.MODEL_NOT_DOWNLOADED)
        assertEquals(0, engine.calls)
    }

    @Test
    fun `model still loading goes to the cloud`() = runTest {
        assertCloud(GemmaRouter(Engine(EngineState.Loading), Cloud()), FallbackReason.MODEL_NOT_READY)
    }

    @Test
    fun `low memory goes to the cloud`() = runTest {
        val engine = Engine()
        assertCloud(GemmaRouter(engine, Cloud(), memory = { 200 }), FallbackReason.LOW_MEMORY)
        assertEquals(0, engine.calls)
        // Enough memory, or unknown: stays on-device
        assertEquals(AnswerSource.ON_DEVICE, GemmaRouter(Engine(), Cloud(), memory = { 2000 }).answer().last().source)
        assertEquals(AnswerSource.ON_DEVICE, GemmaRouter(Engine(), Cloud(), memory = { null }).answer().last().source)
    }

    @Test
    fun `severe heat goes to the cloud`() = runTest {
        assertCloud(GemmaRouter(Engine(), Cloud(), thermal = { ThermalLevel.SEVERE }), FallbackReason.SEVERE_THERMAL)
        assertEquals(
            AnswerSource.ON_DEVICE,
            GemmaRouter(Engine(), Cloud(), thermal = { ThermalLevel.MODERATE }).answer().last().source,
        )
        assertEquals(
            AnswerSource.ON_DEVICE,
            GemmaRouter(Engine(), Cloud(), thermal = { ThermalLevel.UNKNOWN }).answer().last().source,
        )
    }

    @Test
    fun `no first chunk in time goes to the cloud`() = runTest {
        val slow = Engine(reply = { flow { delay(60_000); emit("late") } })
        assertCloud(GemmaRouter(slow, Cloud(), config = RouterConfig(firstChunkTimeoutMs = 1_000)), FallbackReason.TIMEOUT)
    }

    @Test
    fun `a stall after the answer started is thrown, not mixed with cloud text`() = runTest {
        val stalls = Engine(reply = { flow { emit("par"); delay(60_000); emit("tial") } })
        val cloud = Cloud()
        val seen = mutableListOf<String>()
        try {
            GemmaRouter(stalls, cloud, config = RouterConfig(nextChunkTimeoutMs = 1_000)).generate(prompt)
                .collect { seen += it.text }
            fail("expected a timeout")
        } catch (e: RouterTimeoutException) {
            assertEquals(1_000, e.timeoutMs)
        }
        assertEquals(listOf("par"), seen)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun `engine error before any output goes to the cloud`() = runTest {
        val broken = Engine(reply = { flow { throw IllegalStateException("native crash") } })
        assertCloud(GemmaRouter(broken, Cloud()), FallbackReason.ENGINE_ERROR)
    }

    @Test
    fun `engine that failed to load goes to the cloud`() = runTest {
        val engine = Engine(EngineState.Error("bad file"))
        assertCloud(GemmaRouter(engine, Cloud()), FallbackReason.ENGINE_ERROR)
        assertEquals(0, engine.calls)
    }

    @Test
    fun `without a cloud the reason is reported`() = runTest {
        try {
            GemmaRouter(Engine(), Cloud(available = false), memory = { 10 }).answer()
            fail("expected NoRouteException")
        } catch (e: NoRouteException) {
            assertEquals(FallbackReason.LOW_MEMORY, e.reason)
        }
    }

    @Test
    fun `canAnswer reflects on-device readiness or a usable cloud`() {
        assertTrue(GemmaRouter(Engine()).canAnswer())
        assertFalse(GemmaRouter(Engine(EngineState.Idle)).canAnswer())
        assertTrue(GemmaRouter(Engine(EngineState.Idle), Cloud()).canAnswer())
        assertFalse(GemmaRouter(Engine(EngineState.Idle), Cloud(available = false)).canAnswer())
    }

    @Test
    fun `an image goes straight to the cloud when the model reads text only`() = runTest {
        val engine = Engine()
        val cloud = Cloud()
        val router = GemmaRouter(engine, cloud, supportsImages = { false })
        val out = router.generate(Prompt("what is this?", images = listOf(byteArrayOf(1, 2)))).toList()
        assertTrue(out.all { it.source == AnswerSource.CLOUD && it.fallbackReason == FallbackReason.IMAGE_NOT_SUPPORTED })
        assertEquals(0, engine.calls) // the phone isn't tried and failed first
        // Text messages still stay on the phone
        assertTrue(router.generate(Prompt("hi")).toList().all { it.source == AnswerSource.ON_DEVICE })
    }

    @Test
    fun `phone-only mode refuses an image the model can't read`() = runTest {
        val router = GemmaRouter(Engine(), Cloud(), supportsImages = { false }, policy = RoutingPolicy.ON_DEVICE_ONLY)
        try {
            router.generate(Prompt("what is this?", images = listOf(byteArrayOf(1)))).toList()
            fail("expected NoRouteException")
        } catch (e: NoRouteException) {
            assertEquals(FallbackReason.IMAGE_NOT_SUPPORTED, e.reason)
        }
    }
}
