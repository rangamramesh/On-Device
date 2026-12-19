package com.ramesh.care.core.report

import com.ramesh.care.core.i18n.Language

/** Where a value came from. Shown next to every value so nurses know what to double-check. */
enum class ValueSource {
    /** Extracted from the nurse's dictation by the language model. */
    SPOKEN,

    /** Read from a Bluetooth measuring device (Phase 2). */
    DEVICE,

    /** Typed or corrected by the nurse on the review screen. */
    MANUAL,
}

/**
 * Measurements a home-care visit can record.
 *
 * @property jsonName Name used in the model's JSON output.
 * @property defaultUnit Unit stored when the dictation names none.
 */
enum class VitalType(val jsonName: String, val defaultUnit: String, val germanLabel: String, val englishLabel: String) {
    BLOOD_PRESSURE("blood_pressure", "mmHg", "Blutdruck", "Blood pressure"),
    PULSE("pulse", "/min", "Puls", "Pulse"),
    TEMPERATURE("temperature", "°C", "Temperatur", "Temperature"),
    OXYGEN_SATURATION("oxygen_saturation", "%", "Sauerstoffsättigung", "Oxygen saturation"),
    BLOOD_GLUCOSE("blood_glucose", "mg/dl", "Blutzucker", "Blood sugar"),
    RESPIRATORY_RATE("respiratory_rate", "/min", "Atemfrequenz", "Respiratory rate"),
    WEIGHT("weight", "kg", "Gewicht", "Weight"),
    PAIN_SCORE("pain_score", "NRS", "Schmerzskala", "Pain score");

    fun label(language: Language): String = if (language == Language.DE) germanLabel else englishLabel

    companion object {
        fun fromJson(name: String?): VitalType? = entries.firstOrNull { it.jsonName == name?.trim()?.lowercase() }
    }
}

/** Kinds of care given during a visit (roughly the SGB V / SGB XI service groups). */
enum class CareTaskCategory(val jsonName: String, val germanLabel: String, val englishLabel: String) {
    MEDICATION("medication", "Medikamentengabe", "Medication"),
    INJECTION("injection", "Injektion", "Injection"),
    WOUND_CARE("wound_care", "Wundversorgung", "Wound care"),
    PERSONAL_HYGIENE("personal_hygiene", "Körperpflege", "Personal hygiene"),
    MOBILITY("mobility", "Mobilisation", "Mobility"),
    NUTRITION("nutrition", "Ernährung", "Nutrition"),
    COMPRESSION("compression", "Kompression", "Compression"),
    CATHETER_STOMA("catheter_stoma", "Katheter/Stoma", "Catheter/stoma"),
    OTHER("other", "Sonstiges", "Other");

    fun label(language: Language): String = if (language == Language.DE) germanLabel else englishLabel

    companion object {
        fun fromJson(name: String?): CareTaskCategory = entries.firstOrNull { it.jsonName == name?.trim()?.lowercase() } ?: OTHER
    }
}

/** Kinds of observation about the patient. */
enum class ObservationCategory(val jsonName: String, val germanLabel: String, val englishLabel: String) {
    GENERAL_CONDITION("general_condition", "Allgemeinzustand", "General condition"),
    SKIN("skin", "Haut", "Skin"),
    MENTAL_STATE("mental_state", "Psyche/Kognition", "Mood/cognition"),
    PAIN("pain", "Schmerz", "Pain"),
    NUTRITION_HYDRATION("nutrition_hydration", "Ernährung/Trinken", "Eating/drinking"),
    ELIMINATION("elimination", "Ausscheidung", "Elimination"),
    SLEEP("sleep", "Schlaf", "Sleep"),
    FALL_RISK("fall_risk", "Sturz", "Falls"),
    OTHER("other", "Sonstiges", "Other");

    fun label(language: Language): String = if (language == Language.DE) germanLabel else englishLabel

    companion object {
        fun fromJson(name: String?): ObservationCategory = entries.firstOrNull { it.jsonName == name?.trim()?.lowercase() } ?: OTHER
    }
}

/**
 * One measurement.
 *
 * @property value The value; for blood pressure the systolic value.
 * @property secondaryValue Only for blood pressure: the diastolic value.
 */
data class VitalSign(
    val type: VitalType,
    val value: Double,
    val secondaryValue: Double? = null,
    val unit: String = type.defaultUnit,
    val source: ValueSource = ValueSource.SPOKEN,
) {
    /** Human-readable value, e.g. "140/90 mmHg", "36.8 °C" or in German "36,8 °C". */
    fun display(language: Language = Language.DE): String {
        val main = if (secondaryValue != null) "${formatValue(value, language)}/${formatValue(secondaryValue, language)}" else formatValue(value, language)
        return "$main $unit"
    }
}

data class CareTask(val category: CareTaskCategory, val description: String)

data class Observation(val category: ObservationCategory, val text: String)

/**
 * The structured record of one home-care visit, built from the nurse's dictation.
 *
 * Nothing in it is final until the nurse confirms it on the review screen; every value keeps its
 * [ValueSource].
 */
data class VisitReport(
    val patientName: String? = null,
    val vitals: List<VitalSign> = emptyList(),
    val careTasks: List<CareTask> = emptyList(),
    val observations: List<Observation> = emptyList(),
    /** What the patient said, in their words as the nurse reported them. */
    val patientStatements: List<String> = emptyList(),
    /** Things to do next, e.g. "Hausarzt informieren". */
    val followUps: List<String> = emptyList(),
) {
    val isEmpty: Boolean
        get() = vitals.isEmpty() && careTasks.isEmpty() && observations.isEmpty() &&
            patientStatements.isEmpty() && followUps.isEmpty()

    fun vital(type: VitalType): VitalSign? = vitals.firstOrNull { it.type == type }
}

/** 140 → "140"; 36.8 → "36.8", or "36,8" in German. */
fun formatValue(v: Double, language: Language): String {
    val plain = if (v == Math.floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString()
    return if (language == Language.DE) plain.replace('.', ',') else plain
}
