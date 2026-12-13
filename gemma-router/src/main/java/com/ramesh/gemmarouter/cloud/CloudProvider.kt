package com.ramesh.gemmarouter.cloud

import com.ramesh.gemmarouter.Prompt
import kotlinx.coroutines.flow.Flow

/**
 * A cloud model used when the phone can't answer on-device.
 *
 * Implementations must never ship an API key inside the app: use a backend that authenticates the
 * app itself, such as Firebase AI Logic with App Check (see the gemma-router-firebase module).
 */
interface CloudProvider {
    /** Short name for logs and the UI badge, e.g. "firebase:gemini-3.5-flash-lite". */
    val name: String

    /** False when the provider isn't set up (e.g. no Firebase config) — then don't route to it. */
    fun isAvailable(): Boolean

    /**
     * Streams the answer as text chunks (each chunk is new text, not the whole answer so far).
     * Errors are thrown as [CloudException].
     */
    fun generate(prompt: Prompt): Flow<String>
}

/** A cloud call failed. [retryable] is true for network and quota problems, false for bad requests or setup. */
class CloudException(message: String, val retryable: Boolean, cause: Throwable? = null) : Exception(message, cause)

/** Detects the MIME type of encoded image bytes, which cloud APIs require next to the data. */
object ImageMime {
    fun sniff(bytes: ByteArray): String? = when {
        bytes.startsWith(0xFF, 0xD8, 0xFF) -> "image/jpeg"
        bytes.startsWith(0x89, 0x50, 0x4E, 0x47) -> "image/png"
        bytes.size >= 12 && bytes.startsWith(0x52, 0x49, 0x46, 0x46) &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte() -> "image/webp"
        bytes.startsWith(0x47, 0x49, 0x46) -> "image/gif"
        else -> null
    }

    private fun ByteArray.startsWith(vararg b: Int) =
        size >= b.size && b.indices.all { this[it] == b[it].toByte() }
}

/** Turns the chunks of [CloudProvider.generate] into the growing answer, as the chat UI shows it. */
fun Flow<String>.accumulate(): Flow<String> = kotlinx.coroutines.flow.flow {
    val sb = StringBuilder()
    collect { chunk ->
        if (chunk.isNotEmpty()) {
            sb.append(chunk)
            emit(sb.toString())
        }
    }
}
