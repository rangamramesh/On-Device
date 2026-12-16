package com.ramesh.gemmarouter

import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.BenchmarkInfo
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.SamplerConfig
import com.ramesh.gemmarouter.benchmark.GenerationStats
import com.ramesh.gemmarouter.benchmark.GenerationTimer
import com.ramesh.gemmarouter.benchmark.combineStats
import com.ramesh.gemmarouter.benchmark.ResourceMonitor
import com.ramesh.gemmarouter.benchmark.ResourceUsage
import com.ramesh.gemmarouter.benchmark.StatsSource
import com.ramesh.gemmarouter.benchmark.TokenPhase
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
 * @param monitor Samples memory and heat during each answer; null to skip.
 */
class LiteRtEngine(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val fileExists: (String) -> Boolean = { File(it).exists() },
    private val monitor: ResourceMonitor? = null,
) : InferenceEngine {

    private val _state = MutableStateFlow<EngineState>(EngineState.Idle)
    override val state: StateFlow<EngineState> = _state.asStateFlow()

    private val loadMutex = Mutex()
    private val lock = Any()

    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private var config: InferenceConfig? = null

    @Volatile
    private var lastStats: GenerationStats? = null

    override suspend fun load(config: InferenceConfig) {
        loadMutex.withLock { loadLocked(config) }
    }

    private suspend fun loadLocked(config: InferenceConfig) {
        if (_state.value == EngineState.Ready) return

        _state.value = EngineState.Loading
        if (!fileExists(config.modelPath)) {
            _state.value = EngineState.Error("$MODEL_NOT_FOUND at: ${config.modelPath}")
            return
        }

        try {
            withContext(ioDispatcher) {
                // Some models only run their image part on one backend (Gemma 3n: GPU). If the
                // runtime says so, retry with that, and if images still can't load, load text-only.
                var attempt = config
                while (true) {
                    val newEngine = createEngine(attempt)
                    Log.d(TAG, "Initializing native engine (backend=${attempt.backend}, vision=${attempt.visionBackend})")
                    val newConversation = try {
                        newEngine.initialize()
                        newEngine.createConversation(attempt.toConversationConfig())
                    } catch (e: Throwable) {
                        // close() itself throws "Engine is not initialized" when initialize() failed;
                        // that must not replace the real reason
                        closeQuietly("half-initialised engine") { newEngine.close() }
                        val next = if (e is Exception) visionFallback(attempt, e.message) else null
                        if (next == null || next == attempt) throw e
                        Log.w(TAG, "Image part can't run with vision=${attempt.visionBackend} (${e.message}); retrying with vision=${next.visionBackend}")
                        attempt = next
                        continue
                    }
                    synchronized(lock) {
                        engine = newEngine
                        conversation = newConversation
                        this@LiteRtEngine.config = attempt
                    }
                    break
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
        } catch (e: LinkageError) {
            // Missing native GPU library (e.g. no OpenCL on some phones): report instead of crashing
            Log.e(TAG, "Native library missing", e)
            closeNative()
            _state.value = EngineState.Error("Engine init failed (native library): ${e.localizedMessage}")
        } catch (e: OutOfMemoryError) {
            // Model too big for this phone: report instead of crashing
            Log.e(TAG, "Out of memory while loading", e)
            closeNative()
            _state.value = EngineState.Error("Engine init failed: not enough memory for this model")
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

        val timer = GenerationTimer().apply { start() }
        val session = monitor?.start()
        var usage: ResourceUsage? = null
        try {
            activeConversation.sendMessageAsync(prompt.toContents()).collect { message ->
                val chunk = message.contents.contents
                    .filterIsInstance<Content.Text>()
                    .joinToString("") { it.text }
                if (chunk.isNotEmpty()) {
                    timer.onChunk()
                    emit(chunk)
                }
            }
        } finally {
            usage = session?.stop()
        }

        val clock = timer.stats()
        val native = if (activeConfig.collectStats) nativeStats(activeConversation, timer) else null
        val stats = combineStats(native, clock)?.copy(resources = usage)
        lastStats = stats
        stats?.let { Log.i(TAG, "Generation stats: ${it.summary()}") }
    }

    override fun lastStats(): GenerationStats? = lastStats

    override val imagesEnabled: Boolean get() = synchronized(lock) { config?.supportsImages == true }

    @OptIn(ExperimentalApi::class)
    private fun nativeStats(conversation: Conversation, timer: GenerationTimer): GenerationStats? =
        try {
            conversation.getBenchmarkInfo().toGenerationStats(totalMs = timer.stats()?.totalMs)
        } catch (e: Exception) {
            // Expected when the runtime's own timer is off: one line, not a stack trace
            Log.i(TAG, "Native stats unavailable (${e.message?.substringBefore('.')}); using clock timings")
            null
        }

    /** ExperimentalFlags is global and read when an Engine is created, so set it just for this one. */
    @OptIn(ExperimentalApi::class)
    private fun createEngine(config: InferenceConfig): Engine = synchronized(ExperimentalFlags) {
        val previous = ExperimentalFlags.enableBenchmark
        ExperimentalFlags.enableBenchmark = config.collectStats
        try {
            Engine(config.toEngineConfig())
        } finally {
            ExperimentalFlags.enableBenchmark = previous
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
        conversation?.let { c -> closeQuietly("conversation") { c.close() } }
        engine?.let { e -> closeQuietly("engine") { e.close() } }
        conversation = null
        engine = null
        config = null
        lastStats = null
    }

    private companion object {
        const val TAG = "LiteRtEngine"

        /** Clean-up must never throw over the error that caused it. */
        inline fun closeQuietly(what: String, block: () -> Unit) {
            try { block() } catch (e: Exception) { Log.w(TAG, "Ignoring error while closing $what: ${e.message}") }
        }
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

/** Maps LiteRT-LM's benchmark numbers to [GenerationStats]. */
internal fun BenchmarkInfo.toGenerationStats(totalMs: Double?): GenerationStats =
    nativeGenerationStats(
        initSeconds = initTimeInSecond,
        timeToFirstTokenSeconds = timeToFirstTokenInSecond,
        prefillTokens = lastPrefillTokenCount,
        prefillTokensPerSecond = lastPrefillTokensPerSecond,
        decodeTokens = lastDecodeTokenCount,
        decodeTokensPerSecond = lastDecodeTokensPerSecond,
        totalMs = totalMs,
    )

/**
 * Builds [GenerationStats] from a runtime's numbers (seconds and rates).
 * Kept free of LiteRT-LM types so it can be unit-tested on any JVM.
 */
internal fun nativeGenerationStats(
    initSeconds: Double,
    timeToFirstTokenSeconds: Double,
    prefillTokens: Int,
    prefillTokensPerSecond: Double,
    decodeTokens: Int,
    decodeTokensPerSecond: Double,
    totalMs: Double?,
): GenerationStats {
    val prefill = TokenPhase.fromRate(prefillTokens, prefillTokensPerSecond)
    val decode = TokenPhase.fromRate(decodeTokens, decodeTokensPerSecond)
    val ttftMs = timeToFirstTokenSeconds * 1000.0
    return GenerationStats(
        source = StatsSource.NATIVE,
        initMs = initSeconds * 1000.0,
        timeToFirstTokenMs = ttftMs,
        totalMs = totalMs ?: (ttftMs + decode.durationMs),
        prefill = prefill,
        decode = decode,
    )
}

/**
 * The next configuration to try after [config] failed to load with [message], or null if the
 * failure isn't about the image part. Handles "Vision backend constraint mismatch. Model requires
 * one of [gpu] but Vision backend is CPU": first the required backend, then no images at all.
 */
internal fun visionFallback(config: InferenceConfig, message: String?): InferenceConfig? {
    val vision = config.visionBackend ?: return null
    val msg = message.orEmpty()
    if (!msg.contains("vision", ignoreCase = true)) return null
    val required = Regex("requires one of \\[([^\\]]*)]", RegexOption.IGNORE_CASE).find(msg)?.groupValues?.get(1)
        ?.split(',')?.map { it.trim().uppercase() }
        ?.mapNotNull { name -> ComputeBackend.entries.firstOrNull { it.name == name } }
        .orEmpty()
    val needed = required.firstOrNull()
    return if (needed != null && needed != vision) config.copy(visionBackend = needed) else config.copy(visionBackend = null)
}

