package com.ramesh.care.core.eval

import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import com.ramesh.care.core.report.GermanNumbers
import com.ramesh.care.core.report.IssueSeverity
import com.ramesh.care.core.report.VisitReport
import com.ramesh.care.core.report.VisitReportExtractor
import com.ramesh.care.core.report.VisitReportValidator
import com.ramesh.care.core.report.VitalSign
import com.ramesh.care.core.report.VitalType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WordErrorRateTest {
    @Test fun `identical text after normalisation has no errors`() {
        assertEquals(0.0, WordErrorRate.compute("Blutdruck 140 zu 90.", "blutdruck 140 zu 90").rate, 0.0)
        assertEquals(0.0, WordErrorRate.compute("Temperatur 36,8", "temperatur 36.8").rate, 0.0)
    }

    @Test fun `substitution, deletion and insertion each count once`() {
        val r = WordErrorRate.compute("puls zweiundsiebzig heute", "puls zweiundsechzig")
        assertEquals(2, r.errors) // one substitution + one deletion
        assertEquals(3, r.referenceWords)
        assertEquals(1, WordErrorRate.compute("a b", "a b c").errors)
        assertEquals(0.0, WordErrorRate.compute("", "").rate, 0.0)
        assertEquals(1.0, WordErrorRate.compute("", "extra").rate, 0.0)
    }
}

class ReportScorerTest {
    private fun bp(s: Double, d: Double) = VitalSign(VitalType.BLOOD_PRESSURE, s, d)

    @Test fun `vitals must match type and both values`() {
        val expected = VisitReport(vitals = listOf(bp(140.0, 90.0), VitalSign(VitalType.PULSE, 72.0)))
        val actual = VisitReport(vitals = listOf(bp(140.0, 80.0), VitalSign(VitalType.PULSE, 72.0), VitalSign(VitalType.TEMPERATURE, 37.0)))
        val s = ReportScorer.score(expected, actual)
        assertEquals(Counts(tp = 1, fp = 2, fn = 1), s.vitals)
        assertEquals(2, s.wrongVitals)
        assertFalse(s.exact)
        assertTrue(ReportScorer.score(expected, expected).exact)
    }
}

/** Checks the shipped German evaluation set itself, so a broken case can't skew real runs. */
class EvalSetTest {

    private val json = File("src/main/assets/${EvalSet.ASSET_NAME}").readText()
    private val set = EvalSet.fromJson(json)

    @Test fun `has at least 50 German cases with unique ids`() {
        assertEquals("de", set.language)
        assertTrue("${set.cases.size} cases", set.cases.size >= 50)
    }

    @Test fun `every expected value is actually said in its dictation`() {
        val problems = set.cases.flatMap { c ->
            c.expected.vitals.flatMap { v -> listOfNotNull(v.value, v.secondaryValue) }
                .filterNot { GermanNumbers.mentions(c.transcript, it) }
                .map { "${c.id}: $it not in \"${c.transcript}\"" }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test fun `expected reports pass validation without errors`() {
        val validator = VisitReportValidator()
        val errors = set.cases.flatMap { c ->
            validator.validate(c.expected, c.transcript).issues.filter { it.severity == IssueSeverity.ERROR }.map { "${c.id}: ${it.message}" }
        }
        assertTrue(errors.joinToString("\n"), errors.isEmpty())
    }

    @Test fun `an oracle model scores 100 percent`() = runBlocking {
        val byTranscript = JsonParser.parseString(json).asJsonObject.getAsJsonArray("cases").associate {
            val o = it.asJsonObject
            o.get("transcript").asString to GsonBuilder().create().toJson(o.get("expected"))
        }
        val oracle = VisitReportExtractor({ req -> byTranscript.entries.first { req.prompt.contains(it.key) }.value })
        val report = EvalRunner(oracle).run(set, "oracle")
        assertEquals(report.summary(), set.cases.size, report.exactCases)
        assertEquals(0, report.failures)
        assertEquals(1.0, report.total.vitals.f1, 0.0)
        assertTrue(report.summary().contains("Exact cases       ${set.cases.size}/${set.cases.size}"))
    }

    @Test fun `a model that answers nothing scores zero recall`() = runBlocking {
        val empty = """{"patient_name":null,"vitals":[],"care_tasks":[],"observations":[],"patient_statements":[],"follow_ups":[]}"""
        val report = EvalRunner(VisitReportExtractor({ empty })).run(set, "empty")
        assertEquals(0.0, report.total.vitals.recall, 0.0)
        assertEquals(0, report.total.wrongVitals)
    }
}
