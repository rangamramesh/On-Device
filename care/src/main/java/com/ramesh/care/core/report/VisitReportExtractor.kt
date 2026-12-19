package com.ramesh.care.core.report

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
     * @property rawOutput The model's last answer, if any, for debugging.
     */
    data class Failure(val message: String, val rawOutput: String?, override val attempts: Int) : ExtractionResult()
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

    suspend fun extract(transcript: String): ExtractionResult {
        if (transcript.isBlank()) return ExtractionResult.Failure("Das Diktat ist leer.", null, 0)

        var lastOutput: String? = null
        var lastError = "Unbekannter Fehler"
        for (attempt in 1..maxAttempts) {
            val request = StructuredRequest(
                prompt = ExtractionPrompt.build(transcript, strict = attempt > 1),
                jsonSchema = VisitReportSchema.json,
                maxOutputTokens = maxOutputTokens * attempt,
            )
            val output = try {
                generator.generateJson(request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = "Das Sprachmodell ist fehlgeschlagen: ${e.message ?: e.javaClass.simpleName}"
                continue
            }
            lastOutput = output
            val report = try {
                VisitReportParser.parse(output)
            } catch (e: VisitReportParser.ParseException) {
                lastError = "Die Antwort des Sprachmodells war unvollständig."
                continue
            }
            return ExtractionResult.Success(validator.validate(report, transcript), output, attempt)
        }
        return ExtractionResult.Failure(lastError, lastOutput, maxAttempts)
    }
}
