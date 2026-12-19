package com.ramesh.care.core.eval

import com.ramesh.care.core.report.VisitReport
import com.ramesh.care.core.report.VitalSign
import kotlin.math.abs

/** True positives, false positives and false negatives of one kind of item. */
data class Counts(val tp: Int = 0, val fp: Int = 0, val fn: Int = 0) {
    val precision: Double get() = if (tp + fp == 0) 1.0 else tp.toDouble() / (tp + fp)
    val recall: Double get() = if (tp + fn == 0) 1.0 else tp.toDouble() / (tp + fn)
    val f1: Double get() = if (precision + recall == 0.0) 0.0 else 2 * precision * recall / (precision + recall)

    operator fun plus(o: Counts) = Counts(tp + o.tp, fp + o.fp, fn + o.fn)
}

/** How close one extracted report is to the expected one. */
data class ReportScore(
    val vitals: Counts,
    val careTaskCategories: Counts,
    val observationCategories: Counts,
    val followUps: Counts,
) {
    /** Vitals that were reported but not expected: the costliest mistake. */
    val wrongVitals: Int get() = vitals.fp

    /** Every vital exactly right and the same kinds of care task. */
    val exact: Boolean get() = vitals.fp == 0 && vitals.fn == 0 && careTaskCategories.fp == 0 && careTaskCategories.fn == 0

    operator fun plus(o: ReportScore) = ReportScore(
        vitals + o.vitals,
        careTaskCategories + o.careTaskCategories,
        observationCategories + o.observationCategories,
        followUps + o.followUps,
    )

    companion object {
        val ZERO = ReportScore(Counts(), Counts(), Counts(), Counts())
    }
}

/**
 * Compares an extracted [VisitReport] with the expected one.
 *
 * Vitals must match in type and value (and diastolic for blood pressure). Care tasks and
 * observations are compared by category, because their free-text wording legitimately varies.
 * Follow-ups count as one item: either the report has the needed next steps or it doesn't.
 */
object ReportScorer {

    private const val TOLERANCE = 0.051

    fun score(expected: VisitReport, actual: VisitReport): ReportScore = ReportScore(
        vitals = matchVitals(expected.vitals, actual.vitals),
        careTaskCategories = multiset(expected.careTasks.map { it.category }, actual.careTasks.map { it.category }),
        observationCategories = multiset(
            expected.observations.map { it.category }.distinct(),
            actual.observations.map { it.category }.distinct(),
        ),
        followUps = presence(expected.followUps.isNotEmpty(), actual.followUps.isNotEmpty()),
    )

    private fun matchVitals(expected: List<VitalSign>, actual: List<VitalSign>): Counts {
        val unmatched = actual.toMutableList()
        var tp = 0
        for (e in expected) {
            val hit = unmatched.firstOrNull { a -> a.type == e.type && close(a.value, e.value) && closeOrNull(a.secondaryValue, e.secondaryValue) }
            if (hit != null) { tp++; unmatched.remove(hit) }
        }
        return Counts(tp = tp, fp = unmatched.size, fn = expected.size - tp)
    }

    private fun <T> multiset(expected: List<T>, actual: List<T>): Counts {
        val left = actual.toMutableList()
        var tp = 0
        for (e in expected) if (left.remove(e)) tp++
        return Counts(tp = tp, fp = left.size, fn = expected.size - tp)
    }

    private fun presence(expected: Boolean, actual: Boolean) = when {
        expected && actual -> Counts(tp = 1)
        expected -> Counts(fn = 1)
        actual -> Counts(fp = 1)
        else -> Counts()
    }

    private fun close(a: Double, b: Double) = abs(a - b) < TOLERANCE
    private fun closeOrNull(a: Double?, b: Double?) = if (a == null || b == null) a == b else close(a, b)
}
