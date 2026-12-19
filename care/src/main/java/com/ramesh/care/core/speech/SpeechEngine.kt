package com.ramesh.care.core.speech

import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** Lifecycle of a [SpeechEngine]. */
sealed class SpeechEngineState {
    object Idle : SpeechEngineState() { override fun toString() = "Idle" }
    object Loading : SpeechEngineState() { override fun toString() = "Loading" }
    data class Ready(val modelId: String) : SpeechEngineState()
    data class Error(val message: String) : SpeechEngineState()
}

/** A speech model whose files are on the device. */
data class InstalledSpeechModel(val spec: SpeechModelSpec, val directory: File) {
    /** Absolute path of the file that plays [role] for this model. */
    fun path(role: SpeechFileRole): String {
        val name = requireNotNull(spec.files[role]) { "Model ${spec.id} has no ${role.name.lowercase()} file" }
        return File(directory, name).absolutePath
    }
}

/** One piece of recognised speech, with where it sits in the recording. */
data class TranscriptSegment(val text: String, val startSeconds: Double, val endSeconds: Double)

/**
 * What a [SpeechEngine] heard.
 *
 * @property processingSeconds Wall-clock time spent recognising.
 * @property realTimeFactor [processingSeconds] divided by the audio's length: below 1 is faster
 *   than real time. Used to pick a model that is fast enough on this phone.
 */
data class Transcript(
    val text: String,
    val segments: List<TranscriptSegment>,
    val modelId: String,
    val language: String,
    val audioSeconds: Double,
    val processingSeconds: Double,
) {
    val realTimeFactor: Double get() = if (audioSeconds <= 0.0) 0.0 else processingSeconds / audioSeconds

    val isBlank: Boolean get() = text.isBlank()
}

/**
 * Turns speech into text on the phone. Implementations never send audio anywhere.
 *
 * Typical use:
 * ```
 * engine.load(installedModel)
 * val transcript = engine.transcribe(audio, language = "de")
 * engine.close()
 * ```
 */
interface SpeechEngine : AutoCloseable {

    val state: StateFlow<SpeechEngineState>

    /**
     * Loads [model]. Never throws for a bad or missing model: failures end in
     * [SpeechEngineState.Error]. Loading the model that is already loaded does nothing.
     */
    suspend fun load(model: InstalledSpeechModel)

    /**
     * Recognises [audio] (16 kHz mono). Long recordings are split at pauses first, so memory
     * stays flat however long the nurse speaks.
     *
     * @param language ISO 639-1 code such as "de". Used by models that need it (Whisper); others
     *   detect the language themselves.
     * @param onProgress Called with values from 0 to 1 as segments finish.
     * @throws IllegalStateException if the engine is not [SpeechEngineState.Ready].
     */
    suspend fun transcribe(audio: PcmAudio, language: String, onProgress: (Float) -> Unit = {}): Transcript

    /** Frees the model and returns to [SpeechEngineState.Idle]. Safe to call more than once. */
    override fun close()
}
