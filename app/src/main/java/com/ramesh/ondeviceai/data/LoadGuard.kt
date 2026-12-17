package com.ramesh.ondeviceai.data

import android.annotation.SuppressLint
import android.content.Context
import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.models.KeyValueStore

/**
 * Remembers model loads that crashed the whole app (a native crash or Android killing the app for
 * memory can't be caught), so the app doesn't close again on every start:
 * GPU crashed → try CPU next time; CPU crashed too → pause the model until the user retries.
 *
 * A marker with the app's process id is written before each load and removed after it returns.
 * A marker left by a process that has ended means that process ended during the load. It only
 * counts as a crash if Android says the process crashed or was killed (for memory, or frozen);
 * a marker of the process that is still running (e.g. a background benchmark while the chat
 * opens), or of one the user closed, is not a crash.
 */
class LoadGuard(
    private val store: KeyValueStore,
    private val appVersion: String,
    private val pid: Int = 0,
    /** Android's recorded reason a process ended ([ExitReasons]), or null if unknown. */
    private val exitReason: (Int) -> Int? = { null },
) {

    /** What [recordCrashIfAny] found: the load that took the app down, and Android's reason if known. */
    data class Crash(val model: String, val backend: String, val reason: Int?)

    /** Call before loading: turns a marker left by a crashed process into a crash record. */
    fun recordCrashIfAny(): Crash? {
        val raw = store.get(LOADING) ?: return null
        val markerPid = raw.substringBefore('|').toIntOrNull()
        if (markerPid != null && markerPid == pid) return null // our own process is still loading: no crash
        val key = if (markerPid != null) raw.substringAfter('|') else raw // older markers had no process id
        store.put(LOADING, null)
        val reason = markerPid?.let(exitReason)
        if (reason != null && !com.ramesh.ondeviceai.telemetry.ExitReasons.isCrash(reason)) return null // closed by the user, updated, …
        store.put(CRASHED + key, "1")
        val parts = key.split('|')
        return Crash(model = parts.getOrNull(1)?.substringAfterLast('/').orEmpty(), backend = parts.getOrNull(2).orEmpty(), reason = reason)
    }

    /** Backends still worth trying for [path], best first. Empty = the model is paused on this phone. */
    fun backendsToTry(path: String, gpuFirst: Boolean): List<ComputeBackend> =
        listOfNotNull(ComputeBackend.GPU.takeIf { gpuFirst }, ComputeBackend.CPU)
            .filter { store.get(CRASHED + key(path, it)) == null }

    /** True when [backend] crashed the app before for [path]. */
    fun crashed(path: String, backend: ComputeBackend): Boolean = store.get(CRASHED + key(path, backend)) != null

    fun begin(path: String, backend: ComputeBackend) = store.put(LOADING, "$pid|" + key(path, backend))

    fun end() = store.put(LOADING, null)

    /** The user wants to try again, or deleted the model. */
    fun forget(path: String) = ComputeBackend.entries.forEach { store.put(CRASHED + key(path, it), null) }

    private fun key(path: String, backend: ComputeBackend) = "$appVersion|$path|${backend.name}"

    companion object {
        private const val LOADING = "loading"
        private const val CRASHED = "crashed:"

        fun forDevice(context: Context): LoadGuard {
            val app = context.applicationContext
            return LoadGuard(
                CommitStore(app.getSharedPreferences("load_guard", Context.MODE_PRIVATE)),
                buildId(app),
                pid = android.os.Process.myPid(),
                exitReason = { p -> com.ramesh.ondeviceai.telemetry.ExitReasons.reasonFor(app, p) },
            )
        }
    }
}

/** Writes to disk before returning: the marker must exist even if the app dies a millisecond later. */
private class CommitStore(private val prefs: android.content.SharedPreferences) : KeyValueStore {
    override fun get(key: String): String? = prefs.getString(key, null)

    @SuppressLint("ApplySharedPref")
    override fun put(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.commit()
    }
}

/** What the chat shows when a model is paused after crashing the app. */
fun pausedModelMessage(modelName: String): String =
    "$modelName closed the app while loading on this phone, so it's paused. It may need more memory than the phone has free. " +
        "Try again, or pick a smaller model in Models (Gemma 3 1B or Gemma 4 E2B)."

/**
 * Changes with every install of a new APK, even when the version name stays the same (CI builds):
 * a new build may fix a crash, and its models should be measured again.
 */
fun buildId(context: Context): String = runCatching {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    "${info.versionName}-${info.lastUpdateTime}"
}.getOrDefault("?")

