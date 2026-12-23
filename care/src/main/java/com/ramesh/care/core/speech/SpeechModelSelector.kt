package com.ramesh.care.core.speech

/** What the selector knows about this phone. */
data class SpeechDeviceInfo(
    val totalRamGb: Double,
    /** Measured real-time factor per model id (processing time / audio length), if benchmarked. */
    val measuredRealTimeFactor: Map<String, Double> = emptyMap(),
)

/** The selector's answer, with the reasons it skipped better models (shown in settings). */
data class SpeechModelChoice(val model: SpeechModelSpec?, val skipped: List<Pair<SpeechModelSpec, String>>) {
    val reason: String
        get() = when {
            model != null && skipped.isEmpty() -> "${model.displayName}: best model, fits this phone"
            model != null -> "${model.displayName}; skipped " + skipped.joinToString("; ") { (s, why) -> "${s.displayName} ($why)" }
            else -> "No speech model fits this phone: " + skipped.joinToString("; ") { (s, why) -> "${s.displayName} ($why)" }
        }
}

/**
 * Picks the best speech model that fits this phone, in catalog order (best first).
 *
 * A model is skipped when it doesn't cover the language, when the phone has less RAM than the model
 * needs, or when a benchmark showed it slower than [maxRealTimeFactor] (a 60-second dictation
 * would then take longer than [maxRealTimeFactor] minutes to recognise).
 */
class SpeechModelSelector(private val maxRealTimeFactor: Double = 0.5) {

    init {
        require(maxRealTimeFactor > 0) { "maxRealTimeFactor must be positive" }
    }

    fun choose(catalog: SpeechModelCatalog, device: SpeechDeviceInfo, language: String): SpeechModelChoice {
        val skipped = mutableListOf<Pair<SpeechModelSpec, String>>()
        for (spec in catalog.models) {
            val why = rejection(spec, device, language)
            if (why == null) return SpeechModelChoice(spec, skipped)
            skipped += spec to why
        }
        return SpeechModelChoice(null, skipped)
    }

    private fun rejection(spec: SpeechModelSpec, device: SpeechDeviceInfo, language: String): String? {
        if (!spec.supports(language)) return "no ${language.lowercase()}"
        // Phones report a little less than their nominal RAM (an "8 GB" phone shows ~7.4 GB)
        if (device.totalRamGb + RAM_TOLERANCE_GB < spec.minRamGb) return "needs ${spec.minRamGb} GB RAM, phone has ${"%.1f".format(device.totalRamGb)} GB"
        val rtf = device.measuredRealTimeFactor[spec.id]
        if (rtf != null && rtf > maxRealTimeFactor) return "too slow here: ${"%.2f".format(rtf)}× real time"
        return null
    }

    private companion object {
        const val RAM_TOLERANCE_GB = 0.75
    }
}
