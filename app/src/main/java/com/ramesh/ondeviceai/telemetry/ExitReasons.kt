package com.ramesh.ondeviceai.telemetry

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build

/**
 * Why an earlier run of the app ended, from Android's own records (Android 11+). This is how we
 * tell a real crash or out-of-memory kill apart from the user closing the app.
 */
object ExitReasons {
    // Values of ApplicationExitInfo.REASON_*, so the pure functions below can be unit-tested
    const val EXIT_SELF = 1
    const val SIGNALED = 2
    const val LOW_MEMORY = 3
    const val CRASH = 4
    const val CRASH_NATIVE = 5
    const val ANR = 6
    const val EXCESSIVE_RESOURCE_USAGE = 9
    const val USER_REQUESTED = 10
    const val USER_STOPPED = 11

    /** True for endings that a model load can cause: crashes, freezes and kills for memory. */
    fun isCrash(reason: Int): Boolean =
        reason in setOf(SIGNALED, LOW_MEMORY, CRASH, CRASH_NATIVE, ANR, EXCESSIVE_RESOURCE_USAGE)

    fun name(reason: Int): String = when (reason) {
        EXIT_SELF -> "exit_self"
        SIGNALED -> "signaled"
        LOW_MEMORY -> "low_memory"
        CRASH -> "crash"
        CRASH_NATIVE -> "crash_native"
        ANR -> "anr"
        EXCESSIVE_RESOURCE_USAGE -> "excessive_resource_usage"
        USER_REQUESTED -> "user_requested"
        USER_STOPPED -> "user_stopped"
        else -> "other_$reason"
    }

    /** Android's recorded reason for process [pid] of this app, or null (older Android, or not recorded). */
    fun reasonFor(context: Context, pid: Int): Int? = recent(context).firstOrNull { it.pid == pid }?.reason

    /** Recent endings of this app, newest first; empty before Android 11 or on any error. */
    fun recent(context: Context, max: Int = 10): List<Exit> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        return runCatching {
            val am = context.getSystemService(ActivityManager::class.java) ?: return emptyList()
            am.getHistoricalProcessExitReasons(context.packageName, 0, max).map { it.toExit() }
        }.getOrDefault(emptyList())
    }

    data class Exit(val pid: Int, val reason: Int, val timestampMs: Long, val description: String?, val pssKb: Long, val processName: String)

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.R)
    private fun ApplicationExitInfo.toExit() = Exit(pid, reason, timestamp, description, pss, processName)
}
