package com.ramesh.gemmarouter

import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * [InferenceEngine] backed by Google's LiteRT-LM runtime.
 *
 * @param ioDispatcher Dispatcher for loading the model (slow, blocking work).
 * @param fileExists Checks the model file; replaceable in tests.
 */
class LiteRtEngine(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val fileExists: (String) -> Boolean = { File(it).exists() },
) : InferenceEngine {

    private val _state = MutableStateFlow<EngineState>(EngineState.Idle)
    override val state: StateFlow<EngineState> = _state.asStateFlow()

    private val loadMutex = Mutex()
    private val lock = Any()

    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private var config: InferenceConfig? = null

    override suspend fun load(config: InferenceConfig) {
        loadMutex.withLock { loadLocked(config) }
    }

    private suspend fun loadLocked(config: InferenceConfig) {
        if (_state.value == EngineState.Ready) return

        _state.value = EngineState.Loading
        if (!fileExists(config.modelPath)) {
            _state.value = EngineState.Error("Model not found at: ${config.modelPath}")
            return
        }

        try {
            withContext(ioDispatcher) {
                val newEngine = Engine(config.toEngineConfig())
                Log.d(TAG, "Initializing native engine (backend=${config.backend}, vision=${config.visionBackend})")
                val newConversation = try {
                    newEngine.initialize()
                    newEngine.createConversation(config.toConversationConfig())
                } catch (e: Throwable) {
                    newEngine.close()
                    throw e
                }
                synchronized(lock) {
                    engine = newEngine
                    conversation = newConversation
                    this@LiteRtEngine.config = config
                }
            }
            Log.d(TAG, "Engine ready")
            _state.value = EngineState.Ready
        } catch (e: CancellationException) {
            closeNative()
            _state.value = EngineState.Idle
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Initialization failed", e)
            closeNative()
            _state.value = EngineState.Error("Engine init failed: ${e.localizedMessage}")
        }
    }

    override fun generate(prompt: Prompt): Flow<String> = flow {
        val (activeConversation, activeConfig) = synchronized(lock) { conversation to config }
        check(activeConversation != null && activeConfig != null && _state.value == EngineState.Ready) {
            "Engine is not ready (state=${_state.value}). Call load() first."
        }
        check(prompt.images.isEmpty() || activeConfig.supportsImages) {
            "This prompt has images, but the engine was loaded without a visionBackend."
        }

        activeConversation.sendMessageAsync(prompt.toContents()).collect { message ->
            val chunk = message.contents.contents
                .filterIsInstance<Content.Text>()
                .joinToString("") { it.text }
            if (chunk.isNotEmpty()) emit(chunk)
        }
    }

    override fun resetConversation() {
        synchronized(lock) {
            val activeEngine = engine ?: return
            val activeConfig = config ?: return
            conversation?.close()
            conversation = activeEngine.createConversation(activeConfig.toConversationConfig())
        }
    }

    override fun close() {
        Log.d(TAG, "Closing engine")
        closeNative()
        _state.value = EngineState.Idle
    }

    private fun closeNative() = synchronized(lock) {
        conversation?.close()
        engine?.close()
        conversation = null
        engine = null
        config = null
    }

    private companion object {
        const val TAG = "LiteRtEngine"
    }
}

internal fun ComputeBackend.toLiteRt(): Backend = when (this) {
    ComputeBackend.CPU -> Backend.CPU()
    ComputeBackend.GPU -> Backend.GPU()
}

internal fun InferenceConfig.toEngineConfig() = EngineConfig(
    modelPath = modelPath,
    backend = backend.toLiteRt(),
    visionBackend = visionBackend?.toLiteRt(),
    maxNumTokens = maxTokens,
    cacheDir = cacheDir,
)

internal fun InferenceConfig.toConversationConfig() = ConversationConfig(
    // Some models fail when the system instruction is sent apart from the prompt,
    // so callers put any persona into the first prompt instead.
    systemInstruction = null,
    samplerConfig = SamplerConfig(
        topK = sampling.topK,
        topP = sampling.topP,
        temperature = sampling.temperature,
        seed = sampling.seed,
    ),
)

/** Images go first: vision-language models usually expect them before the text. */
internal fun Prompt.toContents(): Contents =
    if (images.isEmpty()) {
        Contents.of(text)
    } else {
        Contents.of(images.map { Content.ImageBytes(it) } + Content.Text(text))
    }
