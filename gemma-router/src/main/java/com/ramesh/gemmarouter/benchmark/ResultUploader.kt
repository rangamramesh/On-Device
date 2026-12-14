package com.ramesh.gemmarouter.benchmark

/**
 * Sends an anonymous result payload (built by [ResultSharing.payload]) somewhere it can be collected.
 * The library never calls this by itself: apps call it only after the user agreed (see [SharingConsent]).
 */
fun interface ResultUploader {
    /** Uploads [payloadJson] exactly as the user saw it; returns a submission id. Throws on failure. */
    suspend fun upload(payloadJson: String): String
}

/** Whether to upload right after a run: only with the user's standing consent and a working uploader. */
fun shouldAutoShare(optedIn: Boolean, uploaderAvailable: Boolean, results: List<BenchmarkResult>): Boolean =
    optedIn && uploaderAvailable && results.isNotEmpty()
