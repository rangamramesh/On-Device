package com.ramesh.gemmarouter.benchmark

import android.content.Context
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/** Memory and heat seen while something ran. */
data class ResourceUsage(
    /** Highest resident memory of the app process, in MB, or null if it couldn't be read. */
    val peakMemoryMb: Long?,
    /** Hottest thermal level seen. */
    val worstThermal: ThermalLevel,
)

/** Reads how much memory the app process uses right now. */
fun interface MemoryReader {
    /** Resident memory in MB, or null if unavailable. */
    fun residentMb(): Long?
}

/** Reads the phone's thermal level right now. */
fun interface ThermalReader {
    fun current(): ThermalLevel

    companion object {
        /** For platforms without a thermal API. */
        val UNAVAILABLE = ThermalReader { ThermalLevel.UNKNOWN }
    }
}

/**
 * Reads VmRSS from /proc/self/status. Resident memory includes the model weights the
 * runtime has loaded, which Java heap numbers don't show.
 */
class ProcStatusMemoryReader(private val statusFile: File = File("/proc/self/status")) : MemoryReader {
    override fun residentMb(): Long? =
        runCatching { parseVmRssKb(statusFile.readText()) }.getOrNull()?.let { it / 1024 }

    companion object {
        /** Returns the VmRSS value in kB from /proc/<pid>/status text, or null if missing. */
        fun parseVmRssKb(statusText: String): Long? =
            statusText.lineSequence()
                .firstOrNull { it.startsWith("VmRSS:") }
                ?.substringAfter("VmRSS:")
                ?.trim()
                ?.substringBefore(' ')
                ?.toLongOrNull()
    }
}

/** Uses PowerManager.getCurrentThermalStatus() (Android 10+); UNKNOWN on older versions. */
class AndroidThermalReader(context: Context) : ThermalReader {
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager

    override fun current(): ThermalLevel =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && powerManager != null) {
            ThermalLevel.fromAndroidStatus(powerManager.currentThermalStatus)
        } else {
            ThermalLevel.UNKNOWN
        }
}

/**
 * Samples memory and heat in the background while a run is going.
 *
 * ```
 * val session = monitor.start()
 * try { runTheModel() } finally { val usage = session.stop() }
 * ```
 */
class ResourceMonitor(
    private val memory: MemoryReader = ProcStatusMemoryReader(),
    private val thermal: ThermalReader = ThermalReader.UNAVAILABLE,
    private val intervalMs: Long = 100,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    init {
        require(intervalMs > 0) { "intervalMs must be positive, was $intervalMs" }
    }

    /** Takes a first sample now and keeps sampling until [Session.stop]. */
    fun start(): Session = Session().also { it.begin() }

    inner class Session internal constructor() {
        private val scope = CoroutineScope(SupervisorJob() + dispatcher)

        @Volatile private var peakMb: Long? = null

        @Volatile private var worst: ThermalLevel = ThermalLevel.UNKNOWN

        internal fun begin() {
            sample()
            scope.launch {
                while (isActive) {
                    delay(intervalMs)
                    sample()
                }
            }
        }

        /** Stops sampling, takes a last sample and returns what was seen. Safe to call twice. */
        fun stop(): ResourceUsage {
            scope.cancel()
            sample()
            return ResourceUsage(peakMemoryMb = peakMb, worstThermal = worst)
        }

        @Synchronized
        private fun sample() {
            memory.residentMb()?.let { mb -> peakMb = maxOf(peakMb ?: mb, mb) }
            worst = worse(worst, thermal.current())
        }
    }

    internal companion object {
        /** The hotter of two levels; a known level beats UNKNOWN. */
        fun worse(a: ThermalLevel, b: ThermalLevel): ThermalLevel = when {
            a == ThermalLevel.UNKNOWN -> b
            b == ThermalLevel.UNKNOWN -> a
            else -> maxOf(a, b)
        }
    }
}
