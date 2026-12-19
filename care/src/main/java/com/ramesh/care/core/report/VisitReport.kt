package com.ramesh.care.core.report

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
enum class VitalType(val jsonName: String, val defaultUnit: String, val germanLabel: String) {
    BLOOD_PRESSURE("blood_pressure", "mmHg", "Blutdruck"),
    PULSE("pulse", "/min", "Puls"),
    TEMPERATURE("temperature", "°C", "Temperatur"),
    OXYGEN_SATURATION("oxygen_saturation", "%", "Sauerstoffsättigung"),
    BLOOD_GLUCOSE("blood_glucose", "mg/dl", "Blutzucker"),
    RESPIRATORY_RATE("respiratory_rate", "/min", "Atemfrequenz"),
    WEIGHT("weight", "kg", "Gewicht"),
    PAIN_SCORE("pain_score", "NRS", "Schmerzskala");

    companion object {
        fun fromJson(name: String?): VitalType? = entries.firstOrNull { it.jsonName == name?.trim()?.lowercase() }
    }
}

/** Kinds of care given during a visit (roughly the SGB V / SGB XI service groups). */
enum class CareTaskCategory(val jsonName: String, val germanLabel: String) {
    MEDICATION("medication", "Medikamentengabe"),
    INJECTION("injection", "Injektion"),
    WOUND_CARE("wound_care", "Wundversorgung"),
    PERSONAL_HYGIENE("personal_hygiene", "Körperpflege"),
    MOBILITY("mobility", "Mobilisation"),
    NUTRITION("nutrition", "Ernährung"),
    COMPRESSION("compression", "Kompression"),
    CATHETER_STOMA("catheter_stoma", "Katheter/Stoma"),
    OTHER("other", "Sonstiges");

    companion object {
        fun fromJson(name: String?): CareTaskCategory = entries.firstOrNull { it.jsonName == name?.trim()?.lowercase() } ?: OTHER
    }
}

/** Kinds of observation about the patient. */
enum class ObservationCategory(val jsonName: String, val germanLabel: String) {
    GENERAL_CONDITION("general_condition", "Allgemeinzustand"),
    SKIN("skin", "Haut"),
    MENTAL_STATE("mental_state", "Psyche/Kognition"),
    PAIN("pain", "Schmerz"),
    NUTRITION_HYDRATION("nutrition_hydration", "Ernährung/Trinken"),
    ELIMINATION("elimination", "Ausscheidung"),
    SLEEP("sleep", "Schlaf"),
    FALL_RISK("fall_risk", "Sturz"),
    OTHER("other", "Sonstiges");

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
    /** Human-readable value, e.g. "140/90 mmHg" or "36,8 °C" (German decimal comma). */
    fun display(): String {
        val main = if (secondaryValue != null) "${fmt(value)}/${fmt(secondaryValue)}" else fmt(value)
        return "$main $unit"
    }

    private fun fmt(v: Double): String =
        if (v == Math.floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString().replace('.', ',')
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
