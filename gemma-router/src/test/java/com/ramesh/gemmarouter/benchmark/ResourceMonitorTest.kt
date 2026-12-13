package com.ramesh.gemmarouter.benchmark

import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResourceMonitorTest {

    @Test
    fun `parses VmRSS from proc status`() {
        val text = """
            Name:	ondeviceai
            VmPeak:	 9000000 kB
            VmHWM:	 2100000 kB
            VmRSS:	 1843200 kB
            Threads:	42
        """.trimIndent()
        assertEquals(1_843_200L, ProcStatusMemoryReader.parseVmRssKb(text))
    }

    @Test
    fun `missing VmRSS gives null`() {
        assertNull(ProcStatusMemoryReader.parseVmRssKb("Name:\tx\nThreads:\t1"))
    }

    @Test
    fun `keeps the peak memory and the hottest level`() = runTest {
        val memory = ArrayDeque(listOf(800L, 1_500L, 1_200L, 900L))
        val thermal = ArrayDeque(listOf(ThermalLevel.NONE, ThermalLevel.MODERATE, ThermalLevel.LIGHT, ThermalLevel.NONE))
        val monitor = ResourceMonitor(
            memory = { memory.removeFirstOrNull() },
            thermal = { thermal.removeFirstOrNull() ?: ThermalLevel.UNKNOWN },
            intervalMs = 100,
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        val session = monitor.start() // sample 1
        runCurrent()
        advanceTimeBy(250)            // samples 2 and 3
        runCurrent()
        val usage = session.stop()    // sample 4

        assertEquals(1_500L, usage.peakMemoryMb)
        assertEquals(ThermalLevel.MODERATE, usage.worstThermal)
    }

    @Test
    fun `unreadable memory and unknown heat are reported as such`() = runTest {
        val monitor = ResourceMonitor(
            memory = { null },
            thermal = ThermalReader.UNAVAILABLE,
            dispatcher = StandardTestDispatcher(testScheduler),
        )
        val usage = monitor.start().stop()
        assertNull(usage.peakMemoryMb)
        assertEquals(ThermalLevel.UNKNOWN, usage.worstThermal)
    }

    @Test
    fun `a known level beats unknown`() {
        assertEquals(ThermalLevel.LIGHT, ResourceMonitor.worse(ThermalLevel.UNKNOWN, ThermalLevel.LIGHT))
        assertEquals(ThermalLevel.SEVERE, ResourceMonitor.worse(ThermalLevel.SEVERE, ThermalLevel.UNKNOWN))
        assertEquals(ThermalLevel.SEVERE, ResourceMonitor.worse(ThermalLevel.LIGHT, ThermalLevel.SEVERE))
    }

    @Test
    fun `summary includes memory and heat`() {
        val stats = GenerationStats(
            source = StatsSource.WALL_CLOCK, initMs = null, timeToFirstTokenMs = 100.0, totalMs = 900.0,
            prefill = null, decode = null, resources = ResourceUsage(1_500, ThermalLevel.LIGHT),
        )
        val line = stats.summary()
        assertEquals(true, line.contains("peakMem=1500MB") && line.contains("thermal=LIGHT"))
    }
}
