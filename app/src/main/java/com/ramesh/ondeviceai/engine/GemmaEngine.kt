package com.ramesh.ondeviceai.engine

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend.GPU
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

sealed class EngineState {
    object Idle : EngineState()
    object Loading : EngineState()
    object Ready : EngineState()
    data class Error(val message: String) : EngineState()
}

/**
 * Singleton wrapper for the LiteRT-LM Engine.
 */
object GemmaEngine {
    private const val TAG = "GemmaEngine"
    private var engine: Engine? = null
    private var activeConversation: Conversation? = null

    var state: EngineState = EngineState.Idle
        private set

    /**
     * Initializes the Engine. 
     * Using CPU backend by default for stability.
     */
    suspend fun initialize(
        context: Context,
        modelPath: String,
        onStateChange: (EngineState) -> Unit
    ) = withContext(Dispatchers.IO) {
        if (state == EngineState.Ready) return@withContext

        state = EngineState.Loading
        onStateChange(state)

        try {
            val modelFile = File(modelPath)
            if (!modelFile.exists()) {
                state = EngineState.Error("Model not found at: $modelPath")
                onStateChange(state)
                return@withContext
            }

            // 1. Configure the Engine with both general and vision backends using GPU
            val config = EngineConfig(
                modelPath = modelPath,
                backend = GPU(),
                visionBackend = GPU(), // Required by the model
                cacheDir = context.cacheDir.path,
                maxNumTokens = 2048
            )

            // 2. Instantiate and Initialize
            val newEngine = Engine(config)
            Log.d(TAG, "Initializing native engine...")
            newEngine.initialize() 
            engine = newEngine

            // 3. Setup a conversation
            val conversationConfig = ConversationConfig(
                systemInstruction = null, // Some models crash if system instruction is provided separately from the prompt
                initialMessages = emptyList(),
                tools = emptyList(),
                samplerConfig = SamplerConfig(
                    topK = 40,
                    topP = 0.9,
                    temperature = 0.2,
                    seed = 0
                ),
                automaticToolCalling = true,
                channels = null
            )
            
            Log.d(TAG, "Creating conversation...")
            activeConversation = newEngine.createConversation(conversationConfig)

            Log.d(TAG, "Engine ready.")
            state = EngineState.Ready
            onStateChange(state)
        } catch (e: Exception) {
            Log.e(TAG, "Initialization failed", e)
            state = EngineState.Error("Engine Init Failed: ${e.localizedMessage}")
            onStateChange(state)
        }
    }

    /**
     * Returns the active conversation.
     */
    fun getConversation(): Conversation =
        activeConversation ?: error("Conversation not initialized. Call initialize() first.")

    /**
     * Releases memory.
     */
    fun close() {
        Log.d(TAG, "Closing engine and conversation")
        activeConversation?.close()
        engine?.close()
        activeConversation = null
        engine = null
        state = EngineState.Idle
    }
}
