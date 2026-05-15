package com.ramesh.ondeviceai.data

import android.graphics.Bitmap
import com.ramesh.ondeviceai.engine.GemmaEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Content
import java.io.ByteArrayOutputStream

class AiRepository {

    private var isPersonaInitialized = false

    fun resetPersona() {
        isPersonaInitialized = false
    }

    /**
     * Sends a message to the LLM and returns a Flow of response chunks.
     */
    fun sendMessage(
        text: String,
        image: Bitmap? = null,
    ): Flow<String> = flow {
        val conversation = GemmaEngine.getConversation()

        // Inject System Persona if this is the first message or a reset
        val promptText = if (!isPersonaInitialized) {
            isPersonaInitialized = true
            "${SystemPersona.REQUIREMENTS}\n\nUser: $text"
        } else {
            text
        }

        // Formulate the prompt with GenUI instructions to ensure options are always clickable
        val finalPrompt = "$promptText\n\n(UI Instruction: If you provide multiple choices or categories, wrap each choice in square brackets like [Option Name] so the user can select them.)"

        val contents = if (image != null) {
            val stream = ByteArrayOutputStream()
            image.compress(Bitmap.CompressFormat.JPEG, 90, stream)
            val byteArray = stream.toByteArray()
            // For vision-text models, image typically comes first
            Contents.of(Content.ImageBytes(byteArray), Content.Text(finalPrompt))
        } else {
            Contents.of(finalPrompt)
        }

        var fullResponse = ""
        try {
            // In LiteRT-LM 0.10.x, sendMessageAsync returns a Flow<Message>
            conversation.sendMessageAsync(contents, emptyMap()).collect { message ->
                val chunk = message.contents.contents
                    .filterIsInstance<Content.Text>()
                    .joinToString("") { it.text }
                
                if (chunk.isNotEmpty()) {
                    fullResponse += chunk
                    emit(fullResponse)
                }
            }
        } catch (e: Exception) {
            throw e
        }
    }
}
