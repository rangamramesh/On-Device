package com.ramesh.gemmarouter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InferenceConfigTest {

    @Test
    fun `defaults are GPU, text only, 2048 tokens`() {
        val config = InferenceConfig(modelPath = "/data/model.litertlm")
        assertEquals(ComputeBackend.GPU, config.backend)
        assertNull(config.visionBackend)
        assertFalse(config.supportsImages)
        assertEquals(2048, config.maxTokens)
    }

    @Test
    fun `vision backend enables images`() {
        val config = InferenceConfig(modelPath = "/m", visionBackend = ComputeBackend.GPU)
        assertTrue(config.supportsImages)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `blank model path is rejected`() {
        InferenceConfig(modelPath = " ")
    }

    @Test(expected = IllegalArgumentException::class)
    fun `zero max tokens is rejected`() {
        InferenceConfig(modelPath = "/m", maxTokens = 0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `topP above 1 is rejected`() {
        SamplingConfig(topP = 1.5)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `empty prompt is rejected`() {
        Prompt(text = "")
    }

    @Test
    fun `image-only prompt is allowed`() {
        val prompt = Prompt(text = "", images = listOf(byteArrayOf(1, 2, 3)))
        assertEquals(1, prompt.images.size)
    }
}
