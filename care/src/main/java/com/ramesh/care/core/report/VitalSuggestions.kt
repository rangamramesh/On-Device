package com.ramesh.care.core.report

import kotlin.math.abs

/** Physically possible values per vital type: shared by validation and suggestions. */
object VitalRanges {
    val DIASTOLIC = 20.0..200.0

    fun of(type: VitalType, unit: String): ClosedFloatingPointRange<Double> = when (type) {
        VitalType.BLOOD_PRESSURE -> 50.0..300.0
        VitalType.PULSE -> 20.0..250.0
        VitalType.TEMPERATURE -> 30.0..43.5
        VitalType.OXYGEN_SATURATION -> 50.0..100.0
        VitalType.BLOOD_GLUCOSE -> if (unit == "mmol/l") 1.0..40.0 else 20.0..800.0
        VitalType.RESPIRATORY_RATE -> 4.0..70.0
        VitalType.WEIGHT -> 20.0..350.0
        VitalType.PAIN_SCORE -> 0.0..10.0
    }
}

/**
 * For a value flagged as not said in the dictation, finds what probably was said: the number in
 * the dictation closest to the reported one that is possible for that kind of value and within 30 %
 * of it. "Temperatur 37,2" reported as 37,8 gives 37,2. Returns null when nothing fits, so the
 * review screen only offers a one-tap fix when there is a clear candidate.
 */
object VitalSuggestions {

    /** Words a nurse uses to introduce each value. */
    private val LABELS = mapOf(
        VitalType.BLOOD_PRESSURE to listOf("blutdruck", "rr", "blood pressure", "bp"),
        VitalType.PULSE to listOf("puls", "herzfrequenz", "pulse", "heart rate"),
        VitalType.TEMPERATURE to listOf("temperatur", "temp", "fieber", "temperature", "fever"),
        VitalType.OXYGEN_SATURATION to listOf("sättigung", "sauerstoff", "spo2", "saturation", "oxygen", "sats"),
        VitalType.BLOOD_GLUCOSE to listOf("blutzucker", "bz", "zucker", "blood sugar", "glucose", "sugar"),
        VitalType.RESPIRATORY_RATE to listOf("atemfrequenz", "atmung", "respiratory rate", "breathing"),
        VitalType.WEIGHT to listOf("gewicht", "kilo", "kg", "weight"),
        VitalType.PAIN_SCORE to listOf("schmerz", "pain"),
    )
    private const val WINDOW = 50

    fun spokenAlternative(v: VitalSign, transcript: String): VitalSign? {
        val all = (GermanNumbers.extract(transcript) + EnglishNumbers.extract(transcript))
        fun said(x: Double) = all.any { abs(it - x) < 0.001 }
        val mainOk = said(v.value)
        val secondary = v.secondaryValue
        val secondaryOk = secondary == null || said(secondary)
        if (mainOk && secondaryOk) return null

        // Only numbers spoken right after this value's own word ("Temperatur 37,2") are candidates
        val near = numbersAfterLabel(v.type, transcript)
        if (near.isEmpty()) return null
        fun nearest(x: Double, range: ClosedFloatingPointRange<Double>): Double? =
            near.filter { it in range && abs(it - x) <= abs(x) * 0.3 && abs(it - x) >= 0.001 }.minByOrNull { abs(it - x) }

        val newMain = if (mainOk) v.value else nearest(v.value, VitalRanges.of(v.type, v.unit)) ?: return null
        val newSecondary = if (secondaryOk) secondary else nearest(secondary!!, VitalRanges.DIASTOLIC) ?: return null
        return v.copy(value = newMain, secondaryValue = newSecondary, source = ValueSource.MANUAL)
    }

    private fun numbersAfterLabel(type: VitalType, transcript: String): List<Double> {
        val lower = transcript.lowercase()
        val numbers = GermanNumbers.extractWithPositions(transcript) + EnglishNumbers.extractWithPositions(transcript)
        val starts = LABELS.getValue(type).flatMap { label ->
            Regex("""(?<![\p{L}])${Regex.escape(label)}""").findAll(lower).map { it.range.last + 1 }.toList()
        }
        return numbers.filter { (pos, _) -> starts.any { pos >= it && pos - it <= WINDOW } }.map { it.second }
    }
}
