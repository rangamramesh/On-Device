package com.ramesh.ondeviceai.data

import android.graphics.Bitmap
import com.ramesh.gemmarouter.InferenceEngine
import com.ramesh.gemmarouter.Prompt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.ByteArrayOutputStream

class AiRepository(private val engine: InferenceEngine) {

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

    internal fun sendMessage(text: String, imageBytes: ByteArray?): Flow<String> = flow {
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

        val fullResponse = StringBuilder()
        engine.generate(prompt).collect { chunk ->
            fullResponse.append(chunk)
            emit(fullResponse.toString())
        }
    }

    private fun Bitmap.toJpegBytes(): ByteArray =
        ByteArrayOutputStream().use { stream ->
            compress(Bitmap.CompressFormat.JPEG, 90, stream)
            stream.toByteArray()
        }
}
