package com.ramesh.ondeviceai.ui

import android.content.Context
import android.graphics.Bitmap
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ramesh.ondeviceai.data.*
import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.EngineState
import com.ramesh.gemmarouter.InferenceConfig
import com.ramesh.gemmarouter.InferenceEngine
import com.ramesh.gemmarouter.LiteRtEngine
import com.ramesh.gemmarouter.benchmark.AndroidThermalReader
import com.ramesh.gemmarouter.benchmark.ResourceMonitor
import com.ramesh.gemmarouter.Prompt
import com.ramesh.gemmarouter.cloud.CloudProvider
import com.ramesh.gemmarouter.cloud.accumulate
import com.ramesh.gemmarouter.firebase.FirebaseCloudProvider
import com.ramesh.ondeviceai.AppCheckSetup
import android.util.Log
import java.io.ByteArrayOutputStream
import com.ramesh.ondeviceai.engine.AiTokenizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File
import kotlinx.coroutines.Job
import java.util.UUID

import android.speech.tts.TextToSpeech
import java.util.Locale

import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.content.Intent
import android.os.Bundle
import android.speech.tts.Voice

data class UiState(
    val messages: List<ChatMessage> = emptyList(),
    val engineState: EngineState = EngineState.Idle,
    val isGenerating: Boolean = false,
    val selectedImage: Bitmap? = null,
    val inputText: String = "",
    val showImageOptions: Boolean = false,
    val isVoiceEnabled: Boolean = false,
    val isListening: Boolean = false,
    val rmsLevel: Float = 0f,
    val isAiSpeaking: Boolean = false,
    val contextPressure: Float = 0f,
    /** A cloud model is set up (Firebase config present) and answers when the on-device one can't. */
    val cloudAvailable: Boolean = false,
)

class AiViewModel(application: Application) : AndroidViewModel(application), TextToSpeech.OnInitListener {

    private val engine: InferenceEngine = LiteRtEngine(
        // Sample memory and heat during each answer; shown in the "Generation stats" log line
        monitor = ResourceMonitor(thermal = AndroidThermalReader(application)),
    )
    private val repository = AiRepository(engine)

    /** Cloud fallback (T18): null unless the app was built with a google-services.json. */
    private val cloud: CloudProvider? = runCatching {
        AppCheckSetup.install(application)
        FirebaseCloudProvider.ifConfigured(application)
    }.onFailure { Log.w("AiViewModel", "Cloud fallback unavailable", it) }.getOrNull()
    private var tts: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var generationJob: Job? = null

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    init {
        // Mirror the engine's lifecycle into the UI state
        viewModelScope.launch {
            engine.state.collect { state -> _uiState.update { it.copy(engineState = state) } }
        }
        _uiState.update { it.copy(cloudAvailable = cloud?.isAvailable() == true) }
    }

    fun initTts(context: Context) {
        val params = Bundle()
        params.putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "")
        
