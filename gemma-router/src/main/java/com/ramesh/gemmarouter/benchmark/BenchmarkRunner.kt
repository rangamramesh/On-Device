package com.ramesh.gemmarouter.benchmark

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.ramesh.gemmarouter.EngineState
import com.ramesh.gemmarouter.InferenceConfig
import com.ramesh.gemmarouter.InferenceEngine
import com.ramesh.gemmarouter.LiteRtEngine
import com.ramesh.gemmarouter.Prompt
import kotlinx.coroutines.flow.collect

/** Fixed prompts, so results from different phones are comparable. */
object BenchmarkPrompts {
    data class BenchmarkPrompt(val id: String, val text: String)

    val SHORT = BenchmarkPrompt("short", "What is the capital of France? Answer in one sentence.")

    val MEDIUM = BenchmarkPrompt(
        "medium",
        "Explain in about five sentences how a refrigerator keeps food cold. " +
            "Mention the compressor, the refrigerant and why the back of the fridge feels warm.",
    )

    val LONG = BenchmarkPrompt(
        "long",
        buildString {
            append("Read these notes and then list the three most important action items.\n\n")
            repeat(12) { i ->
                append("Note ${i + 1}: The team discussed the release plan, testing on older phones, ")
                append("battery use during long chats, and whether to download models only on Wi-Fi. ")
                append("Someone asked who owns the crash reports and when the next review happens.\n")
            }
        },
    )

    val ALL = listOf(SHORT, MEDIUM, LONG)
}

/**
 * Benchmarks one model with one backend: loads it once, then for each prompt does
 * [warmupRuns] unmeasured runs and [repeats] measured runs, and reports the median.
 * Each run starts from a fresh conversation, so earlier answers don't grow the context.
 *
 * @param engineFactory Creates the engine to measure; it is closed at the end.
 * @param device The phone being measured.
 */
class BenchmarkRunner(
    private val engineFactory: () -> InferenceEngine,
    private val device: DeviceInfo,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val nanoTime: () -> Long = System::nanoTime,
) {
    /**
     * @throws IllegalStateException if the model fails to load.
     */
    suspend fun run(
        config: InferenceConfig,
        modelId: String = config.modelPath.substringAfterLast('/'),
        prompts: List<BenchmarkPrompts.BenchmarkPrompt> = BenchmarkPrompts.ALL,
        repeats: Int = 3,
        warmupRuns: Int = 1,
    ): List<BenchmarkResult> {
        require(repeats > 0) { "repeats must be positive, was $repeats" }
        require(warmupRuns >= 0) { "warmupRuns must not be negative, was $warmupRuns" }
        require(prompts.isNotEmpty()) { "prompts must not be empty" }

        val engine = engineFactory()
        try {
            val loadStart = nanoTime()
            engine.load(config.copy(collectStats = true))
            val loadMs = (nanoTime() - loadStart) / 1e6
            val state = engine.state.value
            check(state == EngineState.Ready) { "Model failed to load: $state" }

            return prompts.map { prompt ->
                repeat(warmupRuns) { runOnce(engine, prompt) }
                val samples = (1..repeats).mapNotNull { runOnce(engine, prompt) }
                check(samples.isNotEmpty()) { "No stats for prompt '${prompt.id}': the model returned no text" }
                aggregate(samples, modelId, config, prompt.id, loadMs)
            }
        } finally {
            engine.close()
        }
    }

    private suspend fun runOnce(engine: InferenceEngine, prompt: BenchmarkPrompts.BenchmarkPrompt): GenerationStats? {
        engine.resetConversation()
        engine.generate(Prompt(prompt.text)).collect()
        return engine.lastStats()
    }

    internal fun aggregate(
        samples: List<GenerationStats>,
        modelId: String,
        config: InferenceConfig,
        promptId: String,
        loadMs: Double,
    ): BenchmarkResult = BenchmarkResult(
        modelId = modelId,
        backend = config.backend,
        initMs = samples.firstNotNullOfOrNull { it.initMs } ?: loadMs,
        timeToFirstTokenMs = median(samples.map { it.timeToFirstTokenMs }),
        prefill = medianPhase(samples.mapNotNull { it.prefill }),
        decode = medianPhase(samples.mapNotNull { it.decode }),
        peakMemoryMb = samples.mapNotNull { it.resources?.peakMemoryMb }.maxOrNull(),
        worstThermal = samples.map { it.resources?.worstThermal ?: ThermalLevel.UNKNOWN }
            .fold(ThermalLevel.UNKNOWN, ResourceMonitor::worse),
        device = device,
        timestampMs = nowMs(),
        promptId = promptId,
        repeats = samples.size,
    )

    companion object {
        /** Median of [values]; the mean of the middle two for an even count. */
        fun median(values: List<Double>): Double {
            require(values.isNotEmpty()) { "median of an empty list" }
            val sorted = values.sorted()
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
        }

        /** Median token count and median duration of the measured phases, or EMPTY if none. */
        fun medianPhase(phases: List<TokenPhase>): TokenPhase =
            if (phases.isEmpty()) {
                TokenPhase.EMPTY
            } else {
                TokenPhase(
                    tokens = median(phases.map { it.tokens.toDouble() }).toInt(),
                    durationMs = median(phases.map { it.durationMs }),
                )
            }

        /**
         * Ready-made runner for a real phone: LiteRT-LM engine with memory and heat sampling.
         */
        fun forDevice(context: Context): BenchmarkRunner {
            val appContext = context.applicationContext
            return BenchmarkRunner(
                engineFactory = { LiteRtEngine(monitor = ResourceMonitor(thermal = AndroidThermalReader(appContext))) },
                device = readDeviceInfo(appContext),
            )
        }

        /** Reads the phone's model, SoC, Android version, RAM and ABI. */
        fun readDeviceInfo(context: Context): DeviceInfo {
            val memoryInfo = ActivityManager.MemoryInfo()
            (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.getMemoryInfo(memoryInfo)
            return DeviceInfo(
                manufacturer = Build.MANUFACTURER,
                model = Build.MODEL,
                socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else null,
                androidSdk = Build.VERSION.SDK_INT,
                totalRamMb = memoryInfo.totalMem / (1024 * 1024),
                abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
            )
        }
    }
}
