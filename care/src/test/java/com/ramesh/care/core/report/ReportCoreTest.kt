package com.ramesh.care.core.report

import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GermanNumbersTest {

    @Test fun `number words`() {
        val cases = mapOf(
            "null" to 0, "eins" to 1, "zwölf" to 12, "neunzehn" to 19, "zwanzig" to 20, "dreißig" to 30, "dreissig" to 30,
            "sechsunddreißig" to 36, "achtundneunzig" to 98, "hundert" to 100, "einhundert" to 100, "hundertvierzig" to 140,
            "einhundertfünfunddreißig" to 135, "zweihundertzwölf" to 212, "hundertundzehn" to 110, "tausendzweihundert" to 1200,
        )
        cases.forEach { (word, n) -> assertEquals(word, n, GermanNumbers.parseWord(word)) }
        listOf("Blutdruck", "und", "acht zig", "hundertblau", "").forEach { assertNull(it, GermanNumbers.parseWord(it)) }
    }

    @Test fun `extracts digits, decimals and spoken decimals in order`() {
        assertEquals(listOf(140.0, 90.0, 36.8, 5.8), GermanNumbers.extract("RR 140/90, Temp 36,8, BZ 5.8 mmol"))
        assertEquals(listOf(135.0, 85.0, 36.8), GermanNumbers.extract("hundertfünfunddreißig zu fünfundachtzig, sechsunddreißig komma acht"))
        assertEquals(listOf(36.8), GermanNumbers.extract("Temperatur 36 Komma 8"))
        assertEquals(listOf(58.4), GermanNumbers.extract("achtundfünfzig komma vier Kilo"))
        assertEquals(listOf(37.25), GermanNumbers.extract("siebenunddreißig komma zwei fünf"))
    }

    @Test fun `mentions checks a value was said`() {
        assertTrue(GermanNumbers.mentions("Puls zweiundsiebzig", 72.0))
        assertFalse(GermanNumbers.mentions("Puls zweiundsiebzig", 27.0))
    }
}

class VisitReportSchemaTest {
    @Test fun `schema is valid JSON with every enum value`() {
        val o = JsonParser.parseString(VisitReportSchema.json).asJsonObject
        val vitalEnum = o.getAsJsonObject("properties").getAsJsonObject("vitals").getAsJsonObject("items")
            .getAsJsonObject("properties").getAsJsonObject("type").getAsJsonArray("enum").map { it.asString }
        assertEquals(VitalType.entries.map { it.jsonName }, vitalEnum)
        assertEquals(6, o.getAsJsonArray("required").size())
    }
}

class VisitReportParserTest {

    private val full = """
        {"patient_name": "Frau Müller",
         "vitals": [{"type": "blood_pressure", "value": 140, "value2": 90, "unit": null},
                    {"type": "temperature", "value": "36,8", "value2": null, "unit": "°C"},
                    {"type": "heart_song", "value": 1, "value2": null, "unit": null},
                    {"type": "pulse", "value": "viel", "value2": null, "unit": null}],
         "care_tasks": [{"category": "wound_care", "description": "Verband gewechselt"}, {"category": "astrology", "description": "x"}, {"category": "medication", "description": "  "}],
         "observations": [{"category": "skin", "text": "Wunde besser"}],
         "patient_statements": ["Schwindel", "Schwindel", ""],
         "follow_ups": []}
    """.trimIndent()

    @Test fun `parses a full answer, skipping junk`() {
        val r = VisitReportParser.parse(full)
        assertEquals("Frau Müller", r.patientName)
        assertEquals(listOf(VitalType.BLOOD_PRESSURE, VitalType.TEMPERATURE), r.vitals.map { it.type })
        assertEquals(90.0, r.vitals[0].secondaryValue!!, 0.0)
        assertEquals(36.8, r.vitals[1].value, 1e-9)
        assertEquals("mmHg", r.vitals[0].unit) // default when null
        assertEquals(listOf(CareTaskCategory.WOUND_CARE, CareTaskCategory.OTHER), r.careTasks.map { it.category })
        assertEquals(listOf("Schwindel"), r.patientStatements)
    }

    @Test fun `finds JSON inside code fences and chatter`() {
        val r = VisitReportParser.parse("Hier ist der Bericht:\n```json\n{\"vitals\":[{\"type\":\"pulse\",\"value\":72}],\"x\":\"}{\"}\n```\nFertig.")
        assertEquals(72.0, r.vital(VitalType.PULSE)!!.value, 0.0)
    }

    @Test fun `cut-off answer is a parse error`() {
        try { VisitReportParser.parse("{\"vitals\": [{\"type\": \"pulse\", \"val"); fail() } catch (e: VisitReportParser.ParseException) { }
        try { VisitReportParser.parse("Kein JSON hier"); fail() } catch (e: VisitReportParser.ParseException) { }
    }

