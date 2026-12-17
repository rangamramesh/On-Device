package com.ramesh.ondeviceai.telemetry

import android.os.Bundle

/**
 * The fixed list of usage events and their parameters. Anything not listed here is dropped, so
 * no personal data can slip in by accident. Values are short codes and numbers only.
 */
object Events {
    const val MODEL_DOWNLOAD_DONE = "model_download_done" // model, size_mb, seconds
    const val MODEL_DELETED = "model_deleted"             // model
    const val MODEL_LOAD = "model_load"                   // model, backend, ok, seconds
    const val ANSWER = "answer"                           // source, reason, has_image
    const val BENCHMARK_DONE = "benchmark_done"           // model, backend, trigger, decode_tps
    const val MODE_CHANGED = "mode_changed"               // mode
    const val SHARE_CHOICE = "share_choice"               // choice

    private val allowed: Map<String, Set<String>> = mapOf(
        MODEL_DOWNLOAD_DONE to setOf("model", "size_mb", "seconds"),
        MODEL_DELETED to setOf("model"),
        MODEL_LOAD to setOf("model", "backend", "ok", "seconds"),
        ANSWER to setOf("source", "reason", "has_image"),
        BENCHMARK_DONE to setOf("model", "backend", "trigger", "decode_tps"),
        MODE_CHANGED to setOf("mode"),
        SHARE_CHOICE to setOf("choice"),
    )

    /** Endings worth a report that Crashlytics doesn't make itself (it already reports crashes). */
    fun isReportedExit(reason: Int): Boolean = reason in setOf(
        ExitReasons.LOW_MEMORY, ExitReasons.ANR, ExitReasons.SIGNALED, ExitReasons.EXCESSIVE_RESOURCE_USAGE,
    )

    /** A model file or id as a short code: "gemma3-1b-it-int4.litertlm" → "gemma3-1b-it-int4". */
    fun clean(value: String): String =
        value.substringAfterLast('/').removeSuffix(".litertlm").replace(Regex("[^A-Za-z0-9._-]"), "_").take(40)

    /** Checked parameters for [name]: unknown events or keys are dropped, texts shortened and made safe. */
    fun params(name: String, params: List<Pair<String, Any?>>): List<Pair<String, Any>>? {
        val keys = allowed[name] ?: return null
        return params.mapNotNull { (k, v) ->
            if (k !in keys || v == null) return@mapNotNull null
            k to when (v) {
                is Boolean -> if (v) 1L else 0L
                is Int -> v.toLong()
                is Long -> v
                is Float -> v.toDouble()
                is Double -> v
                else -> clean(v.toString())
            }
        }
    }

    internal fun bundle(name: String, params: List<Pair<String, Any?>>): Bundle? {
        val checked = params(name, params) ?: return null
        return Bundle().apply {
            checked.forEach { (k, v) ->
                when (v) {
                    is Long -> putLong(k, v)
                    is Double -> putDouble(k, v)
                    else -> putString(k, v.toString())
                }
            }
        }
    }
}
