package com.ramesh.gemmarouter

/**
 * One user turn sent to the model.
 *
 * @property text The text of the turn.
 * @property images Encoded images (for example JPEG bytes), sent before the text.
 */
class Prompt(
    val text: String,
    val images: List<ByteArray> = emptyList(),
) {
    init {
        require(text.isNotBlank() || images.isNotEmpty()) { "A prompt needs text or at least one image" }
    }

    override fun toString(): String = "Prompt(text=${text.take(40)}…, images=${images.size})"
}
