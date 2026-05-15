package com.ramesh.ondeviceai.engine

import com.ramesh.ondeviceai.data.ChatMessage
import com.ramesh.ondeviceai.data.Role

/**
 * A concept for managing LLM token usage and context window limits.
 * Since native tokenizers are often internal to LiteRT-LM, we use a
 * high-fidelity estimation (approx 1 token per 4 characters for English).
 */
object AiTokenizer {
    private const val CHARS_PER_TOKEN = 3.8 // Gemma specific average
    private const val MAX_CONTEXT_TOKENS = 2048
    private const val SAFETY_MARGIN = 200 // Tokens to leave free for generation

    /**
     * Estimates the number of tokens in a string.
     */
    fun estimateTokens(text: String): Int {
        if (text.isEmpty()) return 0
        return (text.length / CHARS_PER_TOKEN).toInt().coerceAtLeast(1)
    }

    /**
     * Estimates tokens for a list of messages, including role overhead.
     */
    fun estimateConversationTokens(messages: List<ChatMessage>): Int {
        return messages.sumOf { msg ->
            val roleOverhead = 4 // Tokens for <start_of_turn> tags
            estimateTokens(msg.text) + roleOverhead
        }
    }

    /**
     * Checks if the conversation is approaching the context limit.
     */
    fun getContextPressure(messages: List<ChatMessage>): Float {
        val used = estimateConversationTokens(messages)
        return (used.toFloat() / (MAX_CONTEXT_TOKENS - SAFETY_MARGIN)).coerceIn(0f, 1f)
    }

    /**
     * Suggests if the conversation should be trimmed or cleared to avoid "overload" repetition.
     */
    fun shouldTrimContext(messages: List<ChatMessage>): Boolean {
        return estimateConversationTokens(messages) > (MAX_CONTEXT_TOKENS - SAFETY_MARGIN)
    }
}