    @Test fun `display uses German decimal comma`() {
        assertEquals("140/90 mmHg", VitalSign(VitalType.BLOOD_PRESSURE, 140.0, 90.0).display())
        assertEquals("36,8 °C", VitalSign(VitalType.TEMPERATURE, 36.8).display())
    }
}

class VisitReportValidatorTest {

    private val validator = VisitReportValidator()
    private fun codes(r: ValidatedReport) = r.issues.map { it.code }

    @Test fun `clean report has no issues`() {
        val transcript = "Blutdruck 140 zu 90, Puls zweiundsiebzig, Temperatur 36,8."
        val r = validator.validate(
            VisitReport(vitals = listOf(VitalSign(VitalType.BLOOD_PRESSURE, 140.0, 90.0), VitalSign(VitalType.PULSE, 72.0), VitalSign(VitalType.TEMPERATURE, 36.8))),
            transcript,
        )
        assertTrue(r.issues.toString(), r.issues.isEmpty())
    }

    @Test fun `invented value is flagged`() {
        val r = validator.validate(VisitReport(vitals = listOf(VitalSign(VitalType.PULSE, 80.0))), "Puls 72")
        assertEquals(listOf(IssueCode.NOT_IN_DICTATION), codes(r))
        assertEquals(IssueSeverity.WARNING, r.issues[0].severity)
        assertEquals("vitals[0]", r.issues[0].field)
    }

    @Test fun `device values are not checked against the dictation`() {
        val r = validator.validate(VisitReport(vitals = listOf(VitalSign(VitalType.PULSE, 80.0, source = ValueSource.DEVICE))), "nichts gesagt")
        assertTrue(r.issues.isEmpty())
    }

    @Test fun `impossible blood pressure is an error`() {
        val r = validator.validate(VisitReport(vitals = listOf(VitalSign(VitalType.BLOOD_PRESSURE, 14.0, 90.0))), "14 zu 90")
        assertTrue(r.hasErrors)
        assertTrue(codes(r).containsAll(listOf(IssueCode.OUT_OF_RANGE, IssueCode.SYSTOLIC_NOT_ABOVE_DIASTOLIC)))
        val missing = validator.validate(VisitReport(vitals = listOf(VitalSign(VitalType.BLOOD_PRESSURE, 140.0))), "140")
        assertEquals(listOf(IssueCode.MISSING_SECONDARY_VALUE), codes(missing))
    }

    @Test fun `glucose units are normalised and guessed when missing`() {
        val mmol = validator.validate(VisitReport(vitals = listOf(VitalSign(VitalType.BLOOD_GLUCOSE, 5.8, unit = "mmol pro Liter"))), "5,8 mmol")
        assertEquals("mmol/l", mmol.report.vitals[0].unit)
        assertTrue(mmol.issues.isEmpty())
        val guessed = validator.validate(VisitReport(vitals = listOf(VitalSign(VitalType.BLOOD_GLUCOSE, 7.2, unit = "mg/dl"))), "BZ 7,2")
        assertEquals("mg/dl", guessed.report.vitals[0].unit)
        assertTrue("7.2 mg/dl is impossible", guessed.hasErrors)
        val noUnit = validator.validate(VisitReport(vitals = listOf(VitalSign(VitalType.BLOOD_GLUCOSE, 7.2, unit = ""))), "BZ 7,2")
        assertEquals("mmol/l", noUnit.report.vitals[0].unit)
        assertEquals(listOf(IssueCode.UNIT_ASSUMED), codes(noUnit))
        assertEquals("mg/dl", validator.validate(VisitReport(vitals = listOf(VitalSign(VitalType.BLOOD_GLUCOSE, 186.0, unit = ""))), "186").report.vitals[0].unit)
    }

    @Test fun `diastolic is dropped from non-blood-pressure values, duplicates flagged`() {
        val r = validator.validate(VisitReport(vitals = listOf(VitalSign(VitalType.PULSE, 72.0, 5.0), VitalSign(VitalType.PULSE, 80.0))), "Puls 72, dann 80")
        assertNull(r.report.vitals[0].secondaryValue)
        assertEquals(listOf(IssueCode.DUPLICATE_VITAL), codes(r))
    }

    @Test fun `empty report from a real dictation is flagged`() {
        assertEquals(listOf(IssueCode.EMPTY_REPORT), codes(validator.validate(VisitReport(), "Patientin geht es gut")))
        assertTrue(validator.validate(VisitReport(), "").issues.isEmpty())
    }
}

class VisitReportExtractorTest {

    private val good = """{"patient_name":null,"vitals":[{"type":"pulse","value":72,"value2":null,"unit":null}],"care_tasks":[],"observations":[],"patient_statements":[],"follow_ups":[]}"""

