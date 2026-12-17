package com.ramesh.gemmarouter.models

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File
import java.util.concurrent.TimeUnit

/** Where a model download stands. */
sealed class DownloadState {
    data object NotStarted : DownloadState()
    data object Queued : DownloadState()
    data class Running(val progress: DownloadProgress) : DownloadState()
    data class Done(val file: File) : DownloadState()
    data class Failed(val message: String) : DownloadState()
}

/**
 * Background downloads with WorkManager: they survive the app closing, wait for the right
 * network, and resume after interruptions (the worker retries and continues the .part file).
 */
object ModelDownloads {

    fun modelsDir(context: Context): File = File(context.filesDir, "models")

    fun file(context: Context, spec: ModelSpec): File = ModelDownloader().targetFile(modelsDir(context), spec)

    fun isDownloaded(context: Context, spec: ModelSpec): Boolean = ModelDownloader().isDownloaded(modelsDir(context), spec)

    /**
     * Starts (or keeps) the download of [spec]. The user's Hugging Face token is read from
     * encrypted storage by the worker, so it is never written into WorkManager's database.
     *
     * @param wifiOnly Wait for an unmetered network, so big models don't use mobile data.
     * @param replaceOthers Opt-in "one model at a time": once [spec] has downloaded and passed its
     *   checks, delete every other catalog model (and [alsoDelete], e.g. a model copied by hand).
     *   Nothing is deleted if the download fails, so the phone is never left without a model.
     * @param then Work to run once the download succeeds (e.g. benchmark the new model).
     * @throws IllegalStateException if [spec] needs a licence the user hasn't accepted yet.
     */
    fun enqueue(
        context: Context,
        spec: ModelSpec,
        wifiOnly: Boolean = true,
        then: OneTimeWorkRequest? = null,
        replaceOthers: Boolean = false,
        alsoDelete: List<String> = emptyList(),
    ) {
        check(LicenseAcceptance.forDevice(context).isAccepted(spec)) {
            "Accept the ${spec.license} for ${spec.displayName} before downloading it."
        }
        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setInputData(workDataOf(KEY_MODEL_ID to spec.id))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .setRequiresStorageNotLow(true)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        var chain = WorkManager.getInstance(context).beginUniqueWork(workName(spec), ExistingWorkPolicy.KEEP, request)
        if (replaceOthers) {
            chain = chain.then(
                OneTimeWorkRequestBuilder<ReplaceOtherModelsWorker>()
                    .setInputData(workDataOf(KEY_MODEL_ID to spec.id, KEY_ALSO_DELETE to alsoDelete.toTypedArray()))
                    .build(),
            )
        }
        if (then != null) chain = chain.then(then)
        chain.enqueue()
    }

