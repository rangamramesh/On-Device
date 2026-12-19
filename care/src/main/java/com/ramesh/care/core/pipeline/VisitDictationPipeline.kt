package com.ramesh.care.core.pipeline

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

    data class Failed(val message: String) : DictationState()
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
    private val language: String = "de",
) {
    private val _state = MutableStateFlow<DictationState>(DictationState.Idle)
    val state: StateFlow<DictationState> = _state.asStateFlow()

    private val busy = Mutex()

    /**
     * Processes one recording. Only one runs at a time; a second call waits for the first.
     * @return The final state, [DictationState.Done] or [DictationState.Failed].
     */
    suspend fun process(audio: PcmAudio): DictationState = busy.withLock {
        try {
            _state.value = DictationState.Transcribing(0f)
            val transcript = speech.transcribe(audio, language) { p ->
                _state.value = DictationState.Transcribing(p.coerceIn(0f, 1f))
            }
            if (transcript.isBlank) {
                return finish(DictationState.Failed("Es wurde keine Sprache erkannt. Bitte näher am Mikrofon erneut diktieren."))
            }
            _state.value = DictationState.Extracting(transcript)
            finish(DictationState.Done(transcript, extractor.extract(transcript.text)))
        } catch (e: CancellationException) {
            _state.value = DictationState.Idle
            throw e
        } catch (e: Exception) {
            finish(DictationState.Failed("Spracherkennung fehlgeschlagen: ${e.message ?: e.javaClass.simpleName}"))
        }
    }

    /** Re-runs only the extraction, e.g. after the nurse corrected the transcript by hand. */
    suspend fun reextract(transcript: Transcript): DictationState = busy.withLock {
        try {
            _state.value = DictationState.Extracting(transcript)
            finish(DictationState.Done(transcript, extractor.extract(transcript.text)))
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
