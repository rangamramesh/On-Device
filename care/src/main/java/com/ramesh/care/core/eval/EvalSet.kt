package com.ramesh.care.core.eval

import com.google.gson.JsonParser
import com.ramesh.care.core.report.ExtractionPrompt
import com.ramesh.care.core.report.ExtractionResult
import com.ramesh.care.core.report.VisitReport
import com.ramesh.care.core.report.VisitReportExtractor
import com.ramesh.care.core.report.VisitReportParser
import kotlin.system.measureNanoTime

/** One test dictation and the report it should produce. */
data class EvalCase(val id: String, val transcript: String, val expected: VisitReport, val tags: List<String>)

/**
 * Sample German home-care dictations with their expected reports. Shipped as the asset
 * [ASSET_NAME]; run with [EvalRunner] after every change to the model, prompt or schema.
 */
class EvalSet(val language: String, val cases: List<EvalCase>) {

    companion object {
        const val ASSET_NAME = "care_eval_set_de.json"
        const val SCHEMA_VERSION = 1

        fun fromJson(json: String): EvalSet {
            val root = JsonParser.parseString(json).asJsonObject
            require(root.get("schemaVersion")?.asInt == SCHEMA_VERSION) { "Eval set schemaVersion must be $SCHEMA_VERSION" }
            val language = root.get("language")?.asString ?: error("Eval set has no language")
            val cases = root.getAsJsonArray("cases").mapIndexed { i, el ->
                val o = el.asJsonObject
                val id = o.get("id")?.asString ?: error("cases[$i] has no id")
                EvalCase(
                    id = id,
                    transcript = o.get("transcript")?.asString ?: error("$id has no transcript"),
                    expected = VisitReportParser.parse(o.getAsJsonObject("expected").toString()),
                    tags = o.getAsJsonArray("tags")?.map { it.asString } ?: emptyList(),
                )
            }
            require(cases.isNotEmpty()) { "Eval set has no cases" }
            val dup = cases.groupBy { it.id }.entries.firstOrNull { it.value.size > 1 }?.key
            require(dup == null) { "Duplicate eval case id '$dup'" }
            return EvalSet(language, cases)
        }
    }
}

/** Result of one case. [score] is null when extraction failed. */
data class EvalCaseResult(val case: EvalCase, val score: ReportScore?, val actual: VisitReport?, val error: String?, val millis: Long)

/** Everything one evaluation run measured. */
data class EvalReport(val modelLabel: String, val promptVersion: Int, val results: List<EvalCaseResult>) {

    val total: ReportScore get() = results.mapNotNull { it.score }.fold(ReportScore.ZERO) { a, b -> a + b }
    val failures: Int get() = results.count { it.score == null }
    val exactCases: Int get() = results.count { it.score?.exact == true }
    val medianMillis: Long get() = results.map { it.millis }.sorted().let { if (it.isEmpty()) 0 else it[it.size / 2] }

    /** Plain-text summary for logs and pull requests. */
    fun summary(): String = buildString {
        val t = total
        appendLine("Eval: $modelLabel, prompt v$promptVersion, ${results.size} cases")
        appendLine("  Vitals            P ${pct(t.vitals.precision)}  R ${pct(t.vitals.recall)}  F1 ${pct(t.vitals.f1)}  (wrong values: ${t.wrongVitals})")
        appendLine("  Care tasks        P ${pct(t.careTaskCategories.precision)}  R ${pct(t.careTaskCategories.recall)}  F1 ${pct(t.careTaskCategories.f1)}")
        appendLine("  Observations      P ${pct(t.observationCategories.precision)}  R ${pct(t.observationCategories.recall)}  F1 ${pct(t.observationCategories.f1)}")
        appendLine("  Follow-ups        P ${pct(t.followUps.precision)}  R ${pct(t.followUps.recall)}")
        appendLine("  Exact cases       $exactCases/${results.size}, failed: $failures, median ${medianMillis} ms/case")
    }

    private fun pct(v: Double) = "%5.1f%%".format(v * 100)
}

/** Runs an [EvalSet] through an extractor and scores every case. */
class EvalRunner(private val extractor: VisitReportExtractor) {

    suspend fun run(set: EvalSet, modelLabel: String, onCase: (EvalCaseResult) -> Unit = {}): EvalReport {
        val results = set.cases.map { case ->
            var outcome: ExtractionResult? = null
            val nanos = measureNanoTime { outcome = extractor.extract(case.transcript) }
            val result = when (val o = outcome!!) {
                is ExtractionResult.Success -> {
                    val actual = o.validated.report
                    EvalCaseResult(case, ReportScorer.score(case.expected, actual), actual, null, nanos / 1_000_000)
                }
                is ExtractionResult.Failure -> EvalCaseResult(case, null, null, o.message, nanos / 1_000_000)
            }
            onCase(result)
            result
        }
        return EvalReport(modelLabel, ExtractionPrompt.VERSION, results)
    }
}
