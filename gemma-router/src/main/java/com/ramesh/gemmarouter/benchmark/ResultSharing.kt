package com.ramesh.gemmarouter.benchmark

import com.ramesh.gemmarouter.models.KeyValueStore
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Opt-in, anonymous result sharing (T24 design: docs/result-sharing-design.md).
 *
 * This only builds the payload and stores the user's choice. Nothing is sent anywhere yet:
 * there is no endpoint. The payload is an allowlist, so a new field in [BenchmarkResult] is never
 * shared by accident.
 */
object ResultSharing {
    const val PAYLOAD_VERSION = 1

    /** Exactly these per-result keys may leave the phone. */
    val ALLOWED_RESULT_KEYS = listOf(
        "modelId", "backend", "promptId", "repeats", "initMs", "timeToFirstTokenMs",
        "prefillTokensPerSecond", "decodeTokensPerSecond", "peakMemoryMb", "worstThermal", "representative",
    )

    /** Exactly these device keys may leave the phone. RAM is rounded to whole GB. */
    val ALLOWED_DEVICE_KEYS = listOf("manufacturer", "model", "socModel", "androidSdk", "ramGb")

    /**
     * Builds the JSON that would be shared. No timestamps (only the month), no IDs, no prompts,
     * no answers, no account or install identifiers.
     */
    fun payload(results: List<BenchmarkResult>, libraryVersion: String): String {
        require(results.isNotEmpty()) { "Nothing to share" }
        val device = results.first().device
        return buildString {
            append("{\"payloadVersion\":").append(PAYLOAD_VERSION)
            append(",\"libraryVersion\":").append(BenchmarkJson.quote(libraryVersion))
            append(",\"month\":").append(BenchmarkJson.quote(month(results.first().timestampMs)))
            append(",\"device\":{")
            append("\"manufacturer\":").append(BenchmarkJson.quote(device.manufacturer))
            append(",\"model\":").append(BenchmarkJson.quote(device.model))
            append(",\"socModel\":").append(device.socModel?.let(BenchmarkJson::quote) ?: "null")
            append(",\"androidSdk\":").append(device.androidSdk)
            append(",\"ramGb\":").append((device.totalRamMb / 1024.0).roundToLong())
            append("},\"results\":[")
            results.forEachIndexed { i, r ->
                if (i > 0) append(',')
                append("{\"modelId\":").append(BenchmarkJson.quote(r.modelId))
                append(",\"backend\":").append(BenchmarkJson.quote(r.backend.name))
                append(",\"promptId\":").append(BenchmarkJson.quote(r.promptId))
                append(",\"repeats\":").append(r.repeats)
                append(",\"initMs\":").append(num(r.initMs))
                append(",\"timeToFirstTokenMs\":").append(num(r.timeToFirstTokenMs))
                append(",\"prefillTokensPerSecond\":").append(num(r.prefillTokensPerSecond))
                append(",\"decodeTokensPerSecond\":").append(num(r.decodeTokensPerSecond))
                append(",\"peakMemoryMb\":").append(r.peakMemoryMb?.toString() ?: "null")
                append(",\"worstThermal\":").append(BenchmarkJson.quote(r.worstThermal.name))
                append(",\"representative\":").append(r.isRepresentative)
                append('}')
            }
            append("]}")
        }
    }

    /** "2026-12": coarse enough not to link a result to a moment. */
    internal fun month(timestampMs: Long): String {
        val c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = timestampMs }
        return String.format(Locale.ROOT, "%04d-%02d", c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1)
    }

    private fun num(v: Double) = if (v.isFinite()) String.format(Locale.ROOT, "%.1f", v) else "null"
}

/** The user's choice. Off until they turn it on; asked only after they saw the exact payload. */
class SharingConsent(private val store: KeyValueStore) {
    var isOptedIn: Boolean
        get() = store.get(KEY) == "yes"
        set(value) = store.put(KEY, if (value) "yes" else null)

    private companion object {
        const val KEY = "share_benchmark_results"
    }
}
