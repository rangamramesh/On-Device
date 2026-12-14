package com.ramesh.gemmarouter.benchmark

import com.ramesh.gemmarouter.ComputeBackend
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultUploaderTest {
    private val r = BenchmarkResult("m", ComputeBackend.GPU, 1.0, 1.0, TokenPhase(1, 1.0), TokenPhase(1, 1.0), null,
        ThermalLevel.NONE, DeviceInfo("a", "b", null, 35, 8000, "arm64-v8a"), 1L)

    @Test
    fun `auto share needs consent, an uploader and results`() {
        assertTrue(shouldAutoShare(true, true, listOf(r)))
        assertFalse(shouldAutoShare(false, true, listOf(r)))
        assertFalse(shouldAutoShare(true, false, listOf(r)))
        assertFalse(shouldAutoShare(true, true, emptyList()))
    }
}
