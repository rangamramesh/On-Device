package com.ramesh.ondeviceai.data

import android.graphics.Bitmap
import com.ramesh.gemmarouter.InferenceEngine
import com.ramesh.gemmarouter.Prompt
import com.ramesh.gemmarouter.router.GemmaRouter
import com.ramesh.gemmarouter.router.RoutedChunk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.io.ByteArrayOutputStream

/**
 * Chat on top of [GemmaRouter]: on-device when possible, cloud otherwise.
 * Without a router argument it is on-device only (with the router's timeouts).
 */
class AiRepository(
    private val engine: InferenceEngine,
    private val router: GemmaRouter = GemmaRouter(engine),
) {

    private var isPersonaInitialized = false

    /** Starts a fresh chat: the model forgets earlier turns and gets the persona again. */
    fun resetConversation() {
        isPersonaInitialized = false
        engine.resetConversation()
    }

    /**
     * Sends a message to the model and emits the answer so far after each new chunk.
     */
    fun sendMessage(
        text: String,
        image: Bitmap? = null,
    ): Flow<String> = sendMessage(text, image?.toJpegBytes())

    internal fun sendMessage(text: String, imageBytes: ByteArray?): Flow<String> =
        sendRouted(text, imageBytes).map { it.text }

    /** Like [sendMessage], with where each answer came from (on-device or cloud) and why. */
    fun sendRouted(text: String, image: Bitmap?): Flow<RoutedChunk> = sendRouted(text, image?.toJpegBytes())

    internal fun sendRouted(text: String, imageBytes: ByteArray?): Flow<RoutedChunk> = flow {
        // Inject the system persona on the first message after a reset
        val promptText = if (!isPersonaInitialized) {
            isPersonaInitialized = true
            "${SystemPersona.REQUIREMENTS}\n\nUser: $text"
        } else {
            text
        }

        // Ask for choices in [brackets] so the UI can turn them into buttons
        val finalPrompt = "$promptText\n\n(UI Instruction: If you provide multiple choices or categories, " +
            "wrap each choice in square brackets like [Option Name] so the user can select them.)"

        val prompt = Prompt(text = finalPrompt, images = listOfNotNull(imageBytes))

        router.generate(prompt).collect { emit(it) }
    }

    private fun Bitmap.toJpegBytes(): ByteArray =
        ByteArrayOutputStream().use { stream ->
            compress(Bitmap.CompressFormat.JPEG, 90, stream)
            stream.toByteArray()
        }
}
