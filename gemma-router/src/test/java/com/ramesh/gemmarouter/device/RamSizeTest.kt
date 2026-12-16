package com.ramesh.gemmarouter.device

import org.junit.Assert.assertEquals
import org.junit.Test

class RamSizeTest {
    @Test
    fun `rounds reported RAM up to the size the phone was sold with`() {
        assertEquals(8, marketedRamGb(7_168))   // Galaxy S24 FE
        assertEquals(8, marketedRamGb(7_600))
        assertEquals(8, marketedRamGb(8_192))
        assertEquals(6, marketedRamGb(5_630))
        assertEquals(4, marketedRamGb(3_700))
        assertEquals(12, marketedRamGb(11_200))
        assertEquals(16, marketedRamGb(15_300))
        assertEquals(96, marketedRamGb(96 * 1024L))
    }
}
