package com.ramesh.care.core.pipeline

import com.ramesh.care.core.i18n.Language
import com.ramesh.care.core.report.ExtractionResult
import com.ramesh.care.core.report.VisitReportExtractor
import com.ramesh.care.core.speech.PcmAudio
import com.ramesh.care.core.speech.SpeechEngine
import com.ramesh.care.core.speech.Transcript
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Where a dictation is in the pipeline. The UI shows this. */
sealed class DictationState {
    object Idle : DictationState() { override fun toString() = "Idle" }
    data class Transcribing(val progress: Float) : DictationState()
    data class Extracting(val transcript: Transcript) : DictationState()

    /** Finished. [extraction] may be a failure; the transcript is always kept. */
    data class Done(val transcript: Transcript, val extraction: ExtractionResult) : DictationState()

    data class Failed(val reason: Reason, val detail: String? = null) : DictationState() {
        fun text(language: Language): String {
            val de = language == Language.DE
            return when (reason) {
                Reason.NO_SPEECH -> if (de) "Es wurde keine Sprache erkannt. Bitte näher am Mikrofon erneut diktieren." else "No speech was recognised. Please dictate again, closer to the microphone."
                Reason.RECOGNITION_FAILED -> (if (de) "Spracherkennung fehlgeschlagen" else "Speech recognition failed") + (detail?.let { ": $it" } ?: ".")
            }
        }

        /** German text, as used in logs and tests. */
        val message: String get() = text(Language.DE)
    }

    enum class Reason { NO_SPEECH, RECOGNITION_FAILED }
}

/**
 * Recording → text → structured report, all on the phone.
 *
 * Speech recognition and report extraction run one after the other, never at the same time, so
 * the two models don't compete for memory. The speech engine and language model must already be
 * loaded; this class only orchestrates and reports progress.
 */
class VisitDictationPipeline(
    private val speech: SpeechEngine,
    private val extractor: VisitReportExtractor,
) {
    private val _state = MutableStateFlow<DictationState>(DictationState.Idle)
    val state: StateFlow<DictationState> = _state.asStateFlow()

    private val busy = Mutex()

    /**
     * Processes one recording. Only one runs at a time; a second call waits for the first.
     * @return The final state, [DictationState.Done] or [DictationState.Failed].
     */
    suspend fun process(audio: PcmAudio, language: Language = Language.DE): DictationState = busy.withLock {
        try {
            _state.value = DictationState.Transcribing(0f)
            val transcript = speech.transcribe(audio, language.code) { p ->
                _state.value = DictationState.Transcribing(p.coerceIn(0f, 1f))
            }
            if (transcript.isBlank) {
                return finish(DictationState.Failed(DictationState.Reason.NO_SPEECH))
            }
            _state.value = DictationState.Extracting(transcript)
            finish(DictationState.Done(transcript, extractor.extract(transcript.text, language)))
        } catch (e: CancellationException) {
            _state.value = DictationState.Idle
            throw e
        } catch (e: Exception) {
            finish(DictationState.Failed(DictationState.Reason.RECOGNITION_FAILED, e.message ?: e.javaClass.simpleName))
        }
    }

    /** Re-runs only the extraction, e.g. after the nurse corrected the transcript by hand. */
    suspend fun reextract(transcript: Transcript, language: Language = Language.DE): DictationState = busy.withLock {
        try {
            _state.value = DictationState.Extracting(transcript)
            finish(DictationState.Done(transcript, extractor.extract(transcript.text, language)))
        } catch (e: CancellationException) {
            _state.value = DictationState.Idle
            throw e
        }
    }

    fun reset() {
        if (!busy.isLocked) _state.value = DictationState.Idle
    }

    private fun finish(state: DictationState): DictationState {
        _state.value = state
        return state
    }
}
