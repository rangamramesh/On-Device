package com.ramesh.care.android

import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.ramesh.care.core.speech.AudioSegmenter
import com.ramesh.care.core.speech.InstalledSpeechModel
import com.ramesh.care.core.speech.PcmAudio
import com.ramesh.care.core.speech.SpeechEngine
import com.ramesh.care.core.speech.SpeechEngineState
import com.ramesh.care.core.speech.SpeechFileRole
import com.ramesh.care.core.speech.SpeechModelFamily
import com.ramesh.care.core.speech.Transcript
import com.ramesh.care.core.speech.TranscriptSegment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * [SpeechEngine] backed by sherpa-onnx (ONNX Runtime), running Parakeet TDT or Whisper fully on
 * the phone. Audio never leaves the device; this class has no network code.
 *
 * Recordings are split at pauses by [AudioSegmenter] and recognised piece by piece, so a five-minute
 * dictation needs no more memory than a 25-second one.
 *
 * @param dispatcher Where recognition runs. CPU-heavy, so [Dispatchers.Default].
 * @param numThreads ONNX Runtime threads. Four suits the big cores of current phones; more
 *   threads land on little cores and slow it down.
 */
class SherpaSpeechEngine(
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val numThreads: Int = defaultThreads(),
) : SpeechEngine {

    private val _state = MutableStateFlow<SpeechEngineState>(SpeechEngineState.Idle)
    override val state: StateFlow<SpeechEngineState> = _state.asStateFlow()

    private val mutex = Mutex()
    private var recognizer: OfflineRecognizer? = null
    private var loaded: InstalledSpeechModel? = null
    private var config: OfflineRecognizerConfig? = null

    override suspend fun load(model: InstalledSpeechModel) {
        mutex.withLock { loadLocked(model) }
    }

    private suspend fun loadLocked(model: InstalledSpeechModel) {
        if (_state.value is SpeechEngineState.Ready && loaded == model) return
        releaseNative()
        _state.value = SpeechEngineState.Loading

        val missing = model.spec.files.values.map { File(model.directory, it) }.filterNot { it.isFile }
        if (missing.isNotEmpty()) {
            _state.value = SpeechEngineState.Error("Modelldateien fehlen: ${missing.joinToString { it.name }}. Bitte Modell erneut laden.")
            return
        }

        try {
            val cfg = recognizerConfig(model, language = "de", numThreads = numThreads)
            val created = withContext(dispatcher) { OfflineRecognizer(assetManager = null, config = cfg) }
            recognizer = created
            config = cfg
            loaded = model
            _state.value = SpeechEngineState.Ready(model.spec.id)
            Log.i(TAG, "Loaded ${model.spec.id} with $numThreads threads")
        } catch (e: CancellationException) {
            releaseNative()
            _state.value = SpeechEngineState.Idle
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Could not load ${model.spec.id}", e)
            releaseNative()
            _state.value = SpeechEngineState.Error("Spracherkennung konnte nicht geladen werden: ${e.message}")
        } catch (e: LinkageError) {
            Log.e(TAG, "Native library missing", e)
            releaseNative()
            _state.value = SpeechEngineState.Error("Spracherkennung wird auf diesem Gerät nicht unterstützt (native Bibliothek fehlt).")
        } catch (e: OutOfMemoryError) {
            releaseNative()
            _state.value = SpeechEngineState.Error("Zu wenig Arbeitsspeicher für dieses Sprachmodell.")
        }
    }

    override suspend fun transcribe(audio: PcmAudio, language: String, onProgress: (Float) -> Unit): Transcript = mutex.withLock {
        val active = checkNotNull(recognizer) { "Speech engine is not ready (state=${_state.value})" }
        val model = checkNotNull(loaded)
        require(audio.sampleRate == PcmAudio.SAMPLE_RATE) { "Audio must be ${PcmAudio.SAMPLE_RATE} Hz, was ${audio.sampleRate}" }

        withContext(dispatcher) {
            // Whisper needs the language set; switching it does not need a reload
            if (model.spec.family == SpeechModelFamily.WHISPER) {
                val current = checkNotNull(config)
                if (current.modelConfig.whisper.language != language) {
                    val updated = current.copy(modelConfig = current.modelConfig.copy(whisper = current.modelConfig.whisper.copy(language = language)))
                    active.setConfig(updated)
                    config = updated
                }
            }

            val started = System.nanoTime()
            val spans = AudioSegmenter(maxSegmentSeconds = model.spec.maxSegmentSeconds).split(audio)
            val segments = ArrayList<TranscriptSegment>(spans.size)
            spans.forEachIndexed { i, span ->
                ensureActive()
                val stream = active.createStream()
                try {
                    stream.acceptWaveform(audio.samples.copyOfRange(span.start, span.end), audio.sampleRate)
                    active.decode(stream)
                    val text = active.getResult(stream).text.trim()
                    if (text.isNotEmpty()) {
                        segments += TranscriptSegment(text, span.start.toDouble() / audio.sampleRate, span.end.toDouble() / audio.sampleRate)
                    }
                } finally {
                    stream.release()
                }
                onProgress((i + 1).toFloat() / spans.size)
            }
            if (spans.isEmpty()) onProgress(1f)
            val seconds = (System.nanoTime() - started) / 1e9
            Transcript(
                text = segments.joinToString(" ") { it.text },
                segments = segments,
                modelId = model.spec.id,
                language = language,
                audioSeconds = audio.durationSeconds,
                processingSeconds = seconds,
            ).also { Log.i(TAG, "Transcribed ${"%.1f".format(it.audioSeconds)} s in ${"%.1f".format(seconds)} s (RTF ${"%.2f".format(it.realTimeFactor)})") }
        }
    }

    override fun close() {
        releaseNative()
        _state.value = SpeechEngineState.Idle
    }

    private fun releaseNative() {
        recognizer?.let { r -> runCatching { r.release() }.onFailure { Log.w(TAG, "Ignoring error while releasing: ${it.message}") } }
        recognizer = null
        loaded = null
        config = null
    }

    companion object {
        private const val TAG = "SherpaSpeechEngine"

        fun defaultThreads(): Int = Runtime.getRuntime().availableProcessors().coerceIn(1, 8).let { if (it >= 6) 4 else maxOf(1, it / 2) }

        /** sherpa-onnx configuration for [model]; kept free of state so it is easy to check. */
        fun recognizerConfig(model: InstalledSpeechModel, language: String, numThreads: Int): OfflineRecognizerConfig {
            val modelConfig = when (model.spec.family) {
                SpeechModelFamily.PARAKEET_TDT -> OfflineModelConfig(
                    transducer = OfflineTransducerModelConfig(
                        encoder = model.path(SpeechFileRole.ENCODER),
                        decoder = model.path(SpeechFileRole.DECODER),
                        joiner = model.path(SpeechFileRole.JOINER),
                    ),
                    tokens = model.path(SpeechFileRole.TOKENS),
                    modelType = "nemo_transducer",
                    numThreads = numThreads,
                )
                SpeechModelFamily.WHISPER -> OfflineModelConfig(
                    whisper = OfflineWhisperModelConfig(
                        encoder = model.path(SpeechFileRole.ENCODER),
                        decoder = model.path(SpeechFileRole.DECODER),
                        language = language,
                        task = "transcribe",
                    ),
                    tokens = model.path(SpeechFileRole.TOKENS),
                    modelType = "whisper",
                    numThreads = numThreads,
                )
            }
            return OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = PcmAudio.SAMPLE_RATE, featureDim = 80),
                modelConfig = modelConfig,
                decodingMethod = "greedy_search",
            )
        }
    }
}
