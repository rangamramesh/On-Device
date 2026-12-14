package com.ramesh.gemmarouter.firebase

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.ramesh.gemmarouter.benchmark.ResultSharing
import com.ramesh.gemmarouter.benchmark.ResultUploader
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Stores opt-in anonymous benchmark payloads in Cloud Firestore, collection [COLLECTION].
 * Clients may only create documents (see firebase/firestore.rules); a nightly GitHub Action reads
 * them with a service account, validates them and opens a PR adding them to results/.
 */
class FirestoreResultUploader private constructor(private val db: FirebaseFirestore) : ResultUploader {

    override suspend fun upload(payloadJson: String): String = suspendCancellableCoroutine { cont ->
        db.collection(COLLECTION)
            .add(submission(payloadJson) + ("createdAt" to FieldValue.serverTimestamp()))
            .addOnSuccessListener { ref -> cont.resume(ref.id) }
            .addOnFailureListener { e -> cont.resumeWithException(e) }
    }

    companion object {
        const val COLLECTION = "benchmark_submissions"

        /** Null when the app has no Firebase config, so sharing simply isn't offered. */
        fun ifConfigured(context: Context): FirestoreResultUploader? =
            if (FirebaseApp.getApps(context.applicationContext).isEmpty()) null
            else FirestoreResultUploader(FirebaseFirestore.getInstance())
    }
}

/** The stored fields besides the server timestamp; must match firebase/firestore.rules. */
internal fun submission(payloadJson: String): Map<String, Any> {
    require(payloadJson.length <= MAX_PAYLOAD_CHARS) { "Payload too large" }
    return mapOf("payload" to payloadJson, "payloadVersion" to ResultSharing.PAYLOAD_VERSION)
}

internal const val MAX_PAYLOAD_CHARS = 20_000
