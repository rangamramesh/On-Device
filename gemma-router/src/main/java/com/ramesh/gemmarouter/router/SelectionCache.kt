package com.ramesh.gemmarouter.router

import android.content.Context
import android.os.Build
import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.device.DeviceProfile
import com.ramesh.gemmarouter.models.KeyValueStore
import com.ramesh.gemmarouter.models.ModelCatalog
import com.ramesh.gemmarouter.models.ModelSpec
import com.ramesh.gemmarouter.models.PrefsStore

/**
 * Everything that, when it changes, can change which model is best: the OS build (new GPU
 * drivers), the app version (new runtime), the downloaded models and the limits.
 */
data class SelectionKey(
    val osBuild: String,
    val appVersion: String,
    val downloadedModels: List<String>,
    val limits: SelectionLimits,
) {
    /** Stable text form, stored next to the cached choice. */
    fun asString(): String =
        listOf(
            "os=$osBuild",
            "app=$appVersion",
            "models=${downloadedModels.sorted().joinToString(",")}",
            "limits=${limits.minDecodeTokensPerSecond}/${limits.maxTimeToFirstTokenMs}/${limits.ramHeadroomMb}/" +
                "${limits.requireImages}/${limits.allowGpu}",
        ).joinToString(";")

    companion object {
        /** Model identity includes the size, so a re-downloaded different file counts as new. */
        fun modelTag(spec: ModelSpec) = "${spec.id}@${spec.revision.take(8)}:${spec.sizeBytes}"
    }
}

/** A remembered choice. */
data class CachedSelection(val modelId: String, val backend: ComputeBackend, val probe: ProbeResult?, val savedAtMs: Long)

/**
 * Remembers the [ModelSelector] result, so the slow probing runs once per phone and again only
 * after an OS update, an app update, a model download or removal, or new limits.
 */
class SelectionCache(private val store: KeyValueStore, private val nowMs: () -> Long = System::currentTimeMillis) {

    fun read(key: SelectionKey): CachedSelection? {
        if (store.get(KEY_FINGERPRINT) != key.asString()) return null
        return decode(store.get(KEY_CHOICE) ?: return null)
    }

    fun write(key: SelectionKey, choice: Candidate, probe: ProbeResult?) {
        store.put(KEY_FINGERPRINT, key.asString())
        store.put(KEY_CHOICE, encode(CachedSelection(choice.spec.id, choice.backend, probe, nowMs())))
    }

    fun clear() {
        store.put(KEY_FINGERPRINT, null)
        store.put(KEY_CHOICE, null)
    }

    /**
     * Returns the cached choice when [key] still matches and the model is in [catalog];
     * otherwise runs [select], saves a successful result and returns it.
     *
     * @return the choice (null = no on-device model, use the cloud) and whether it came from the cache.
     */
    suspend fun getOrSelect(
        key: SelectionKey,
        catalog: ModelCatalog,
        select: suspend () -> Selection,
    ): Pair<Selection, Boolean> {
        read(key)?.let { cached ->
            catalog.byId(cached.modelId)?.let { spec ->
                return Selection(Candidate(spec, cached.backend), cached.probe, listOf("cached ${spec.id}/${cached.backend}")) to true
            }
        }
        val fresh = select()
        // "Use the cloud" isn't cached: a model downloaded later should be picked up straight away.
        fresh.choice?.let { write(key, it, fresh.probe) } ?: clear()
        return fresh to false
    }

    private fun encode(c: CachedSelection) =
        listOf(c.modelId, c.backend.name, c.probe?.decodeTokensPerSecond ?: "", c.probe?.timeToFirstTokenMs ?: "", c.savedAtMs)
            .joinToString("|")

    private fun decode(s: String): CachedSelection? = runCatching {
        val p = s.split("|")
        val probe = if (p[2].isNotEmpty() && p[3].isNotEmpty()) ProbeResult(p[2].toDouble(), p[3].toDouble()) else null
        CachedSelection(p[0], ComputeBackend.valueOf(p[1]), probe, p[4].toLong())
    }.getOrNull()

    companion object {
        private const val KEY_FINGERPRINT = "selection_key"
        private const val KEY_CHOICE = "selection_choice"

        fun forDevice(context: Context) = SelectionCache(PrefsStore(context.applicationContext, "gemma_router_selection"))

        /** Builds the key for this phone from the OS build, the app version and the downloaded models. */
        fun keyFor(
            context: Context,
            downloaded: List<ModelSpec>,
            limits: SelectionLimits,
        ): SelectionKey {
            val pm = context.packageManager
            val appVersion = runCatching {
                val info = pm.getPackageInfo(context.packageName, 0)
                @Suppress("DEPRECATION")
                val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
                "${info.versionName}($code)"
            }.getOrDefault("unknown")
            return SelectionKey(Build.FINGERPRINT, appVersion, downloaded.map(SelectionKey::modelTag), limits)
        }
    }
}

/** Convenience: profile + catalog + cache + probe in one call. */
suspend fun ModelSelector.selectCached(
    cache: SelectionCache,
    key: SelectionKey,
    profile: DeviceProfile,
    catalog: ModelCatalog,
    limits: SelectionLimits,
    isDownloaded: (ModelSpec) -> Boolean,
    probe: suspend (Candidate) -> ProbeResult?,
): Pair<Selection, Boolean> =
    cache.getOrSelect(key, catalog) { select(profile, catalog, limits, isDownloaded, probe) }
