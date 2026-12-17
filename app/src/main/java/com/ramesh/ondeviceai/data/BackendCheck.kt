package com.ramesh.ondeviceai.data

import android.content.Context
import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.benchmark.BenchmarkResult
import com.ramesh.gemmarouter.device.CpuMemory
import com.ramesh.gemmarouter.device.DeviceProfiler
import java.io.File

/**
 * Whether a backend can run a model on this phone right now, checked before loading: the chat,
 * the Benchmark screen and background benchmarks all use it, so none of them crash the app.
 */
object BackendCheck {

    /** Null when [backend] may run [modelPath]; otherwise why not, in plain words. */
    fun blockReason(context: Context, modelPath: String, backend: ComputeBackend): String? {
        if (LoadGuard.forDevice(context).crashed(modelPath, backend)) {
            return "$backend closed the app last time with this model on this phone."
        }
        if (backend != ComputeBackend.CPU) return null
        val file = File(modelPath).takeIf { it.isFile } ?: return null
        val needed = CpuMemory.neededMb(file.length(), measuredCpuMb(context, modelPath))
        val available = runCatching { DeviceProfiler.read(context).availableRamMb }.getOrNull() ?: return null
        return if (CpuMemory.fits(needed, available)) null else CpuMemory.reason(needed, available)
    }

    /** Remembers how much memory a model really used on CPU, so the next check is exact. */
    fun recordCpuMemory(context: Context, modelPath: String, results: List<BenchmarkResult>) {
        val peak = results.filter { it.backend == ComputeBackend.CPU }.mapNotNull { it.peakMemoryMb }.maxOrNull() ?: return
        if (peak > 0) prefs(context).edit().putLong(key(modelPath), peak).apply()
    }

    private fun measuredCpuMb(context: Context, modelPath: String): Long? =
        prefs(context).getLong(key(modelPath), 0).takeIf { it > 0 }

    private fun prefs(context: Context) = context.getSharedPreferences("backend_check", Context.MODE_PRIVATE)
    private fun key(path: String) = "cpu_mb:" + path.substringAfterLast('/')
}
