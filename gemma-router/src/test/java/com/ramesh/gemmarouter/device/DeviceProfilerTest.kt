package com.ramesh.gemmarouter.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceProfilerTest {

    private val gb = 1024L * 1024L * 1024L

    private fun raw(
        model: String = "Pixel 9",
        socManufacturer: String? = "Google",
        socModel: String? = "Tensor G4",
        hardware: String = "caiman",
        totalGb: Long = 12,
        lowRam: Boolean = false,
        glEs: Int = 0x00030002,
        fingerprint: String = "google/caiman/caiman:15/AP4A/123:user/release-keys",
    ) = RawDeviceData(
        manufacturer = "Google", model = model, socManufacturer = socManufacturer, socModel = socModel,
        hardware = hardware, androidSdk = 35, totalRamBytes = totalGb * gb, availableRamBytes = 5 * gb,
        isLowRamDevice = lowRam, abis = listOf("arm64-v8a", "armeabi-v7a"), reqGlEsVersion = glEs,
        hasVulkan = true, fingerprint = fingerprint,
    )

    @Test
    fun `maps a flagship phone`() {
        val p = DeviceProfiler.fromRaw(raw())
        assertEquals("Pixel 9", p.info.model)
        assertEquals("Tensor G4", p.info.socModel)
        assertEquals(12 * 1024L, p.info.totalRamMb)
        assertEquals(5 * 1024L, p.availableRamMb)
        assertEquals("arm64-v8a", p.info.abi)
        assertEquals(DeviceTier.HIGH, p.tier)
        assertEquals(3.2, p.glEsVersion, 1e-9)
        assertEquals(NpuHint.GOOGLE_TPU, p.npuHint)
        assertTrue(p.gpuLikelyUsable)
        assertFalse(p.isEmulator)
    }

    @Test
    fun `tiers by RAM, and Android Go is always low`() {
        assertEquals(DeviceTier.LOW, DeviceProfiler.tierFor(4 * 1024, false))
        assertEquals(DeviceTier.MID, DeviceProfiler.tierFor(8 * 1024, false))
        assertEquals(DeviceTier.HIGH, DeviceProfiler.tierFor(12 * 1024, false))
        assertEquals(DeviceTier.LOW, DeviceProfiler.tierFor(12 * 1024, true))
    }

    @Test
    fun `decodes the packed OpenGL ES version`() {
        assertEquals(3.1, DeviceProfiler.glEsVersion(0x00030001), 1e-9)
        assertEquals(2.0, DeviceProfiler.glEsVersion(0x00020000), 1e-9)
        assertEquals(0.0, DeviceProfiler.glEsVersion(0), 1e-9)
    }

    @Test
    fun `guesses the NPU from the chip name`() {
        assertEquals(NpuHint.QUALCOMM_HEXAGON, DeviceProfiler.npuHint("QTI", "SM8650", "qcom"))
        assertEquals(NpuHint.MEDIATEK_APU, DeviceProfiler.npuHint("Mediatek", "MT6989", "mt6989"))
        assertEquals(NpuHint.SAMSUNG_NPU, DeviceProfiler.npuHint("Samsung", "s5e9945", "s5e9945"))
        assertEquals(NpuHint.NONE_KNOWN, DeviceProfiler.npuHint(null, null, "unknownchip"))
    }

    @Test
    fun `old GPUs and emulators are not GPU candidates`() {
        assertFalse(DeviceProfiler.fromRaw(raw(glEs = 0x00030000)).gpuLikelyUsable)
        val emulator = DeviceProfiler.fromRaw(raw(hardware = "ranchu", fingerprint = "google/sdk_gphone64/emu"))
        assertTrue(emulator.isEmulator)
        assertFalse(emulator.gpuLikelyUsable)
    }

    @Test
    fun `unknown SoC values become null`() {
        val p = DeviceProfiler.fromRaw(raw(socManufacturer = "unknown", socModel = ""))
        assertNull(p.info.socModel)
        assertNull(p.socManufacturer)
    }

    @Test
    fun `summary mentions the key facts`() {
        val s = DeviceProfiler.fromRaw(raw()).summary()
        assertTrue(s, s.contains("Pixel 9") && s.contains("tier HIGH") && s.contains("google tpu"))
    }
}
