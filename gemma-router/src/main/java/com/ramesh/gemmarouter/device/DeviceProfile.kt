package com.ramesh.gemmarouter.device

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.ramesh.gemmarouter.benchmark.DeviceInfo

/** Rough class of phone for picking a model. */
enum class DeviceTier { LOW, MID, HIGH }

/** Which AI accelerator the chip likely has. A hint, not a guarantee the runtime can use it. */
enum class NpuHint { GOOGLE_TPU, QUALCOMM_HEXAGON, MEDIATEK_APU, SAMSUNG_NPU, NONE_KNOWN }

/**
 * What the phone can do, read once at start-up.
 *
 * @property availableRamMb RAM free right now; the model must fit in this with headroom.
 * @property isLowRamDevice Android's own low-RAM flag (Go edition phones).
 * @property glEsVersion OpenGL ES version, e.g. 3.2; LiteRT's GPU path needs 3.1+.
 * @property hasVulkan Whether the GPU reports Vulkan support.
 */
data class DeviceProfile(
    val info: DeviceInfo,
    val socManufacturer: String?,
    val availableRamMb: Long,
    val isLowRamDevice: Boolean,
    val isEmulator: Boolean,
    val glEsVersion: Double,
    val hasVulkan: Boolean,
    val tier: DeviceTier,
    val npuHint: NpuHint,
) {
    /** True when LiteRT's GPU backend is worth trying. */
    val gpuLikelyUsable: Boolean get() = !isEmulator && glEsVersion >= 3.1

    /** Short human-readable summary for logs and the UI. */
    fun summary(): String =
        "${info.manufacturer} ${info.model} · ${info.socModel ?: "unknown SoC"} · Android API ${info.androidSdk} · " +
            "RAM ${info.totalRamMb} MB (${availableRamMb} MB free) · ${info.abi} · tier $tier · " +
            "GPU ${if (gpuLikelyUsable) "OpenGL ES $glEsVersion" else "not usable"}${if (hasVulkan) " + Vulkan" else ""} · " +
            "NPU ${npuHint.name.lowercase().replace('_', ' ')}"
}

/** Raw values read from Android, so the mapping can be unit-tested without a phone. */
data class RawDeviceData(
    val manufacturer: String,
    val model: String,
    val socManufacturer: String?,
    val socModel: String?,
    val hardware: String,
    val androidSdk: Int,
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val isLowRamDevice: Boolean,
    val abis: List<String>,
    val reqGlEsVersion: Int,
    val hasVulkan: Boolean,
    val fingerprint: String,
)

object DeviceProfiler {

    /** Reads this phone's profile. */
    fun read(context: Context): DeviceProfile = fromRaw(readRaw(context))

    fun fromRaw(raw: RawDeviceData): DeviceProfile {
        val totalMb = raw.totalRamBytes / MB
        return DeviceProfile(
            info = DeviceInfo(
                manufacturer = raw.manufacturer,
                model = raw.model,
                socModel = raw.socModel?.takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) },
                androidSdk = raw.androidSdk,
                totalRamMb = totalMb,
                abi = raw.abis.firstOrNull() ?: "unknown",
            ),
            socManufacturer = raw.socManufacturer?.takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) },
            availableRamMb = raw.availableRamBytes / MB,
            isLowRamDevice = raw.isLowRamDevice,
            isEmulator = isEmulator(raw),
            glEsVersion = glEsVersion(raw.reqGlEsVersion),
            hasVulkan = raw.hasVulkan,
            tier = tierFor(totalMb, raw.isLowRamDevice),
            npuHint = npuHint(raw.socManufacturer, raw.socModel, raw.hardware),
        )
    }

    /** < 6 GB or Android Go: LOW; < 10 GB: MID; otherwise HIGH. */
    fun tierFor(totalRamMb: Long, isLowRamDevice: Boolean): DeviceTier = when {
        isLowRamDevice || totalRamMb < 6 * 1024 -> DeviceTier.LOW
        totalRamMb < 10 * 1024 -> DeviceTier.MID
        else -> DeviceTier.HIGH
    }

    /** ConfigurationInfo.reqGlEsVersion packs major in the high 16 bits and minor in the low 16. */
    fun glEsVersion(packed: Int): Double {
        val major = packed ushr 16
        val minor = packed and 0xFFFF
        return "$major.$minor".toDoubleOrNull() ?: 0.0
    }

    fun npuHint(socManufacturer: String?, socModel: String?, hardware: String): NpuHint {
        val text = listOfNotNull(socManufacturer, socModel, hardware).joinToString(" ").lowercase()
        return when {
            "google" in text || "tensor" in text || "gs101" in text || "zuma" in text -> NpuHint.GOOGLE_TPU
            "qualcomm" in text || "qti" in text || "qcom" in text || text.contains(Regex("\\bsm\\d{4}")) ->
                NpuHint.QUALCOMM_HEXAGON
            "mediatek" in text || text.contains(Regex("\\bmt\\d{4}")) -> NpuHint.MEDIATEK_APU
            "samsung" in text || "exynos" in text || text.contains(Regex("\\bs5e\\d{4}")) -> NpuHint.SAMSUNG_NPU
            else -> NpuHint.NONE_KNOWN
        }
    }

    fun isEmulator(raw: RawDeviceData): Boolean {
        val fp = raw.fingerprint.lowercase()
        val hw = raw.hardware.lowercase()
        return fp.startsWith("generic") || fp.contains("emulator") || fp.contains("sdk_gphone") ||
            hw == "goldfish" || hw == "ranchu" || raw.model.contains("Emulator", ignoreCase = true)
    }

    private fun readRaw(context: Context): RawDeviceData {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo().also { activityManager?.getMemoryInfo(it) }
        val atLeastS = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        return RawDeviceData(
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            socManufacturer = if (atLeastS) Build.SOC_MANUFACTURER else null,
            socModel = if (atLeastS) Build.SOC_MODEL else null,
            hardware = Build.HARDWARE,
            androidSdk = Build.VERSION.SDK_INT,
            totalRamBytes = memoryInfo.totalMem,
            availableRamBytes = memoryInfo.availMem,
            isLowRamDevice = activityManager?.isLowRamDevice ?: false,
            abis = Build.SUPPORTED_ABIS.toList(),
            reqGlEsVersion = activityManager?.deviceConfigurationInfo?.reqGlEsVersion ?: 0,
            hasVulkan = context.packageManager.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL),
            fingerprint = Build.FINGERPRINT,
        )
    }

    private const val MB = 1024L * 1024L
}
