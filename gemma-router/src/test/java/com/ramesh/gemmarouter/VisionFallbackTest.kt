package com.ramesh.gemmarouter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VisionFallbackTest {
    private val cpu = InferenceConfig(modelPath = "/m.litertlm", backend = ComputeBackend.CPU, visionBackend = ComputeBackend.CPU)

    @Test
    fun `retries with the backend the image part needs, then text-only`() {
        val msg = "Failed to create engine: INVALID_ARGUMENT: Vision backend constraint mismatch. Model requires one of [gpu] but Vision backend is CPU"
        val second = visionFallback(cpu, msg)!!
        assertEquals(ComputeBackend.CPU, second.backend)       // text stays on CPU
        assertEquals(ComputeBackend.GPU, second.visionBackend) // images on GPU, as the model requires
        assertEquals(true, second.supportsImages)

        val third = visionFallback(second, msg)!!              // GPU image part failed too
        assertNull(third.visionBackend)                         // text-only: image questions go to the cloud
        assertNull(visionFallback(third, msg))                  // nothing left to try
    }

    @Test
    fun `other errors are not retried`() {
        assertNull(visionFallback(cpu, "Failed to create engine: out of memory"))
        assertNull(visionFallback(cpu.copy(visionBackend = null), "Vision backend constraint mismatch"))
    }
}
