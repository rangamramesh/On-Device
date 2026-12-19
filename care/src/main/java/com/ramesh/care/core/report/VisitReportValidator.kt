package com.ramesh.care.core.report

import com.ramesh.care.core.i18n.Language

/** How serious a [ValidationIssue] is. */
enum class IssueSeverity {
    /** The value can't be right (impossible range, missing diastolic). Must be fixed before saving. */
    ERROR,

    /** The value may be wrong (not found in the dictation, unit guessed). The nurse should check it. */
    WARNING,
}

enum class IssueCode {
    OUT_OF_RANGE,
    MISSING_SECONDARY_VALUE,
    SYSTOLIC_NOT_ABOVE_DIASTOLIC,
    NOT_IN_DICTATION,
    UNIT_ASSUMED,
    DUPLICATE_VITAL,
    EMPTY_REPORT,
}

/**
 * Something about a report the nurse must look at. It carries the facts; [text] words them in
 * the app's language.
 *
 * @property field Where it is, e.g. "vitals[0]".
 * @property values The values concerned (the wrong value, or systolic and diastolic).
 * @property range The possible range, for [IssueCode.OUT_OF_RANGE].
 */
data class ValidationIssue(
    val severity: IssueSeverity,
    val code: IssueCode,
    val field: String,
    val vitalType: VitalType? = null,
    val unit: String = "",
    val values: List<Double> = emptyList(),
    val range: ClosedFloatingPointRange<Double>? = null,
) {
    fun text(language: Language): String = IssueMessages.text(this, language)

    /** German text, as used in logs and tests. */
    val message: String get() = text(Language.DE)
}

/** Wording of [ValidationIssue]s in English and German. */
object IssueMessages {
    fun text(i: ValidationIssue, lang: Language): String {
        val de = lang == Language.DE
        val label = i.vitalType?.label(lang).orEmpty()
        fun v(x: Double) = formatValue(x, lang)
        val values = i.values.joinToString(if (de) " und " else " and ") { v(it) }
        return when (i.code) {
            IssueCode.OUT_OF_RANGE -> {
                val r = i.range
                val span = if (r == null) "" else "${v(r.start)}–${v(r.endInclusive)}"
                if (de) "$label $values ${i.unit} ist nicht möglich (erwartet $span). Wahrscheinlich falsch erkannt."
                else "$label $values ${i.unit} is not possible (expected $span). Probably misheard."
            }
            IssueCode.MISSING_SECONDARY_VALUE ->
                if (de) "Beim Blutdruck fehlt der diastolische Wert." else "The diastolic blood pressure is missing."
            IssueCode.SYSTOLIC_NOT_ABOVE_DIASTOLIC -> {
                val sys = i.values.getOrElse(0) { 0.0 }
                val dia = i.values.getOrElse(1) { 0.0 }
                if (de) "Systolischer Wert (${v(sys)}) muss höher sein als der diastolische (${v(dia)})."
                else "Systolic (${v(sys)}) must be higher than diastolic (${v(dia)})."
            }
            IssueCode.NOT_IN_DICTATION ->
                if (de) "$label: $values kommt im Diktat nicht vor. Bitte prüfen."
                else "$label: $values was not said in the dictation. Please check."
            IssueCode.UNIT_ASSUMED ->
                if (de) "Keine Einheit genannt. Wert als mmol/l gelesen, bitte prüfen."
                else "No unit said. Read as mmol/l, please check."
            IssueCode.DUPLICATE_VITAL ->
                if (de) "$label wurde mehrfach erkannt. Bitte prüfen, welcher Wert gilt."
                else "$label was recorded more than once. Please check which value applies."
            IssueCode.EMPTY_REPORT ->
                if (de) "Aus dem Diktat wurde nichts übernommen. Bitte Bericht manuell ergänzen."
                else "Nothing was taken from the dictation. Please fill in the report by hand."
        }
    }
}

/** A report after normalisation, with everything that needs the nurse's attention. */
data class ValidatedReport(val report: VisitReport, val issues: List<ValidationIssue>) {
    val hasErrors: Boolean get() = issues.any { it.severity == IssueSeverity.ERROR }

    fun issuesFor(field: String): List<ValidationIssue> = issues.filter { it.field == field }
}