    fun cancel(context: Context, spec: ModelSpec) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(spec))
    }

    /**
     * Deletes [spec]'s file (and any half-finished download) to free space, e.g. to try another
     * model. Forgets finished download records so the screen shows "Download" again.
     * @return bytes freed.
     */
    fun delete(context: Context, spec: ModelSpec): Long {
        cancel(context, spec)
        val dir = File(modelsDir(context), spec.id)
        val freed = dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
        dir.deleteRecursively()
        WorkManager.getInstance(context).pruneWork()
        return freed
    }

    /**
     * Deletes every downloaded catalog model except [keep], plus [alsoDelete] paths.
     * Does nothing unless [keep] is fully downloaded. @return bytes freed.
     */
    fun deleteOthers(context: Context, keep: ModelSpec, alsoDelete: List<String> = emptyList()): Long {
        if (!isDownloaded(context, keep)) return 0
        val others = runCatching { ModelCatalog.loadDefault(context).models }.getOrDefault(emptyList()).filter { it.id != keep.id }
        var freed = 0L
        for (other in others) {
            val dir = File(modelsDir(context), other.id)
            if (dir.exists()) {
                freed += dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
                dir.deleteRecursively()
            }
        }
        for (path in alsoDelete) {
            val f = File(path)
            if (f.isFile && f.canonicalPath != file(context, keep).canonicalPath) { freed += f.length(); f.delete() }
        }
        WorkManager.getInstance(context).pruneWork() // other models' cards show "Download" again
        return freed
    }

    /** Live state of [spec]'s download. */
    fun observe(context: Context, spec: ModelSpec): Flow<DownloadState> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(workName(spec)).map { infos ->
            val info = infos.lastOrNull { TAG in it.tags } // ignore work chained after the download
            if (info == null) {
                if (isDownloaded(context, spec)) DownloadState.Done(file(context, spec)) else DownloadState.NotStarted
            } else {
                toDownloadState(
                    state = info.state.name,
                    downloaded = info.progress.getLong(KEY_DOWNLOADED, -1),
                    total = spec.sizeBytes,
                    path = info.outputData.getString(KEY_PATH),
                    error = info.outputData.getString(KEY_ERROR),
                    fileExists = isDownloaded(context, spec),
                )
            }
        }

    /** Maps WorkManager's state and data to a [DownloadState]; plain values so it can be unit-tested. */
    internal fun toDownloadState(
        state: String,
        downloaded: Long,
        total: Long,
        path: String?,
        error: String?,
        fileExists: Boolean = true,
    ): DownloadState =
        when (state) {
            WorkInfo.State.ENQUEUED.name, WorkInfo.State.BLOCKED.name ->
                if (downloaded > 0) DownloadState.Running(DownloadProgress(downloaded, total)) else DownloadState.Queued
            WorkInfo.State.RUNNING.name -> DownloadState.Running(DownloadProgress(maxOf(downloaded, 0), total))
            // A finished download whose file was deleted since (e.g. storage cleared) can be downloaded again.
            WorkInfo.State.SUCCEEDED.name -> when {
                !fileExists -> DownloadState.NotStarted
                path != null -> DownloadState.Done(File(path))
                else -> DownloadState.Failed("Download finished without a file")
            }
            WorkInfo.State.FAILED.name -> DownloadState.Failed(error ?: "Download failed")
            WorkInfo.State.CANCELLED.name -> DownloadState.NotStarted
            else -> DownloadState.NotStarted
        }

    /**
     * Called after each successful download with the time it took (seconds), e.g. for the app's
     * usage statistics. Errors in it are ignored.
     */
    @Volatile
    var onDownloaded: ((ModelSpec, Long) -> Unit)? = null

    internal fun workName(spec: ModelSpec) = "gemma-router-download-${spec.id}"

    internal const val TAG = "gemma-router-download"
    internal const val KEY_MODEL_ID = "modelId"
    internal const val KEY_DOWNLOADED = "downloaded"
    internal const val KEY_PATH = "path"
    internal const val KEY_ERROR = "error"
    internal const val KEY_ALSO_DELETE = "alsoDelete"
    internal const val MAX_ATTEMPTS = 10
}

/** Runs after a successful download when "one model at a time" is on: deletes the other models. */
class ReplaceOtherModelsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(ModelDownloads.KEY_MODEL_ID) ?: return Result.success()
        val spec = ModelCatalog.loadDefault(applicationContext).byId(id) ?: return Result.success()
        val extra = inputData.getStringArray(ModelDownloads.KEY_ALSO_DELETE)?.toList().orEmpty()
        val freed = ModelDownloads.deleteOthers(applicationContext, spec, extra)
        android.util.Log.i("ModelDownloads", "Kept ${spec.id}, freed ${freed / 1_000_000} MB")
        return Result.success()
    }
}

/** Runs one download; retries on network errors so the .part file resumes. */
class ModelDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getString(ModelDownloads.KEY_MODEL_ID) ?: return failure("No model id")
        val spec = ModelCatalog.loadDefault(applicationContext).byId(id) ?: return failure("Unknown model '$id'")
        val started = System.currentTimeMillis()
        return try {
            val file = ModelDownloader().download(
                spec = spec,
                modelsDir = ModelDownloads.modelsDir(applicationContext),
                authToken = HuggingFaceTokens.forDevice(applicationContext).get(),
            ) { progress -> setProgressAsync(workDataOf(ModelDownloads.KEY_DOWNLOADED to progress.downloadedBytes)) }
            runCatching { ModelDownloads.onDownloaded?.invoke(spec, (System.currentTimeMillis() - started) / 1000) }
            Result.success(workDataOf(ModelDownloads.KEY_PATH to file.absolutePath))
        } catch (e: DownloadException) {
            if (e.retryable && runAttemptCount < ModelDownloads.MAX_ATTEMPTS) Result.retry() else failure(e.message ?: "Download failed")
        }
    }

    private fun failure(message: String) = Result.failure(Data.Builder().putString(ModelDownloads.KEY_ERROR, message).build())
}
