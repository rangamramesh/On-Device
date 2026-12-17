package com.ramesh.ondeviceai.ui

import com.ramesh.ondeviceai.background.BackgroundBenchmarks
import com.ramesh.ondeviceai.background.EngineGuard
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
import com.ramesh.gemmarouter.cloud.CloudProvider
import com.ramesh.gemmarouter.router.AndroidAvailableMemory
import com.ramesh.gemmarouter.router.GemmaRouter
import com.ramesh.gemmarouter.router.RoutingPolicy
import com.ramesh.gemmarouter.firebase.FirebaseCloudProvider
import com.ramesh.ondeviceai.AppCheckSetup
import android.util.Log
import com.ramesh.ondeviceai.engine.AiTokenizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.flow.first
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
    /** Phone first, phone only, or cloud first (T20); saved across launches. */
    val routingPolicy: RoutingPolicy = RoutingPolicy.PREFER_ON_DEVICE,
    /** Name of the model being loaded or in use, e.g. "Gemma 3 1B"; empty until resolved. */
    val modelLabel: String = "",
    /** Backend the model loaded on ("GPU" / "CPU"); empty until loaded. */
    val backendLabel: String = "",
    /** Set when the model is paused because it crashed the app while loading. */
    val loadNotice: String? = null,
) {
    /** The cloud can be used for the next answer. */
    val cloudUsable: Boolean get() = cloudAvailable && routingPolicy != RoutingPolicy.ON_DEVICE_ONLY
}

class AiViewModel(application: Application) : AndroidViewModel(application), TextToSpeech.OnInitListener {

    private val engine: InferenceEngine = LiteRtEngine(
        // Sample memory and heat during each answer; shown in the "Generation stats" log line
        monitor = ResourceMonitor(thermal = AndroidThermalReader(application)),
    )
    /** Cloud fallback (T18): null unless the app was built with a google-services.json. */
    private val cloud: CloudProvider? = runCatching {
        AppCheckSetup.install(application)
        FirebaseCloudProvider.ifConfigured(application)
    }.onFailure { Log.w("AiViewModel", "Cloud fallback unavailable", it) }.getOrNull()

    /** Set once the model file is resolved; until then the router treats it as missing. */
    @Volatile private var modelFileExists = false
    /** The loaded model reads images; when it doesn't, image questions go straight to the cloud. */
    @Volatile private var modelSupportsImages = false

    /** On-device when it can, else cloud: no model, low memory, heat, timeout or engine error (T19). */
    private val router = GemmaRouter(
        engine = engine,
        cloud = cloud,
        memory = AndroidAvailableMemory(application),
        thermal = AndroidThermalReader(application),
        isModelDownloaded = { modelFileExists },
        supportsImages = { modelSupportsImages },
        policy = RoutingPolicyStore.load(application),
    )
    private val repository = AiRepository(engine, router)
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
        _uiState.update { it.copy(cloudAvailable = cloud?.isAvailable() == true, routingPolicy = router.policy) }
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
        EngineGuard.chatLoaded.set(true) // background benchmarks wait while the chat holds a model

