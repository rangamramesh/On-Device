package com.ramesh.care.core.report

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
 * Something about a report the nurse must look at.
 *
 * @property field Where it is, e.g. "vitals[0]".
 * @property message German text for the review screen.
 */
data class ValidationIssue(val severity: IssueSeverity, val code: IssueCode, val field: String, val message: String)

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
 *   mistakes ("14 zu 90").
 * - Every spoken value must appear in the dictation. A value that does not is flagged as a
 *   possible invention of the language model. This is the main safety net of the pipeline.
 *
 * Ranges are deliberately wide: the validator catches mistakes, it does not judge the patient's
 * condition (that is Phase 2's alerting).
 */
class VisitReportValidator {

    fun validate(report: VisitReport, transcript: String): ValidatedReport {
        val issues = mutableListOf<ValidationIssue>()
        val spokenNumbers = GermanNumbers.extract(transcript)

        val vitals = report.vitals.mapIndexed { i, v -> normalise(v, "vitals[$i]", issues) }
        vitals.forEachIndexed { i, v ->
            val field = "vitals[$i]"
            checkRange(v, field, issues)
            if (v.source == ValueSource.SPOKEN) checkSpoken(v, field, spokenNumbers, issues)
        }
        vitals.groupBy { it.type }.filter { it.value.size > 1 }.keys.forEach { type ->
            val first = vitals.indexOfFirst { it.type == type }
            issues += ValidationIssue(
                IssueSeverity.WARNING, IssueCode.DUPLICATE_VITAL, "vitals[$first]",
                "${type.germanLabel} wurde mehrfach erkannt. Bitte prüfen, welcher Wert gilt.",
            )
        }

        val cleaned = report.copy(
            patientName = report.patientName?.trim()?.takeIf { it.isNotEmpty() },
            vitals = vitals,
            careTasks = report.careTasks.filter { it.description.isNotBlank() }.distinct(),
            observations = report.observations.filter { it.text.isNotBlank() }.distinct(),
        )
        if (cleaned.isEmpty && transcript.isNotBlank()) {
            issues += ValidationIssue(
                IssueSeverity.WARNING, IssueCode.EMPTY_REPORT, "report",
                "Aus dem Diktat wurde nichts übernommen. Bitte Bericht manuell ergänzen.",
            )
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
                        issues += ValidationIssue(
                            IssueSeverity.WARNING, IssueCode.UNIT_ASSUMED, field,
                            "Keine Einheit genannt. Wert als mmol/l gelesen, bitte prüfen.",
                        )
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
                issues += ValidationIssue(
                    IssueSeverity.ERROR, IssueCode.OUT_OF_RANGE, field,
                    "${v.type.germanLabel} ${fmt(value)} ${v.unit} ist nicht möglich (erwartet ${fmt(range.start)}–${fmt(range.endInclusive)}). Wahrscheinlich falsch erkannt.",
                )
            }
        }
        when (v.type) {
            VitalType.BLOOD_PRESSURE -> {
                val dia = v.secondaryValue
                outOfRange(50.0..300.0)
                if (dia == null) {
                    issues += ValidationIssue(
                        IssueSeverity.ERROR, IssueCode.MISSING_SECONDARY_VALUE, field,
                        "Beim Blutdruck fehlt der diastolische Wert.",
                    )
                } else {
                    outOfRange(20.0..200.0, dia)
                    if (v.value <= dia) {
                        issues += ValidationIssue(
                            IssueSeverity.ERROR, IssueCode.SYSTOLIC_NOT_ABOVE_DIASTOLIC, field,
                            "Systolischer Wert (${fmt(v.value)}) muss höher sein als der diastolische (${fmt(dia)}).",
                        )
                    }
                }
            }
            VitalType.PULSE -> outOfRange(20.0..250.0)
            VitalType.TEMPERATURE -> outOfRange(30.0..43.5)
            VitalType.OXYGEN_SATURATION -> outOfRange(50.0..100.0)
            VitalType.BLOOD_GLUCOSE -> if (v.unit == "mmol/l") outOfRange(1.0..40.0) else outOfRange(20.0..800.0)
            VitalType.RESPIRATORY_RATE -> outOfRange(4.0..70.0)
            VitalType.WEIGHT -> outOfRange(20.0..350.0)
            VitalType.PAIN_SCORE -> outOfRange(0.0..10.0)
        }
    }

    private fun checkSpoken(v: VitalSign, field: String, spoken: List<Double>, issues: MutableList<ValidationIssue>) {
        val missing = listOfNotNull(v.value, v.secondaryValue).filter { value -> spoken.none { kotlin.math.abs(it - value) < 0.001 } }
        if (missing.isNotEmpty()) {
            issues += ValidationIssue(
                IssueSeverity.WARNING, IssueCode.NOT_IN_DICTATION, field,
                "${v.type.germanLabel}: ${missing.joinToString(" und ") { fmt(it) }} kommt im Diktat nicht vor. Bitte prüfen.",
            )
        }
    }

    private fun fmt(v: Double): String =
        if (v == Math.floor(v)) v.toLong().toString() else v.toString().replace('.', ',')
}
