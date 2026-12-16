package com.ramesh.gemmarouter.router

import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.benchmark.DeviceInfo
import com.ramesh.gemmarouter.device.DeviceProfile
import com.ramesh.gemmarouter.device.DeviceProfiler
import com.ramesh.gemmarouter.device.NpuHint
import com.ramesh.gemmarouter.models.ModelCatalog
import com.ramesh.gemmarouter.models.ModelSpec
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelSelectorTest {

    private fun spec(id: String, sizeMb: Long, minRamGb: Int, images: Boolean = false) = ModelSpec(
        id = id, displayName = id, huggingFaceRepo = "o/r", revision = "a".repeat(40), fileName = "$id.litertlm",
        sizeBytes = sizeMb * 1024 * 1024, sha256 = null, minRamGb = minRamGb, supportsImages = images,
        license = "L", licenseUrl = "https://x", requiresLicenseAcceptance = true,
    )

    private val small = spec("small-1b", 557, 6)
    private val mid = spec("mid-e2b", 2_468, 8, images = true)
    private val large = spec("large-e4b", 3_490, 12, images = true)
    private val catalog = ModelCatalog(listOf(small, mid, large))

    private fun phone(totalGb: Long, freeMb: Long, gpu: Boolean = true) = DeviceProfile(
        info = DeviceInfo("X", "Phone", null, 35, totalGb * 1024, "arm64-v8a"),
        socManufacturer = null,
        availableRamMb = freeMb,
        isLowRamDevice = false,
        isEmulator = false,
        glEsVersion = if (gpu) 3.2 else 3.0,
        hasVulkan = gpu,
        tier = DeviceProfiler.tierFor(totalGb * 1024, false),
        npuHint = NpuHint.NONE_KNOWN,
    )

    private val lowEnd = phone(totalGb = 6, freeMb = 2_500, gpu = false)
    private val midRange = phone(totalGb = 8, freeMb = 4_000)
    private val flagship = phone(totalGb = 12, freeMb = 7_000)

    @Test
    fun `candidates fit the phone, largest first, GPU before CPU`() {
        assertEquals(listOf("small-1b/CPU"), ModelSelector.candidates(lowEnd, catalog).map { it.toString() })
        assertEquals(
            listOf("mid-e2b/GPU", "mid-e2b/CPU", "small-1b/GPU", "small-1b/CPU"),
            ModelSelector.candidates(midRange, catalog).map { it.toString() },
        )
        assertEquals("large-e4b", ModelSelector.recommendDownload(flagship, catalog)!!.id)
    }

    @Test
    fun `free RAM matters, not just total RAM`() {
        val busyFlagship = phone(totalGb = 12, freeMb = 4_000)
        assertEquals("mid-e2b", ModelSelector.recommendDownload(busyFlagship, catalog)!!.id) // large needs 3490+1024 > 4000
        assertTrue(ModelSelector.fits(large, busyFlagship, SelectionLimits())!!.contains("free RAM"))
    }

    @Test
    fun `requiring images drops text-only models`() {
        assertNull(ModelSelector.recommendDownload(lowEnd, catalog, SelectionLimits(requireImages = true)))
    }

    @Test
    fun `takes the first downloaded candidate that meets the limits`() = runTest {
        val probed = mutableListOf<String>()
        val selection = ModelSelector.select(flagship, catalog, isDownloaded = { it != large }) { c ->
            probed += c.toString()
            when (c.toString()) {
                "mid-e2b/GPU" -> ProbeResult(decodeTokensPerSecond = 5.0, timeToFirstTokenMs = 900.0) // too slow
                "mid-e2b/CPU" -> ProbeResult(decodeTokensPerSecond = 11.0, timeToFirstTokenMs = 1_200.0)
                else -> error("should stop before $c")
            }
        }
        assertEquals("mid-e2b/CPU", selection.choice.toString())
        assertEquals(listOf("mid-e2b/GPU", "mid-e2b/CPU"), probed)
        assertTrue(selection.reasons.any { it.startsWith("skip large-e4b/GPU: not downloaded") })
        assertTrue(selection.reasons.last().startsWith("chose mid-e2b/CPU"))
    }

    @Test
    fun `falls back to the fastest runnable candidate when none meets the limits`() = runTest {
        val selection = ModelSelector.select(midRange, catalog, isDownloaded = { true }) { c ->
            when (c.toString()) {
                "mid-e2b/GPU" -> null // failed to load
                "mid-e2b/CPU" -> ProbeResult(3.0, 3_000.0)
                "small-1b/GPU" -> ProbeResult(7.0, 2_500.0)
                else -> ProbeResult(6.0, 1_000.0)
            }
        }
        assertEquals("small-1b/GPU", selection.choice.toString())
        assertTrue(selection.reasons.last().startsWith("fallback"))
    }

    @Test
    fun `nothing downloaded means use the cloud`() = runTest {
        val selection = ModelSelector.select(flagship, catalog, isDownloaded = { false }) { error("no probe") }
        assertNull(selection.choice)
        assertTrue(!selection.isOnDevicePossible && selection.reasons.last().contains("cloud"))
    }

    @Test
    fun `GPU can be switched off`() {
        val backends = ModelSelector.backendsFor(flagship, SelectionLimits(allowGpu = false))
        assertEquals(listOf(ComputeBackend.CPU), backends)
    }

    @Test
    fun `an 8 GB phone that reports 7 GB still fits 8 GB models`() {
        val s24fe = phone(totalGb = 8, freeMb = 4_000).let { it.copy(info = it.info.copy(totalRamMb = 7_168)) }
        assertNull(ModelSelector.fits(mid, s24fe, SelectionLimits()))
        assertEquals("mid-e2b", ModelSelector.recommendDownload(s24fe, catalog)!!.id)
    }

    @Test
    fun `groups the catalog by what fits this phone`() {
        val g = ModelSelector.groupForDevice(catalog, totalRamMb = 7_168)
        assertEquals(8, g.ramGb)
        assertEquals("mid-e2b", g.recommended!!.id)
        assertEquals(listOf("small-1b"), g.alsoRuns.map { it.id })
        assertEquals(listOf("large-e4b" to "Needs 12 GB RAM, this phone has 8 GB"), g.tooBig.map { it.first.id to it.second })

        val tiny = ModelSelector.groupForDevice(catalog, totalRamMb = 3_700)
        assertNull(tiny.recommended)
        assertEquals(3, tiny.tooBig.size)
    }
}