        viewModelScope.launch(Dispatchers.IO) {
            BackgroundBenchmarks.yieldToUser(context) // a background benchmark never holds up the chat
            val model = ModelFiles.resolve(context)
            modelFileExists = File(model.path).exists()
            modelSupportsImages = model.supportsImages
            _uiState.update { it.copy(modelLabel = modelDisplayName(model.name), backendLabel = "") }
            
            // Load persistent history
            val history = ChatHistoryManager.loadMessages(context)
            _uiState.update { it.copy(messages = history, contextPressure = AiTokenizer.getContextPressure(history)) }

            // GPU first, CPU if the GPU fails (T25). A load that crashed the whole app last time is
            // skipped, so a model too big for the phone can't make the app close on every start.
            val guard = LoadGuard.forDevice(context)
            guard.recordCrashIfAny()
            // CPU only if the model fits in memory there: otherwise Android would kill the app mid-load
            val plan = if (File(model.path).exists()) {
                guard.backendsToTry(model.path, gpuFirst = true).filter { BackendCheck.blockReason(context, model.path, it) == null }
            } else listOf(ComputeBackend.GPU)
            if (plan.isEmpty()) {
                val msg = pausedModelMessage(modelDisplayName(model.name))
                _uiState.update { it.copy(engineState = EngineState.Error(msg), loadNotice = msg, backendLabel = "") }
                return@launch
            }
            _uiState.update { it.copy(loadNotice = null) }
            var loadedOn: ComputeBackend? = null
            for (backend in plan) {
                if (loadedOn != null) break
                com.ramesh.ondeviceai.telemetry.Telemetry.modelContext(context, model.path, backend.name, "chat_load")
                val loadStarted = System.currentTimeMillis()
                guard.begin(model.path, backend)
                try {
                    engine.load(
                        InferenceConfig(
                            modelPath = model.path,
                            backend = backend,
                            // Only for models with a vision encoder: setting it on a text-only model breaks loading
                            visionBackend = if (model.supportsImages) backend else null,
                            maxTokens = 2048,
                            cacheDir = context.cacheDir.path, // compiled GPU programs are kept here, so later starts are faster
                            collectStats = true, // logs timing and token rates after each answer (T07)
                        ),
                    )
                } finally {
                    guard.end()
                }
                val state = engine.state.value
                val loadSeconds = (System.currentTimeMillis() - loadStarted) / 1000
                com.ramesh.ondeviceai.telemetry.Telemetry.event(com.ramesh.ondeviceai.telemetry.Events.MODEL_LOAD, "model" to model.path, "backend" to backend.name, "ok" to (state == EngineState.Ready), "seconds" to loadSeconds)
                if (state != EngineState.Ready) com.ramesh.ondeviceai.telemetry.Telemetry.nonFatal(IllegalStateException("Model load failed on $backend: ${(state as? EngineState.Error)?.message?.take(160)}"))
                if (state == EngineState.Ready) {
                    loadedOn = backend
                    modelSupportsImages = engine.imagesEnabled // false if the image part couldn't load on this phone
                }
                else {
                    Log.w("AiViewModel", "$backend load failed: $state")
                    if ((state as? EngineState.Error)?.message?.startsWith("Model not found") == true) break
                    if (backend != plan.last()) engine.close()
                }
            }
            _uiState.update { it.copy(backendLabel = loadedOn?.name ?: "") }
        }
    }

    /** Forgets that the model crashed the app before and loads it again. */
    fun retryLoad(context: Context) {
        val path = ModelFiles.resolve(context).path
        LoadGuard.forDevice(context).forget(path)
        engine.close()
        initEngine(context)
    }

    /** Frees the model's memory, e.g. before the benchmark loads its own copy. */
    fun releaseEngine() {
        stopGeneration()
        engine.close()
        EngineGuard.chatLoaded.set(false)
    }

    /** Switches where answers come from; applies from the next message and is remembered. */
    fun setRoutingPolicy(policy: RoutingPolicy) {
        router.policy = policy
        RoutingPolicyStore.save(getApplication(), policy)
        com.ramesh.ondeviceai.telemetry.Telemetry.event(com.ramesh.ondeviceai.telemetry.Events.MODE_CHANGED, "mode" to policy.name)
        _uiState.update { it.copy(routingPolicy = policy) }
    }

    fun setInputText(text: String) =
        _uiState.update { it.copy(inputText = text) }

    fun setSelectedImage(bitmap: Bitmap?) =
        _uiState.update { it.copy(selectedImage = bitmap, showImageOptions = false) }

    fun toggleImageOptions() =
        _uiState.update { it.copy(showImageOptions = !it.showImageOptions) }

    /** Closes the photo sheet. Not a toggle: picking a photo already closed it, and toggling reopened it. */
    fun hideImageOptions() =
        _uiState.update { it.copy(showImageOptions = false) }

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
        send(context, text, if (overrideText != null) null else state.selectedImage, clearInput = overrideText == null)
    }

    /** Answers the last question again: drops the last answer (or error) and resends the question. */
    fun regenerate(context: Context) {
        val state = _uiState.value
        if (state.isGenerating) return
        val idx = state.messages.indexOfLast { it.role == Role.USER }
        if (idx < 0) return
        val question = state.messages[idx]
        _uiState.update { it.copy(messages = it.messages.take(idx)) }
        send(context, question.text, question.image, clearInput = false)
    }

    /** Reads one answer aloud. */
    fun speak(text: String) {
        val params = Bundle().apply { putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "ai_msg") }
        tts?.speak(speakableText(text), TextToSpeech.QUEUE_FLUSH, params, "ai_msg")
    }

    private fun send(context: Context, text: String, image: Bitmap?, clearInput: Boolean) {
        val userMessage = ChatMessage(
            role  = Role.USER,
            text  = text,
            image = image,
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
                inputText     = if (clearInput) "" else it.inputText,
                selectedImage = if (clearInput) null else it.selectedImage,
                isGenerating  = true,
                contextPressure = AiTokenizer.getContextPressure(it.messages + userMessage)
            )
        }

        generationJob = viewModelScope.launch(Dispatchers.IO) {
            var finalResponse = ""
            try {
                // Sent while the model is still starting: wait for it rather than send to the cloud
                if (engine.state.value is EngineState.Loading) {
                    kotlinx.coroutines.withTimeoutOrNull(180_000) { engine.state.first { it !is EngineState.Loading } }
                }
                repository.sendRouted(text, userMessage.image)
                    .collect { chunk ->
                        val response = chunk.text
                        finalResponse = response
                        // Show the answer as it grows; keep the streaming cursor until it ends
                        updateMessage(placeholderId) {
                            it.copy(text = response, isStreaming = true, source = chunk.source, fallbackReason = chunk.fallbackReason)
                        }
                    }

                // The answer is complete: save once and speak once
                updateMessage(placeholderId) { it.copy(isStreaming = false) }
                _uiState.value.messages.firstOrNull { it.id == placeholderId }?.let { m ->
                    com.ramesh.ondeviceai.telemetry.Telemetry.event(com.ramesh.ondeviceai.telemetry.Events.ANSWER, "source" to m.source?.name, "reason" to m.fallbackReason?.name, "has_image" to (image != null))
                }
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
                updateMessage(placeholderId) { it.copy(text = errorText(e), isStreaming = false, isError = true) }
                _uiState.update { it.copy(isGenerating = false) }
            }
        }
    }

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
        EngineGuard.chatLoaded.set(false)
        tts?.stop()
        tts?.shutdown()
        speechRecognizer?.destroy()
        engine.close()
    }
}