        tts = TextToSpeech(context, this)
        tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _uiState.update { it.copy(isAiSpeaking = true) }
            }
            override fun onDone(utteranceId: String?) {
                _uiState.update { it.copy(isAiSpeaking = false) }
            }
            override fun onError(utteranceId: String?) {
                _uiState.update { it.copy(isAiSpeaking = false) }
            }
        })
    }

    fun stopSpeaking() {
        tts?.stop()
        _uiState.update { it.copy(isAiSpeaking = false) }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            // Humanize voice: Try to find a high-quality natural voice
            val availableVoices = tts?.voices ?: emptySet()
            val bestVoice = availableVoices.find { 
                it.name.contains("en-us-x-sfg-network", ignoreCase = true) || 
                it.name.contains("natural", ignoreCase = true) 
            } ?: tts?.defaultVoice
            
            bestVoice?.let { tts?.voice = it }
            tts?.setPitch(1.0f)
            tts?.setSpeechRate(0.9f) // Slightly slower is often perceived as more human
        }
    }

    fun startListening(context: Context) {
        if (speechRecognizer == null) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context)
            speechRecognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { _uiState.update { it.copy(isListening = true) } }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {
                    _uiState.update { it.copy(rmsLevel = rmsdB) }
                }
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { _uiState.update { it.copy(isListening = false, rmsLevel = 0f) } }
                override fun onError(error: Int) { _uiState.update { it.copy(isListening = false, rmsLevel = 0f) } }
                override fun onResults(results: Bundle?) {
                    _uiState.update { it.copy(rmsLevel = 0f) }
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    if (!matches.isNullOrEmpty()) {
                        setInputText(matches[0])
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
        }
        speechRecognizer?.startListening(intent)
    }

    fun stopListening() {
        speechRecognizer?.stopListening()
        _uiState.update { it.copy(isListening = false) }
    }

    fun toggleVoice() {
        _uiState.update { 
            val newState = !it.isVoiceEnabled
            if (!newState) {
                stopSpeaking()
            }
            it.copy(isVoiceEnabled = newState)
        }
    }

    fun initEngine(context: Context) {
        if (_uiState.value.engineState is EngineState.Ready) return

        viewModelScope.launch(Dispatchers.IO) {
            val model = ModelFiles.resolve(context)
            
            // Load persistent history
            val history = ChatHistoryManager.loadMessages(context)
            _uiState.update { it.copy(messages = history, contextPressure = AiTokenizer.getContextPressure(history)) }

            engine.load(
                InferenceConfig(
                    modelPath = model.path,
                    backend = ComputeBackend.GPU,
                    // Only for models with a vision encoder: setting it on a text-only model breaks loading
                    visionBackend = if (model.supportsImages) ComputeBackend.GPU else null,
                    maxTokens = 2048,
                    cacheDir = context.cacheDir.path,
                    collectStats = true, // logs timing and token rates after each answer (T07)
                )
            )
        }
    }

    /** Frees the model's memory, e.g. before the benchmark loads its own copy. */
    fun releaseEngine() {
        stopGeneration()
        engine.close()
    }

    fun setInputText(text: String) =
        _uiState.update { it.copy(inputText = text) }

    fun setSelectedImage(bitmap: Bitmap?) =
        _uiState.update { it.copy(selectedImage = bitmap, showImageOptions = false) }

    fun toggleImageOptions() =
        _uiState.update { it.copy(showImageOptions = !it.showImageOptions) }

    fun clearImage() =
        _uiState.update { it.copy(selectedImage = null) }

    fun stopGeneration() {
        generationJob?.cancel()
        _uiState.update { it.copy(isGenerating = false) }
    }

    fun sendMessage(context: Context, overrideText: String? = null) {
        val state = _uiState.value
        val text  = (overrideText ?: state.inputText).trim()
        if (text.isBlank() && state.selectedImage == null || state.isGenerating) return

        val userMessage = ChatMessage(
            role  = Role.USER,
            text  = text,
            image = if (overrideText != null) null else state.selectedImage,
        )

        val placeholderId = UUID.randomUUID().toString()
        val placeholder = ChatMessage(
            id          = placeholderId,
            role        = Role.MODEL,
            text        = "",
            isStreaming = true,
        )

        _uiState.update {
            it.copy(
                messages      = it.messages + userMessage + placeholder,
                inputText     = if (overrideText != null) it.inputText else "",
                selectedImage = if (overrideText != null) it.selectedImage else null,
                isGenerating  = true,
                contextPressure = AiTokenizer.getContextPressure(it.messages + userMessage)
            )
        }

        generationJob = viewModelScope.launch(Dispatchers.IO) {
            var finalResponse = ""
            try {
                answerFlow(text, userMessage.image)
                    .collect { response ->
                        finalResponse = response
                        // Show the answer as it grows; keep the streaming cursor until it ends
                        updateMessage(placeholderId) { it.copy(text = response, isStreaming = true) }
                    }

                // The answer is complete: save once and speak once
                updateMessage(placeholderId) { it.copy(isStreaming = false) }
                ChatHistoryManager.saveMessages(context, _uiState.value.messages.filter { !it.isStreaming })

                if (_uiState.value.isVoiceEnabled && finalResponse.isNotBlank()) {
                    val params = Bundle()
                    params.putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "ai_msg")
                    tts?.speak(speakableText(finalResponse), TextToSpeech.QUEUE_FLUSH, params, "ai_msg")
                }
                _uiState.update { it.copy(isGenerating = false) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Stopped by the user: keep what arrived so far and remove the cursor
                updateMessage(placeholderId) { it.copy(isStreaming = false) }
                throw e
            } catch (e: Exception) {
                updateMessage(placeholderId) { it.copy(text = "⚠ ${e.localizedMessage}", isStreaming = false) }
                _uiState.update { it.copy(isGenerating = false) }
            }
        }
    }

    /**
     * On-device when the model is loaded; otherwise the cloud model, if one is set up.
     * T19 replaces this with GemmaRouter's full fallback rules.
     */
    private fun answerFlow(text: String, image: Bitmap?): Flow<String> {
        val cloud = cloud
        if (engine.state.value is EngineState.Ready || cloud == null) return repository.sendMessage(text, image)
        val images = image?.let { listOf(it.toJpeg()) } ?: emptyList()
        return cloud.generate(Prompt(text.ifBlank { "Describe this image." }, images)).accumulate()
    }

    private fun Bitmap.toJpeg(): ByteArray =
        ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()

    private fun updateMessage(id: String, change: (ChatMessage) -> ChatMessage) {
        _uiState.update { s -> s.copy(messages = s.messages.map { if (it.id == id) change(it) else it }) }
    }

    fun clearConversation(context: Context) {
        stopSpeaking()
        stopGeneration()
        repository.resetConversation()
        ChatHistoryManager.clearHistory(context)
        _uiState.update { it.copy(messages = emptyList(), contextPressure = 0f) }
    }

    override fun onCleared() {
        super.onCleared()
        tts?.stop()
        tts?.shutdown()
        speechRecognizer?.destroy()
        engine.close()
    }
}

/** Text for text-to-speech: drops the [Option] buttons, which shouldn't be read aloud. */
internal fun speakableText(response: String): String =
    response.replace(Regex("\\[(.*?)\\]"), "").trim()
