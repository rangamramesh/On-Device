package com.ramesh.gemmarouter.firebase

import android.content.Context
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.content
import com.ramesh.gemmarouter.Prompt
import com.ramesh.gemmarouter.cloud.CloudException
import com.ramesh.gemmarouter.cloud.CloudProvider
import com.ramesh.gemmarouter.cloud.ImageMime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.mapNotNull

/**
 * Cloud fallback through Firebase AI Logic (Gemini Developer API).
 *
 * No API key is in the app: Firebase's proxy holds it, and App Check proves the request comes from
 * this app. Create one with [ifConfigured], which returns null when the app has no Firebase config
 * (no google-services.json), so the app still builds and runs on-device only.
 */
class FirebaseCloudProvider private constructor(
    private val model: GenerativeModel,
    modelName: String,
) : CloudProvider {

    override val name = "firebase:$modelName"

    override fun isAvailable() = true

    override fun generate(prompt: Prompt): Flow<String> =
        model.generateContentStream(prompt.toContent())
            .mapNotNull { it.text }
            .catch { e ->
                if (e is CancellationException) throw e
                Log.w(TAG, "Cloud generation failed", e)
                throw CloudException(e.message ?: e.javaClass.simpleName, retryable = isRetryable(e), cause = e)
            }

    companion object {
        private const val TAG = "FirebaseCloudProvider"

        /** Fast, low-cost default. Override it when Google retires or renames the model. */
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"

        /** Returns a provider, or null when Firebase isn't set up in this app. */
        fun ifConfigured(context: Context, modelName: String = DEFAULT_MODEL): FirebaseCloudProvider? {
            if (FirebaseApp.getApps(context.applicationContext).isEmpty()) {
                Log.i(TAG, "No Firebase config (google-services.json): cloud fallback is off")
                return null
            }
            val model = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(modelName)
            return FirebaseCloudProvider(model, modelName)
        }

        private fun Prompt.toContent(): Content = content {
            images.forEach { bytes -> inlineData(bytes, ImageMime.sniff(bytes) ?: "image/jpeg") }
            if (text.isNotBlank()) text(text)
        }

        private fun isRetryable(e: Throwable): Boolean = retryableFor(e.javaClass.simpleName, e.message)
    }
}

/**
 * Whether a failed cloud call is worth retrying, judged by the SDK exception's class name and message
 * (kept apart from Firebase types so it can be unit-tested on the JVM).
 */
internal fun retryableFor(exceptionName: String, message: String?): Boolean {
    val m = message.orEmpty().lowercase()
    return when {
        exceptionName in setOf("QuotaExceededException", "ServiceConnectionHandshakeFailedException") -> true
        exceptionName in setOf("InvalidAPIKeyException", "PromptBlockedException", "InvalidStateException",
            "UnsupportedUserLocationException", "ServiceDisabledException", "SerializationException") -> false
        "timeout" in m || "timed out" in m || "unavailable" in m || "429" in m || "503" in m || "network" in m -> true
        else -> false
    }
}
