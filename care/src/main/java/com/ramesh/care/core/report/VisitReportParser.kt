package com.ramesh.care.core.report

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Reads the language model's JSON into a [VisitReport].
 *
 * Tolerant of what small models do even under constrained decoding: text or code fences around
 * the JSON, numbers sent as strings ("36,8"), unknown categories (mapped to "other"), blank
 * entries. Throws only when there is no JSON object at all.
 */
object VisitReportParser {

    class ParseException(message: String, cause: Throwable? = null) : Exception(message, cause)

    private const val MAX_TEXT = 300

    fun parse(raw: String): VisitReport {
        val obj = findObject(raw) ?: throw ParseException("The model's answer contains no complete JSON object")
        return VisitReport(
            patientName = obj.string("patient_name")?.take(MAX_TEXT),
            vitals = obj.array("vitals").mapNotNull { it.asObjectOrNull()?.toVital() },
            careTasks = obj.array("care_tasks").mapNotNull { e ->
                val o = e.asObjectOrNull() ?: return@mapNotNull null
                val text = o.string("description")?.take(MAX_TEXT) ?: return@mapNotNull null
                CareTask(CareTaskCategory.fromJson(o.string("category")), text)
            },
            observations = obj.array("observations").mapNotNull { e ->
                val o = e.asObjectOrNull() ?: return@mapNotNull null
                val text = o.string("text")?.take(MAX_TEXT) ?: return@mapNotNull null
                Observation(ObservationCategory.fromJson(o.string("category")), text)
            },
            patientStatements = obj.stringList("patient_statements"),
            followUps = obj.stringList("follow_ups"),
        )
    }

    /** The first complete, parseable JSON object in [raw], skipping code fences and chatter. */
    internal fun findObject(raw: String): JsonObject? {
        var start = raw.indexOf('{')
        while (start >= 0) {
            val end = matchingBrace(raw, start)
            if (end > start) {
                runCatching { JsonParser.parseString(raw.substring(start, end + 1)) }.getOrNull()
                    ?.takeIf { it.isJsonObject }?.let { return it.asJsonObject }
            }
            start = raw.indexOf('{', start + 1)
        }
        return null
    }

    private fun matchingBrace(s: String, open: Int): Int {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in open until s.length) {
            val c = s[i]
            when {
                escaped -> escaped = false
                c == '\\' && inString -> escaped = true
                c == '"' -> inString = !inString
                inString -> Unit
                c == '{' -> depth++
                c == '}' -> { depth--; if (depth == 0) return i }
            }
        }
        return -1
    }

    private fun JsonObject.toVital(): VitalSign? {
        val type = VitalType.fromJson(string("type")) ?: return null
        val value = number("value") ?: return null
        return VitalSign(
            type = type,
            value = value,
            secondaryValue = number("value2"),
            unit = string("unit") ?: type.defaultUnit,
        )
    }

    private fun JsonElement.asObjectOrNull(): JsonObject? = if (isJsonObject) asJsonObject else null

    private fun JsonObject.string(key: String): String? {
        val e = get(key) ?: return null
        if (e.isJsonNull) return null
        val s = if (e.isJsonPrimitive) e.asString else e.toString()
        return s.trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    private fun JsonObject.number(key: String): Double? {
        val e = get(key) ?: return null
        if (!e.isJsonPrimitive) return null
        val p = e.asJsonPrimitive
        val v = if (p.isNumber) p.asDouble else p.asString.trim().replace(',', '.').toDoubleOrNull()
        return v?.takeIf { it.isFinite() }
    }

    private fun JsonObject.array(key: String): List<JsonElement> {
        val e = get(key) ?: return emptyList()
        return if (e.isJsonArray) e.asJsonArray.toList() else emptyList()
    }

    private fun JsonObject.stringList(key: String): List<String> =
        array(key).mapNotNull { e ->
            if (!e.isJsonPrimitive) null else e.asString.trim().take(MAX_TEXT).takeIf { it.isNotEmpty() }
        }.distinct()
}
