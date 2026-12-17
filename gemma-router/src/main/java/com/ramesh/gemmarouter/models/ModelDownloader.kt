package com.ramesh.gemmarouter.models

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** Progress of one download. */
data class DownloadProgress(val downloadedBytes: Long, val totalBytes: Long) {
    val fraction: Float get() = if (totalBytes <= 0) 0f else (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
}

/**
 * Why a download failed, in words a user can act on.
 * @property retryable True when trying again later can help (network drop, incomplete file).
 */
class DownloadException(message: String, val retryable: Boolean = false, cause: Throwable? = null) :
    IOException(message, cause)

/**
 * Downloads a model file with resume, a free-space check and verification.
 *
 * Data goes to `<file>.part` first. A later call continues from where it stopped (HTTP Range).
 * The file is only renamed to its final name after its size, and SHA-256 when the catalog has
 * one, match.
 *
 * @param openConnection Opens the HTTP connection; replaceable in tests.
 * @param freeBytes Free space in a folder; replaceable in tests.
 */
class ModelDownloader(
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val freeBytes: (File) -> Long = { it.usableSpace },
    /** The file's SHA-256 from Hugging Face, used when the catalog has none; replaceable in tests. */
    private val remoteSha256: (ModelSpec, String?) -> String? = { spec, token -> HuggingFaceApi().file(spec, token)?.sha256 },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    /** Where [spec] is stored under [modelsDir]. */
    fun targetFile(modelsDir: File, spec: ModelSpec): File = File(File(modelsDir, spec.id), spec.fileName)

    /** True if the final file is already there with the right size. */
    fun isDownloaded(modelsDir: File, spec: ModelSpec): Boolean =
        targetFile(modelsDir, spec).let { it.isFile && it.length() == spec.sizeBytes }

    /**
     * Downloads [spec] into [modelsDir] and returns the finished file.
     *
     * @param authToken Hugging Face access token for gated models (Gemma needs one), or null.
     * @param url Download link; defaults to the catalog's pinned link.
     * @throws DownloadException with a readable message when something goes wrong.
     */
    suspend fun download(
        spec: ModelSpec,
        modelsDir: File,
        authToken: String? = null,
        url: String = spec.downloadUrl,
        onProgress: (DownloadProgress) -> Unit = {},
    ): File = withContext(ioDispatcher) {
        val target = targetFile(modelsDir, spec)
        if (isDownloaded(modelsDir, spec) && (spec.sha256 == null || sha256Of(target) == spec.sha256)) {
            onProgress(DownloadProgress(spec.sizeBytes, spec.sizeBytes))
            return@withContext target
        }
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, target.name + ".part")
        if (part.length() > spec.sizeBytes) part.delete() // corrupt leftover

        val needed = spec.sizeBytes - part.length()
        val free = freeBytes(target.parentFile ?: modelsDir)
        if (free < needed + SAFETY_MARGIN_BYTES) {
            throw DownloadException(
                "Not enough storage: ${spec.displayName} needs ${mb(needed + SAFETY_MARGIN_BYTES)} MB free, " +
                    "only ${mb(free)} MB available.",
            )
        }

        // The checksum to verify against: pinned in the catalog, else read from Hugging Face before downloading
        val expectedSha = spec.sha256 ?: remoteSha256(spec, authToken)
        if (part.length() < spec.sizeBytes) fetch(URL(url), part, spec, authToken, onProgress)

        if (part.length() != spec.sizeBytes) {
            throw DownloadException(
                "Download incomplete: got ${part.length()} of ${spec.sizeBytes} bytes. Try again to resume.",
                retryable = true,
            )
        }
        expectedSha?.let { expected ->
            val actual = sha256Of(part)
            if (actual != expected) {
                part.delete()
                throw DownloadException("Checksum mismatch for ${spec.fileName}: the file is corrupt and was deleted.")
            }
        }
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) throw DownloadException("Could not move the finished download into place.")
        onProgress(DownloadProgress(spec.sizeBytes, spec.sizeBytes))
        target
    }

    private suspend fun fetch(
        url: URL,
        part: File,
        spec: ModelSpec,
        authToken: String?,
        onProgress: (DownloadProgress) -> Unit,
    ) {
        val start = part.length()
        val connection = openConnection(url).apply {
            connectTimeout = 30_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            authToken?.let { setRequestProperty("Authorization", "Bearer $it") }
            if (start > 0) setRequestProperty("Range", "bytes=$start-")
        }
        try {
            val code = connection.responseCode
            val append = when {
                code == HttpURLConnection.HTTP_PARTIAL -> true
                code == HttpURLConnection.HTTP_OK -> false // server ignored Range: start over
                code == HttpURLConnection.HTTP_UNAUTHORIZED || code == HttpURLConnection.HTTP_FORBIDDEN ->
                    throw DownloadException(
                        "Access denied ($code). Gemma models need a Hugging Face token, and you must accept " +
                            "the Gemma terms on the model's page first.",
                    )
                code == 416 -> return // range not satisfiable: nothing more to fetch
                else -> throw DownloadException("Server answered HTTP $code for ${spec.fileName}.", retryable = code >= 500)
            }
            var done = if (append) start else 0L
            connection.inputStream.use { input ->
                FileOutputStream(part, append).use { output ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    var lastReported = -1L
                    while (true) {
                        coroutineContext.ensureActive() // cancelling keeps the .part file for resuming
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        if (done - lastReported >= REPORT_EVERY_BYTES || done == spec.sizeBytes) {
                            onProgress(DownloadProgress(done, spec.sizeBytes))
                            lastReported = done
                        }
                    }
                }
            }
        } catch (e: DownloadException) {
            throw e
        } catch (e: IOException) {
            throw DownloadException(
                "Network error while downloading ${spec.fileName}: ${e.message}. Try again to resume.",
                retryable = true,
                cause = e,
            )
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        /** Keep 200 MB spare so the phone doesn't fill up completely. */
        const val SAFETY_MARGIN_BYTES = 200L * 1024 * 1024
        private const val BUFFER_BYTES = 256 * 1024
        private const val REPORT_EVERY_BYTES = 4L * 1024 * 1024

        private fun mb(bytes: Long) = bytes / (1024 * 1024)

        /** Lowercase hex SHA-256 of a file. */
        fun sha256Of(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(BUFFER_BYTES)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
