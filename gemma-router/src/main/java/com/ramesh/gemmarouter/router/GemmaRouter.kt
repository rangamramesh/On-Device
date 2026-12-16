package com.ramesh.gemmarouter.router

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import com.ramesh.gemmarouter.EngineState
import com.ramesh.gemmarouter.InferenceEngine
import com.ramesh.gemmarouter.Prompt
import com.ramesh.gemmarouter.benchmark.ThermalLevel
import com.ramesh.gemmarouter.benchmark.ThermalReader
import com.ramesh.gemmarouter.cloud.CloudProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.withTimeoutOrNull

/** Where an answer came from. */
enum class AnswerSource { ON_DEVICE, CLOUD }

/** Which side the router tries first, and whether the cloud may be used at all (T20). */
enum class RoutingPolicy {
    /** On-device; the cloud only when on-device can't answer. The default. */
    PREFER_ON_DEVICE,
    /** Never the cloud, e.g. for private data. Fails with [NoRouteException] when on-device can't answer. */
    ON_DEVICE_ONLY,
    /** The cloud; on-device when the cloud isn't set up or fails before answering. */
    PREFER_CLOUD,
}

/** Why the router didn't (or couldn't) answer from its first choice. */
enum class FallbackReason {
    /** No model file on the phone. */
    MODEL_NOT_DOWNLOADED,
    /** A model is there but still loading, or was never loaded. */
    MODEL_NOT_READY,
    /** The phone has less free memory than [RouterConfig.minAvailableMemoryMb]. */
    LOW_MEMORY,
    /** The phone is hot enough to throttle (thermal status SEVERE or worse). */
    SEVERE_THERMAL,
    /** On-device didn't start or continue answering in time. */
    TIMEOUT,
    /** The engine failed to load or failed while answering. */
    ENGINE_ERROR,
    /** [RoutingPolicy.PREFER_CLOUD] but no cloud model is set up. */
    CLOUD_UNAVAILABLE,
    /** [RoutingPolicy.PREFER_CLOUD] but the cloud call failed before answering. */
    CLOUD_ERROR,
    /** The message has an image and the model on the phone reads text only. */
    IMAGE_NOT_SUPPORTED,
}

/** One step of a routed answer: [text] is the whole answer so far. */
data class RoutedChunk(val text: String, val source: AnswerSource, val fallbackReason: FallbackReason? = null)

/** Neither on-device nor cloud can answer. [reason] says why on-device was skipped. */
class NoRouteException(
    val reason: FallbackReason,
    cause: Throwable? = null,
    val policy: RoutingPolicy = RoutingPolicy.PREFER_ON_DEVICE,
) : Exception(
    if (policy == RoutingPolicy.ON_DEVICE_ONLY) "Can't answer on-device ($reason), and the cloud is off (on-device only)"
    else "Can't answer on-device ($reason) and no cloud model is available",
    cause,
)

/** Free memory on the phone in MB, or null when unknown (the check is then skipped). */
fun interface AvailableMemory {
    fun availableMb(): Long?
}

/** [AvailableMemory] from ActivityManager.MemoryInfo.availMem. */
class AndroidAvailableMemory(context: Context) : AvailableMemory {
    private val activityManager = context.applicationContext.getSystemService(ActivityManager::class.java)
    override fun availableMb(): Long? = activityManager?.let { am ->
        ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.availMem / (1024 * 1024)
    }
}

data class RouterConfig(
    /** Below this much free memory, on-device risks being killed: use the cloud. */
    val minAvailableMemoryMb: Long = 400,
    /** The on-device answer must start within this time (covers a stuck or very slow first token). */
    val firstChunkTimeoutMs: Long = 15_000,
    /** Longest pause allowed between on-device chunks. */
    val nextChunkTimeoutMs: Long = 10_000,
    /** From this thermal level up, skip on-device. */
    val thermalLimit: ThermalLevel = ThermalLevel.SEVERE,
)

/**
 * Answers on-device when it can, otherwise through the cloud.
 *
 * Before each answer it checks, in order: model downloaded, engine error, engine ready, free memory,
 * heat. While answering on-device it falls back to the cloud on a timeout or engine error, but only
 * if nothing was shown yet; a failure halfway through an answer is thrown, so text is never mixed.
 *
 * Note: the cloud gets only the current prompt, not the on-device conversation history.
 */