/** Catalog names ("Gemma 3 1B") pass through; a model copied in with adb is "Copied model". */
internal fun modelDisplayName(name: String): String =
    if (name == "model.litertlm") "Copied model" else name.removeSuffix(".litertlm")

/** Text for text-to-speech: drops the [Option] buttons, which shouldn't be read aloud. */
internal fun speakableText(response: String): String =
    response.replace(Regex("\\[(.*?)\\]"), "").trim()

/** Plain-language error for the chat; explains why neither the phone nor the cloud could answer. */
internal fun errorText(e: Throwable): String = when {
    e is com.ramesh.gemmarouter.router.NoRouteException && e.reason == com.ramesh.gemmarouter.router.FallbackReason.IMAGE_NOT_SUPPORTED &&
        e.policy == com.ramesh.gemmarouter.router.RoutingPolicy.ON_DEVICE_ONLY ->
        "The model on this phone reads text only, and Phone-only mode keeps your photo on the phone. Download an image model (Gemma 4 E2B or Gemma 3n E2B) in Models, or allow the cloud for this question."
    e is com.ramesh.gemmarouter.router.NoRouteException && e.policy == com.ramesh.gemmarouter.router.RoutingPolicy.ON_DEVICE_ONLY ->
        "Can't answer on this phone because ${com.ramesh.ondeviceai.data.fallbackWhy(e.reason)}, and Phone-only mode is on."
    e is com.ramesh.gemmarouter.router.NoRouteException ->
        "Can't answer on this phone because ${com.ramesh.ondeviceai.data.fallbackWhy(e.reason)}, and the cloud isn't available right now."
    else -> e.localizedMessage ?: "Something went wrong."
}

