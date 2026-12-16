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
    /**
     * Shown in the chat while the app is open, but never saved: Gson can't store a Bitmap, and
     * a Bitmap read back from the history file has no pixels and crashes the app when drawn.
     * Transient also makes Gson ignore "image" entries in history files saved by older versions.
     */
    @Transient val image: Bitmap? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val isStreaming: Boolean = false,
    /** Where a model answer came from (T21); null for user messages and older saved chats. */
    val source: AnswerSource? = null,
    /** Why the router didn't use its first choice, if it didn't. */
    val fallbackReason: FallbackReason? = null,
    /** The answer failed; [text] says why (shown as an error banner with Retry). */
    val isError: Boolean = false,
)

/** Badge text for a model answer: just where it came from, "On device" or "Cloud"; null when unknown. */
fun answerBadge(source: AnswerSource?, @Suppress("UNUSED_PARAMETER") reason: FallbackReason? = null): String? = when (source) {
    AnswerSource.ON_DEVICE -> "On device"
    AnswerSource.CLOUD -> "Cloud"
    null -> null
}

/** Why an answer came from where it did, shown when the badge is tapped. */
fun answerReason(source: AnswerSource?, reason: FallbackReason?): String? = when (source) {
    null -> null
    AnswerSource.ON_DEVICE -> "Answered by the model on this phone. Nothing left the phone." +
        if (reason == FallbackReason.CLOUD_ERROR || reason == FallbackReason.CLOUD_UNAVAILABLE) " The cloud was preferred but wasn't available." else ""
    AnswerSource.CLOUD -> "Answered in the cloud (Gemini) because " + fallbackWhy(reason) + "."
}

/** "the model on this phone reads text only, not images" */
fun fallbackWhy(reason: FallbackReason?): String = when (reason) {
    null -> "you chose to prefer the cloud"
    FallbackReason.MODEL_NOT_DOWNLOADED -> "no model is downloaded on this phone yet"
    FallbackReason.MODEL_NOT_READY -> "the model on this phone was still loading"
    FallbackReason.LOW_MEMORY -> "the phone was low on free memory"
    FallbackReason.SEVERE_THERMAL -> "the phone was too hot"
    FallbackReason.TIMEOUT -> "the model on this phone was too slow to answer"
    FallbackReason.ENGINE_ERROR -> "the model on this phone couldn't answer"
    FallbackReason.CLOUD_UNAVAILABLE, FallbackReason.CLOUD_ERROR -> "the cloud was preferred"
    FallbackReason.IMAGE_NOT_SUPPORTED -> "the model on this phone reads text only, not images"
}