    @Test fun `first answer used when it parses`() = runBlocking {
        val requests = mutableListOf<StructuredRequest>()
        val r = VisitReportExtractor({ requests += it; good }).extract("Puls 72")
        r as ExtractionResult.Success
        assertEquals(1, r.attempts)
        assertEquals(72.0, r.validated.report.vital(VitalType.PULSE)!!.value, 0.0)
        assertEquals(VisitReportSchema.json, requests[0].jsonSchema)
        assertTrue(requests[0].prompt.contains("Puls 72"))
    }

    @Test fun `cut-off answer is retried with a stricter prompt and more tokens`() = runBlocking {
        val requests = mutableListOf<StructuredRequest>()
        val answers = ArrayDeque(listOf("{\"vitals\": [", good))
        val r = VisitReportExtractor({ requests += it; answers.removeFirst() }, maxOutputTokens = 500).extract("Puls 72")
        assertTrue(r is ExtractionResult.Success)
        assertEquals(2, r.attempts)
        assertEquals(listOf(500, 1000), requests.map { it.maxOutputTokens })
        assertTrue(requests[1].prompt.contains("ausschließlich"))
    }

    @Test fun `model errors become a failure, never an exception`() = runBlocking {
        val r = VisitReportExtractor({ throw IllegalStateException("GPU lost") }).extract("Puls 72")
        r as ExtractionResult.Failure
        assertTrue(r.message, r.message.contains("GPU lost"))
        assertEquals(2, r.attempts)
    }

    @Test fun `blank dictation fails without calling the model`() = runBlocking {
        var called = false
        val r = VisitReportExtractor({ called = true; good }).extract("   ")
        assertTrue(r is ExtractionResult.Failure)
        assertFalse(called)
    }
}

class VitalSuggestionsTest {
    private val t = "Frau Müller, Puls 78, Temperatur 37,2. Blutdruck 140 zu 90."

    @Test fun `suggests the value that was said`() {
        val s = VitalSuggestions.spokenAlternative(VitalSign(VitalType.TEMPERATURE, 37.8), t)!!
        assertEquals(37.2, s.value, 1e-9)
        assertEquals(ValueSource.MANUAL, s.source)
    }

    @Test fun `fixes only the wrong half of a blood pressure`() {
        val s = VitalSuggestions.spokenAlternative(VitalSign(VitalType.BLOOD_PRESSURE, 140.0, 80.0), t)!!
        assertEquals(140.0, s.value, 0.0)
        assertEquals(90.0, s.secondaryValue!!, 0.0)
    }

    @Test fun `no suggestion when the value was said or nothing plausible is near`() {
        assertNull(VitalSuggestions.spokenAlternative(VitalSign(VitalType.PULSE, 78.0), t))
        assertNull(VitalSuggestions.spokenAlternative(VitalSign(VitalType.OXYGEN_SATURATION, 96.0), t))
    }
}

class EnglishSupportTest {
    private val en = com.ramesh.care.core.i18n.Language.EN

    @Test fun `English number words`() {
        assertEquals(listOf(140.0, 90.0), EnglishNumbers.extract("blood pressure one hundred forty over ninety"))
        assertEquals(listOf(120.0), EnglishNumbers.extract("a hundred and twenty"))
        assertEquals(listOf(36.8), EnglishNumbers.extract("temp thirty-six point eight"))
        assertEquals(listOf(98.0), EnglishNumbers.extract("sats ninety eight percent"))
        assertTrue(EnglishNumbers.extract("Mrs Miller seemed fine").isEmpty())
    }

    @Test fun `validator accepts English number words and words issues in English`() {
        val v = VisitReportValidator()
        assertTrue(v.validate(VisitReport(vitals = listOf(VitalSign(VitalType.PULSE, 72.0))), "pulse seventy two").issues.isEmpty())
        val r = v.validate(VisitReport(vitals = listOf(VitalSign(VitalType.TEMPERATURE, 37.8))), "temperature 37.2")
        assertEquals("Temperature: 37.8 was not said in the dictation. Please check.", r.issues.single().text(en))
        assertEquals("Temperatur: 37,8 kommt im Diktat nicht vor. Bitte prüfen.", r.issues.single().message)
        assertEquals(37.2, VitalSuggestions.spokenAlternative(VitalSign(VitalType.TEMPERATURE, 37.8), "temperature 37.2")!!.value, 1e-9)
    }

    @Test fun `English prompt and failure texts`() = runBlocking {
        val p = ExtractionPrompt.build("pulse 72", language = en)
        assertTrue(p.startsWith("You are a documentation assistant"))
        assertTrue(p.contains("pulse 72"))
        val f = VisitReportExtractor({ throw IllegalStateException("GPU lost") }).extract("pulse 72", en) as ExtractionResult.Failure
        assertEquals("The report model failed: GPU lost", f.text(en))
        assertEquals(ExtractionResult.FailureReason.MODEL_ERROR, f.reason)
    }
}
