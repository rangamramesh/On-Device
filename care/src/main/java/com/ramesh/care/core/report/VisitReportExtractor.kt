package com.ramesh.care.core.report

import com.ramesh.care.core.i18n.Language
import kotlinx.coroutines.CancellationException

/**
 * One request for JSON output that must follow [jsonSchema].
 *
 * @property prompt The whole user turn (instruction and dictation).
 * @property maxOutputTokens Upper bound for the answer, so a looping model can't run forever.
 */
data class StructuredRequest(val prompt: String, val jsonSchema: String, val maxOutputTokens: Int)

/**
 * A language model that can answer in JSON. On the phone this is Gemma through LiteRT-LM with
 * constrained decoding (see `LiteRtStructuredGenerator`); in tests it is a fake.
 */
fun interface StructuredGenerator {
    /** Returns the model's raw answer. May throw if the model fails. */
    suspend fun generateJson(request: StructuredRequest): String
}

/** Outcome of turning a dictation into a report. */
sealed class ExtractionResult {
    abstract val attempts: Int

    data class Success(val validated: ValidatedReport, val rawOutput: String, override val attempts: Int) : ExtractionResult()

    /**
     * No usable report. The transcript is still there, so the nurse can type the report instead.
     * @property detail Technical detail (the model's error), if any.
     * @property rawOutput The model's last answer, if any, for debugging.
     */
    data class Failure(val reason: FailureReason, val detail: String?, val rawOutput: String?, override val attempts: Int) : ExtractionResult() {
        fun text(language: Language): String {
            val de = language == Language.DE
            return when (reason) {
                FailureReason.EMPTY_DICTATION -> if (de) "Das Diktat ist leer." else "The dictation is empty."
                FailureReason.MODEL_ERROR -> (if (de) "Das Sprachmodell ist fehlgeschlagen" else "The report model failed") + (detail?.let { ": $it" } ?: ".")
                FailureReason.INCOMPLETE_ANSWER -> if (de) "Die Antwort des Sprachmodells war unvollständig." else "The report model's answer was incomplete."
            }
        }

        /** German text, as used in logs and tests. */
        val message: String get() = text(Language.DE)
    }

    enum class FailureReason { EMPTY_DICTATION, MODEL_ERROR, INCOMPLETE_ANSWER }
}

/**
 * Turns a dictation into a validated [VisitReport] with a language model.
 *
 * The first attempt uses the plain prompt. If the answer can't be parsed (usually because it hit
 * the token limit mid-object), a second attempt uses a stricter prompt and a larger limit. Model
 * errors are reported as [ExtractionResult.Failure], never thrown, except cancellation.
 */
class VisitReportExtractor(
    private val generator: StructuredGenerator,
    private val validator: VisitReportValidator = VisitReportValidator(),
    private val maxOutputTokens: Int = 768,
    private val maxAttempts: Int = 2,
) {
    init {
        require(maxOutputTokens > 0) { "maxOutputTokens must be positive" }
        require(maxAttempts >= 1) { "maxAttempts must be at least 1" }
    }

    /** @param language The dictation's language; the report's wording follows it. */
    suspend fun extract(transcript: String, language: Language = Language.DE): ExtractionResult {
        if (transcript.isBlank()) return ExtractionResult.Failure(ExtractionResult.FailureReason.EMPTY_DICTATION, null, null, 0)

        var lastOutput: String? = null
        var lastReason = ExtractionResult.FailureReason.MODEL_ERROR
        var lastDetail: String? = null
        for (attempt in 1..maxAttempts) {
            val request = StructuredRequest(
                prompt = ExtractionPrompt.build(transcript, strict = attempt > 1, language = language),
                jsonSchema = VisitReportSchema.json,
                maxOutputTokens = maxOutputTokens * attempt,
            )
            val output = try {
                generator.generateJson(request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastReason = ExtractionResult.FailureReason.MODEL_ERROR
                lastDetail = e.message ?: e.javaClass.simpleName
                continue
            }
            lastOutput = output
            val report = try {
                VisitReportParser.parse(output)
            } catch (e: VisitReportParser.ParseException) {
                lastReason = ExtractionResult.FailureReason.INCOMPLETE_ANSWER
                lastDetail = null
                continue
            }
            return ExtractionResult.Success(validator.validate(report, transcript), output, attempt)
        }
        return ExtractionResult.Failure(lastReason, lastDetail, lastOutput, maxAttempts)
    }
}
