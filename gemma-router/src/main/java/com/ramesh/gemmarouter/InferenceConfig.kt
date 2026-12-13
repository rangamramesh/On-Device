package com.ramesh.gemmarouter

/** Hardware that runs the model. */
enum class ComputeBackend { CPU, GPU }

/** Controls how the next token is picked. */
data class SamplingConfig(
    val topK: Int = 40,
    val topP: Double = 0.9,
    val temperature: Double = 0.2,
    val seed: Int = 0,
) {
    init {
        require(topK > 0) { "topK must be positive, was $topK" }
        require(topP in 0.0..1.0) { "topP must be between 0 and 1, was $topP" }
        require(temperature >= 0.0) { "temperature must not be negative, was $temperature" }
    }
}

/**
 * Everything an [InferenceEngine] needs to load a model.
 *
 * @property modelPath Absolute path to the model file on the device.
 * @property backend Hardware for text generation.
 * @property visionBackend Hardware for image input, or `null` for a text-only model.
 *   Setting it for a model without a vision encoder can make loading fail.
 * @property maxTokens Context window: prompt plus answer, in tokens.
 * @property cacheDir Folder the runtime may use for compiled kernels, or `null` for none.
 * @property sampling How tokens are sampled.
 * @property collectStats Ask the runtime for exact timing and token counts after each answer
 *   (see [InferenceEngine.lastStats]). Without it, only clock timings are available.
 */
data class InferenceConfig(
    val modelPath: String,
    val backend: ComputeBackend = ComputeBackend.GPU,
    val visionBackend: ComputeBackend? = null,
    val maxTokens: Int = 2048,
    val cacheDir: String? = null,
    val sampling: SamplingConfig = SamplingConfig(),
    val collectStats: Boolean = false,
) {
    init {
        require(modelPath.isNotBlank()) { "modelPath must not be blank" }
        require(maxTokens > 0) { "maxTokens must be positive, was $maxTokens" }
    }

    /** True when the engine should accept images. */
    val supportsImages: Boolean get() = visionBackend != null
}
