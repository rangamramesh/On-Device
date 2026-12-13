package com.ramesh.gemmarouter.benchmark

import java.util.Locale

/**
 * Writes benchmark results as JSON, with no JSON library (works in JVM unit tests too).
 *
 * Shape (schemaVersion 1):
 * ```
 * {"schemaVersion":1,"results":[{"modelId":..,"backend":"GPU","promptId":"short",..,"device":{..}}]}
 * ```
 */
object BenchmarkJson {
    const val SCHEMA_VERSION = 1

    fun encode(results: List<BenchmarkResult>): String = buildString {
        append("{\"schemaVersion\":").append(SCHEMA_VERSION).append(",\"results\":[")
        results.forEachIndexed { i, r ->
            if (i > 0) append(',')
            appendResult(r)
        }
        append("]}")
    }

    private fun StringBuilder.appendResult(r: BenchmarkResult) {
        append('{')
        field("modelId", r.modelId); append(',')
        field("backend", r.backend.name); append(',')
        field("promptId", r.promptId); append(',')
        number("repeats", r.repeats.toDouble()); append(',')
        number("initMs", r.initMs); append(',')
        number("timeToFirstTokenMs", r.timeToFirstTokenMs); append(',')
        number("prefillTokens", r.prefill.tokens.toDouble()); append(',')
        number("prefillMs", r.prefill.durationMs); append(',')
        number("prefillTokensPerSecond", r.prefillTokensPerSecond); append(',')
        number("decodeTokens", r.decode.tokens.toDouble()); append(',')
        number("decodeMs", r.decode.durationMs); append(',')
        number("decodeTokensPerSecond", r.decodeTokensPerSecond); append(',')
        append("\"peakMemoryMb\":").append(r.peakMemoryMb?.toString() ?: "null").append(',')
        field("worstThermal", r.worstThermal.name); append(',')
        append("\"representative\":").append(r.isRepresentative).append(',')
        number("timestampMs", r.timestampMs.toDouble()); append(',')
        append("\"device\":{")
        field("manufacturer", r.device.manufacturer); append(',')
        field("model", r.device.model); append(',')
        append("\"socModel\":").append(r.device.socModel?.let(::quote) ?: "null").append(',')
        number("androidSdk", r.device.androidSdk.toDouble()); append(',')
        number("totalRamMb", r.device.totalRamMb.toDouble()); append(',')
        field("abi", r.device.abi)
        append("}}")
    }

    private fun StringBuilder.field(name: String, value: String) {
        append(quote(name)).append(':').append(quote(value))
    }

    private fun StringBuilder.number(name: String, value: Double) {
        append(quote(name)).append(':').append(formatNumber(value))
    }

    /** Whole numbers without ".0", others with up to 2 decimals; non-finite values as null. */
    internal fun formatNumber(value: Double): String = when {
        !value.isFinite() -> "null"
        value == Math.rint(value) && kotlin.math.abs(value) < 1e15 -> value.toLong().toString()
        else -> String.format(Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.')
    }

    internal fun quote(s: String): String = buildString {
        append('"')
        for (c in s) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c < ' ') append(String.format(Locale.ROOT, "\\u%04x", c.code)) else append(c)
            }
        }
        append('"')
    }
}
