package com.ramesh.care.android

import android.content.Context
import com.ramesh.care.core.speech.InstalledSpeechModel
import com.ramesh.care.core.speech.SpeechModelSpec
import com.ramesh.gemmarouter.models.DownloadException
import com.ramesh.gemmarouter.models.DownloadProgress
import com.ramesh.gemmarouter.models.HuggingFaceApi
import com.ramesh.gemmarouter.models.ModelDownloader
import com.ramesh.gemmarouter.models.ModelSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Downloads, checks and finds speech models in the app's private storage
 * (`files/models/speech/<model id>/`).
 *
 * Every file is fetched at the catalog's pinned revision. Its exact size and SHA-256 come from
 * Hugging Face's API for that revision and are checked after download (small text files without
 * a SHA-256 are checked by size). Interrupted downloads resume. A model counts as installed only
 * once all its files passed, recorded in a marker file, so a half-finished download is never loaded.
 */
class SpeechModelStore(
    context: Context,
    private val downloader: ModelDownloader = ModelDownloader(),
    private val api: HuggingFaceApi = HuggingFaceApi(),
) {
    private val root = File(context.applicationContext.filesDir, "models/speech")

    fun directory(spec: SpeechModelSpec): File = File(root, spec.id)

    fun isInstalled(spec: SpeechModelSpec): Boolean {
        val dir = directory(spec)
        val marker = File(dir, MARKER)
        if (!marker.isFile) return false
        val expected = marker.readLines().mapNotNull { line ->
            line.split('\t').takeIf { it.size == 2 }?.let { (name, size) -> name to size.toLongOrNull() }
        }.toMap()
        return spec.files.values.all { name -> File(dir, name).let { it.isFile && it.length() == expected[name] } }
    }

    fun installed(spec: SpeechModelSpec): InstalledSpeechModel? =
        if (isInstalled(spec)) InstalledSpeechModel(spec, directory(spec)) else null

    /** Bytes the model's files use on the phone right now (also counts partial downloads). */
    fun bytesOnDisk(spec: SpeechModelSpec): Long = directory(spec).walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /**
     * Downloads every file of [spec] that is missing or damaged.
     * @param onProgress Bytes done and total across all files.
     * @throws DownloadException with a readable message; `retryable` when trying again may help.
     */
    suspend fun download(spec: SpeechModelSpec, onProgress: (DownloadProgress) -> Unit = {}): InstalledSpeechModel =
        withContext(Dispatchers.IO) {
            val dir = directory(spec).apply { mkdirs() }
            File(dir, MARKER).delete()

            // Sizes and hashes first, so progress can be shown against the real total
            val files = spec.files.values.distinct().map { name ->
                val probe = fileSpec(spec, name, sizeBytes = 1, sha256 = null)
                val remote = api.file(probe, null)
                    ?: throw DownloadException("Hugging Face ist nicht erreichbar. Bitte Internetverbindung prüfen.", retryable = true)
                if (remote.sizeBytes <= 0) throw DownloadException("$name fehlt im Modell ${spec.huggingFaceRepo} (Revision ${spec.revision.take(8)})")
                fileSpec(spec, name, remote.sizeBytes, remote.sha256)
            }
            val total = files.sumOf { it.sizeBytes }
            if (dir.usableSpace < total - bytesOnDisk(spec) + SPACE_MARGIN) {
                throw DownloadException("Nicht genug Speicherplatz: ${total / MB} MB werden benötigt.")
            }

            var done = 0L
            for (file in files) {
                downloader.download(file, root) { p -> onProgress(DownloadProgress(done + p.downloadedBytes, total)) }
                done += file.sizeBytes
            }
            File(dir, MARKER).writeText(files.joinToString("\n") { "${it.fileName}\t${it.sizeBytes}" })
            onProgress(DownloadProgress(total, total))
            InstalledSpeechModel(spec, dir)
        }

    /** Removes the model's files. Returns the bytes freed. */
    fun delete(spec: SpeechModelSpec): Long {
        val dir = directory(spec)
        val bytes = bytesOnDisk(spec)
        dir.deleteRecursively()
        return bytes
    }

    /** One file as gemma-router's downloader understands it; stored under `root/<spec.id>/<name>`. */
    private fun fileSpec(spec: SpeechModelSpec, name: String, sizeBytes: Long, sha256: String?) = ModelSpec(
        id = spec.id,
        displayName = spec.displayName,
        huggingFaceRepo = spec.huggingFaceRepo,
        revision = spec.revision,
        fileName = name,
        sizeBytes = sizeBytes,
        sha256 = sha256,
        minRamGb = spec.minRamGb,
        supportsImages = false,
        license = spec.license,
        licenseUrl = spec.licenseUrl,
        requiresLicenseAcceptance = false,
    )

    private companion object {
        const val MARKER = ".installed"
        const val MB = 1024L * 1024
        const val SPACE_MARGIN = 100 * MB
    }
}