class GemmaRouter(
    private val engine: InferenceEngine,
    private val cloud: CloudProvider? = null,
    private val memory: AvailableMemory = AvailableMemory { null },
    private val thermal: ThermalReader = ThermalReader { ThermalLevel.NONE },
    private val config: RouterConfig = RouterConfig(),
    private val isModelDownloaded: () -> Boolean = { true },
    /** Whether the loaded model reads images; when false, messages with images skip the phone. */
    private val supportsImages: () -> Boolean = { true },
    /** Can be changed at any time; applies from the next answer. */
    @Volatile var policy: RoutingPolicy = RoutingPolicy.PREFER_ON_DEVICE,
) {
    /** Null = answer on-device; otherwise the reason to skip it. */
    fun preCheck(): FallbackReason? {
        if (!isModelDownloaded()) return FallbackReason.MODEL_NOT_DOWNLOADED
        when (engine.state.value) {
            is EngineState.Error -> return FallbackReason.ENGINE_ERROR
            EngineState.Ready -> Unit
            else -> return FallbackReason.MODEL_NOT_READY
        }
        memory.availableMb()?.let { if (it < config.minAvailableMemoryMb) return FallbackReason.LOW_MEMORY }
        val heat = thermal.current()
        if (heat != ThermalLevel.UNKNOWN && heat >= config.thermalLimit) return FallbackReason.SEVERE_THERMAL
        return null
    }

    /** True when the next answer may come from the cloud (for the UI badge and input state). */
    fun canAnswer(): Boolean =
        preCheck() == null || (policy != RoutingPolicy.ON_DEVICE_ONLY && cloudReady())

    private fun cloudReady() = cloud?.isAvailable() == true

    /** [preCheck] for this message: an image the model can't read rules the phone out before anything else. */
    fun preCheck(prompt: Prompt): FallbackReason? =
        if (prompt.images.isNotEmpty() && !supportsImages()) FallbackReason.IMAGE_NOT_SUPPORTED else preCheck()

    fun generate(prompt: Prompt): Flow<RoutedChunk> = flow {
        when (val policy = policy) {
            RoutingPolicy.PREFER_ON_DEVICE -> {
                val skip = preCheck(prompt)
                if (skip != null) {
                    Log.i(TAG, "Routing to cloud: $skip")
                    emitCloud(prompt, skip, null)
                    return@flow
                }
                val failure = emitOnDevice(prompt, null) ?: return@flow
                Log.w(TAG, "On-device failed before answering (${failure.first}); falling back", failure.second)
                emitCloud(prompt, failure.first, failure.second)
            }
            RoutingPolicy.ON_DEVICE_ONLY -> {
                preCheck(prompt)?.let { throw NoRouteException(it, policy = policy) }
                val failure = emitOnDevice(prompt, null) ?: return@flow
                throw NoRouteException(failure.first, failure.second, policy)
            }
            RoutingPolicy.PREFER_CLOUD -> {
                var tag = FallbackReason.CLOUD_UNAVAILABLE
                var cloudFailure: Throwable? = null
                if (cloudReady()) {
                    cloudFailure = emitCloudUntilFailure(prompt) ?: return@flow
                    tag = FallbackReason.CLOUD_ERROR
                    Log.w(TAG, "Cloud failed before answering; trying on-device", cloudFailure)
                }
                preCheck(prompt)?.let { throw NoRouteException(it, cloudFailure, policy) }
                val failure = emitOnDevice(prompt, tag) ?: return@flow
                throw NoRouteException(failure.first, failure.second, policy)
            }
        }
    }

    /** Streams the cloud answer; returns the error if it failed before any text, throws if after. */
    private suspend fun FlowCollector<RoutedChunk>.emitCloudUntilFailure(prompt: Prompt): Throwable? {
        val answer = StringBuilder()
        try {
            cloud!!.generate(prompt).collect { chunk ->
                if (chunk.isNotEmpty()) {
                    answer.append(chunk)
                    emit(RoutedChunk(answer.toString(), AnswerSource.CLOUD))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (answer.isNotEmpty()) throw e
            return e
        }
        return null
    }

    /** Clears the on-device conversation. */
    fun resetConversation() = engine.resetConversation()

    /**
     * Streams the on-device answer. Returns null when it finished, or the reason and cause when it
     * failed before the first chunk. Failures after the first chunk are thrown.
     */
    private suspend fun FlowCollector<RoutedChunk>.emitOnDevice(
        prompt: Prompt,
        tag: FallbackReason?,
    ): Pair<FallbackReason, Throwable?>? =
        coroutineScope {
            val answer = StringBuilder()
            // Errors travel as items, so a failing engine doesn't cancel this scope
            val chunks: ReceiveChannel<Result<String>> = engine.generate(prompt)
                .map { Result.success(it) }
                .catch { e -> if (e is CancellationException) throw e else emit(Result.failure(e)) }
                .buffer(64)
                .produceIn(this)
            var failure: Pair<FallbackReason, Throwable?>? = null
            try {
                while (true) {
                    val timeout = if (answer.isEmpty()) config.firstChunkTimeoutMs else config.nextChunkTimeoutMs
                    val next = withTimeoutOrNull(timeout) { chunks.receiveCatching() }
                    if (next == null) {
                        val e = RouterTimeoutException(timeout)
                        if (answer.isNotEmpty()) throw e
                        failure = FallbackReason.TIMEOUT to e
                        break
                    }
                    val item = next.getOrNull() ?: break // channel closed: the answer is complete
                    val error = item.exceptionOrNull()
                    if (error != null) {
                        if (answer.isNotEmpty()) throw error
                        failure = FallbackReason.ENGINE_ERROR to error
                        break
                    }
                    val chunk = item.getOrThrow()
                    if (chunk.isEmpty()) continue
                    answer.append(chunk)
                    emit(RoutedChunk(answer.toString(), AnswerSource.ON_DEVICE, tag))
                }
            } finally {
                chunks.cancel()
            }
            failure
        }

    private suspend fun FlowCollector<RoutedChunk>.emitCloud(prompt: Prompt, reason: FallbackReason, cause: Throwable?) {
        val cloud = cloud?.takeIf { it.isAvailable() } ?: throw NoRouteException(reason, cause)
        val answer = StringBuilder()
        cloud.generate(prompt).collect { chunk ->
            if (chunk.isNotEmpty()) {
                answer.append(chunk)
                emit(RoutedChunk(answer.toString(), AnswerSource.CLOUD, reason))
            }
        }
    }

    private companion object {
        const val TAG = "GemmaRouter"
    }
}

/** The on-device model took longer than [timeoutMs] to produce its next chunk. */
class RouterTimeoutException(val timeoutMs: Long) : Exception("No on-device output for $timeoutMs ms")
