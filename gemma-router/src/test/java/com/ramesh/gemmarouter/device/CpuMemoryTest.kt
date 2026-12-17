package com.ramesh.gemmarouter.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CpuMemoryTest {
    private val mb = 1024L * 1024

    @Test
    fun `small models fit on CPU, big ones on an 8 GB phone don't`() {
        val gemma3_1b = CpuMemory.neededMb(584_417_280)        // ~1.2 GB
        val gemma3n = CpuMemory.neededMb(3_655_827_456)        // ~7.3 GB
        val gemma4e2b = CpuMemory.neededMb(2_583_085_056)      // ~5.2 GB
        val freeOnS24fe = 3_200L
        assertTrue(CpuMemory.fits(gemma3_1b, freeOnS24fe))
        assertFalse(CpuMemory.fits(gemma3n, freeOnS24fe))
        assertFalse(CpuMemory.fits(gemma4e2b, freeOnS24fe))
        assertTrue(gemma3n in 7_000..7_700)
    }

    @Test
    fun `a value measured on this phone beats the estimate`() {
        assertEquals(1_249, CpuMemory.neededMb(584 * mb, measuredMb = 1_249))
        assertEquals((584 * 2.15).toLong(), CpuMemory.neededMb(584 * mb, measuredMb = 0))
    }

    @Test
    fun `the reason is plain`() {
        assertEquals(
            "On CPU this model needs about 7.3 GB of memory, and this phone has about 3.1 GB free. Use GPU.",
            CpuMemory.reason(7_475, 3_174),
        )
    }
}
