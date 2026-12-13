package com.ramesh.gemmarouter.router

import com.ramesh.gemmarouter.EngineState
import com.ramesh.gemmarouter.InferenceConfig
import com.ramesh.gemmarouter.InferenceEngine
import com.ramesh.gemmarouter.Prompt
import com.ramesh.gemmarouter.benchmark.GenerationStats
import com.ramesh.gemmarouter.cloud.CloudProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RoutingPolicyTest {

    private class Engine(state: EngineState = EngineState.Ready) : InferenceEngine {
        override val state: StateFlow<EngineState> = MutableStateFlow(state)
        var calls = 0
        override suspend fun load(config: InferenceConfig) {}
        override fun generate(prompt: Prompt): Flow<String> { calls++; return flowOf("phone") }
        override fun lastStats(): GenerationStats? = null
        override fun resetConversation() {}
        override fun close() {}
    }

    private class Cloud(private val available: Boolean = true, private val fails: Boolean = false) : CloudProvider {
        override val name = "fake-cloud"
        var calls = 0
        override fun isAvailable() = available
        override fun generate(prompt: Prompt): Flow<String> {
            calls++
            return if (fails) flow { throw IllegalStateException("503") } else flowOf("cloud")
        }
    }

    private val prompt = Prompt("hi")

    private fun router(engine: Engine, cloud: Cloud?, policy: RoutingPolicy, memoryMb: Long? = null) =
        GemmaRouter(engine, cloud, memory = { memoryMb }, policy = policy)

    @Test
    fun `prefer on-device is the default`() {
        assertEquals(RoutingPolicy.PREFER_ON_DEVICE, GemmaRouter(Engine()).policy)
    }

    @Test
    fun `on-device only never calls the cloud, even when on-device can't answer`() = runTest {
        val cloud = Cloud()
        val r = router(Engine(EngineState.Idle), cloud, RoutingPolicy.ON_DEVICE_ONLY)
        try {
            r.generate(prompt).toList()
            fail("expected NoRouteException")
        } catch (e: NoRouteException) {
            assertEquals(FallbackReason.MODEL_NOT_READY, e.reason)
            assertTrue(e.message!!.contains("on-device only"))
        }
        assertEquals(0, cloud.calls)
        assertFalse(r.canAnswer())
    }

    @Test
    fun `on-device only answers on-device when it can`() = runTest {
        val cloud = Cloud()
        val out = router(Engine(), cloud, RoutingPolicy.ON_DEVICE_ONLY).generate(prompt).toList()
        assertEquals(AnswerSource.ON_DEVICE, out.single().source)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun `prefer cloud uses the cloud even when on-device is ready`() = runTest {
        val engine = Engine()
        val out = router(engine, Cloud(), RoutingPolicy.PREFER_CLOUD).generate(prompt).toList()
        assertEquals(RoutedChunk("cloud", AnswerSource.CLOUD), out.single())
        assertEquals(0, engine.calls)
    }

    @Test
    fun `prefer cloud without a cloud answers on-device`() = runTest {
        val out = router(Engine(), Cloud(available = false), RoutingPolicy.PREFER_CLOUD).generate(prompt).toList()
        assertEquals(RoutedChunk("phone", AnswerSource.ON_DEVICE, FallbackReason.CLOUD_UNAVAILABLE), out.single())
    }

    @Test
    fun `prefer cloud falls back to on-device when the cloud fails`() = runTest {
        val out = router(Engine(), Cloud(fails = true), RoutingPolicy.PREFER_CLOUD).generate(prompt).toList()
        assertEquals(RoutedChunk("phone", AnswerSource.ON_DEVICE, FallbackReason.CLOUD_ERROR), out.single())
    }

    @Test
    fun `prefer cloud reports why on-device couldn't help either`() = runTest {
        try {
            router(Engine(), Cloud(fails = true), RoutingPolicy.PREFER_CLOUD, memoryMb = 50).generate(prompt).toList()
            fail("expected NoRouteException")
        } catch (e: NoRouteException) {
            assertEquals(FallbackReason.LOW_MEMORY, e.reason)
            assertEquals("503", e.cause?.message)
        }
    }

    @Test
    fun `the policy can change between answers`() = runTest {
        val r = router(Engine(), Cloud(), RoutingPolicy.PREFER_ON_DEVICE)
        assertEquals(AnswerSource.ON_DEVICE, r.generate(prompt).toList().single().source)
        r.policy = RoutingPolicy.PREFER_CLOUD
        assertEquals(AnswerSource.CLOUD, r.generate(prompt).toList().single().source)
        r.policy = RoutingPolicy.ON_DEVICE_ONLY
        assertNull(r.generate(prompt).toList().single().fallbackReason)
    }
}
