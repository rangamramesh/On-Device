package com.ramesh.ondeviceai.data

import android.graphics.Bitmap
import java.util.UUID

enum class Role { USER, MODEL }

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: Role,
    val text: String,
    val image: Bitmap? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val isStreaming: Boolean = false,
)