/**
 * Checks and normalises a [VisitReport] against the dictation it came from.
 *
 * - Units are written one way ("mmHg", "°C", "mg/dl" …); a blood sugar without a unit is read as
 *   mmol/l when the value only makes sense in mmol/l.
 * - Physically impossible values are errors; they are almost always recognition or extraction
 *   mistakes ("14 over 90").
 * - Every spoken value must appear in the dictation. A value that does not is flagged as a
 *   possible invention of the language model. This is the main safety net of the pipeline.
 *   Numbers count as said when spoken as digits, or as German or English number words.
 *
 * Ranges are deliberately wide: the validator catches mistakes, it does not judge the patient's
 * condition (that is Phase 2's alerting).
 */
class VisitReportValidator {

    fun validate(report: VisitReport, transcript: String): ValidatedReport {
        val issues = mutableListOf<ValidationIssue>()
        val spokenNumbers = GermanNumbers.extract(transcript) + EnglishNumbers.extract(transcript)

        val vitals = report.vitals.mapIndexed { i, v -> normalise(v, "vitals[$i]", issues) }
        vitals.forEachIndexed { i, v ->
            val field = "vitals[$i]"
            checkRange(v, field, issues)
            if (v.source == ValueSource.SPOKEN) checkSpoken(v, field, spokenNumbers, issues)
        }
        vitals.groupBy { it.type }.filter { it.value.size > 1 }.keys.forEach { type ->
            val first = vitals.indexOfFirst { it.type == type }
            issues += ValidationIssue(IssueSeverity.WARNING, IssueCode.DUPLICATE_VITAL, "vitals[$first]", vitalType = type)
        }

        val cleaned = report.copy(
            patientName = report.patientName?.trim()?.takeIf { it.isNotEmpty() },
            vitals = vitals,
            careTasks = report.careTasks.filter { it.description.isNotBlank() }.distinct(),
            observations = report.observations.filter { it.text.isNotBlank() }.distinct(),
        )
        if (cleaned.isEmpty && transcript.isNotBlank()) {
            issues += ValidationIssue(IssueSeverity.WARNING, IssueCode.EMPTY_REPORT, "report")
        }
        return ValidatedReport(cleaned, issues)
    }

    private fun normalise(v: VitalSign, field: String, issues: MutableList<ValidationIssue>): VitalSign {
        val unit = v.unit.trim().lowercase()
        return when (v.type) {
            VitalType.BLOOD_GLUCOSE -> {
                val mmol = unit.contains("mmol")
                val mg = unit.contains("mg")
                when {
                    mmol -> v.copy(unit = "mmol/l")
                    mg -> v.copy(unit = "mg/dl")
                    // No unit said: values under 35 only make sense as mmol/l
                    v.value < 35 -> {
                        issues += ValidationIssue(IssueSeverity.WARNING, IssueCode.UNIT_ASSUMED, field, vitalType = v.type)
                        v.copy(unit = "mmol/l")
                    }
                    else -> v.copy(unit = "mg/dl")
                }
            }
            else -> v.copy(unit = v.type.defaultUnit)
        }.let { if (it.type != VitalType.BLOOD_PRESSURE) it.copy(secondaryValue = null) else it }
    }

    private fun checkRange(v: VitalSign, field: String, issues: MutableList<ValidationIssue>) {
        fun outOfRange(range: ClosedFloatingPointRange<Double>, value: Double = v.value) {
            if (value !in range) {
                issues += ValidationIssue(IssueSeverity.ERROR, IssueCode.OUT_OF_RANGE, field, v.type, v.unit, listOf(value), range)
            }
        }
        outOfRange(VitalRanges.of(v.type, v.unit))
        if (v.type == VitalType.BLOOD_PRESSURE) {
            val dia = v.secondaryValue
            if (dia == null) {
                issues += ValidationIssue(IssueSeverity.ERROR, IssueCode.MISSING_SECONDARY_VALUE, field, v.type)
            } else {
                outOfRange(VitalRanges.DIASTOLIC, dia)
                if (v.value <= dia) {
                    issues += ValidationIssue(IssueSeverity.ERROR, IssueCode.SYSTOLIC_NOT_ABOVE_DIASTOLIC, field, v.type, v.unit, listOf(v.value, dia))
                }
            }
        }
    }

    private fun checkSpoken(v: VitalSign, field: String, spoken: List<Double>, issues: MutableList<ValidationIssue>) {
        val missing = listOfNotNull(v.value, v.secondaryValue).filter { value -> spoken.none { kotlin.math.abs(it - value) < 0.001 } }
        if (missing.isNotEmpty()) {
            issues += ValidationIssue(IssueSeverity.WARNING, IssueCode.NOT_IN_DICTATION, field, v.type, v.unit, missing)
        }
    }
}
