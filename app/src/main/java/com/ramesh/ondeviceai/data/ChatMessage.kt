package com.ramesh.ondeviceai.data

import android.graphics.Bitmap
import com.ramesh.gemmarouter.router.AnswerSource
import com.ramesh.gemmarouter.router.FallbackReason
import java.util.UUID

enum class Role { USER, MODEL }

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: Role,
    val text: String,
    val image: Bitmap? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val isStreaming: Boolean = false,
    /** Where a model answer came from (T21); null for user messages and older saved chats. */
    val source: AnswerSource? = null,
    /** Why the router didn't use its first choice, if it didn't. */
    val fallbackReason: FallbackReason? = null,
    /** The answer failed; [text] says why (shown as an error banner with Retry). */
    val isError: Boolean = false,
)

/** Badge text for a model answer, e.g. "On-device" or "Cloud · low memory"; null when unknown. */
fun answerBadge(source: AnswerSource?, reason: FallbackReason?): String? {
    val where = when (source) {
        AnswerSource.ON_DEVICE -> "On-device"
        AnswerSource.CLOUD -> "Cloud"
        null -> return null
    }
    val why = when (reason) {
        null -> null
        FallbackReason.MODEL_NOT_DOWNLOADED -> "no model"
        FallbackReason.MODEL_NOT_READY -> "model loading"
        FallbackReason.LOW_MEMORY -> "low memory"
        FallbackReason.SEVERE_THERMAL -> "phone hot"
        FallbackReason.TIMEOUT -> "too slow"
        FallbackReason.ENGINE_ERROR -> "engine error"
        FallbackReason.CLOUD_UNAVAILABLE -> "no cloud"
        FallbackReason.CLOUD_ERROR -> "cloud failed"
    }
    return if (why == null) where else "$where · $why"
}
