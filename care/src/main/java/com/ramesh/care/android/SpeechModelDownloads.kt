package com.ramesh.care.android

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.ramesh.gemmarouter.models.DownloadException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Where a background speech-model download stands. */
sealed class SpeechDownloadState {
    object NotStarted : SpeechDownloadState()
    object Queued : SpeechDownloadState()
    data class Running(val downloadedBytes: Long, val totalBytes: Long) : SpeechDownloadState() {
        val fraction: Float get() = if (totalBytes <= 0) 0f else (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
    }
    object Done : SpeechDownloadState()
    data class Failed(val message: String) : SpeechDownloadState()
}

/**
 * Downloads speech models in the background with WorkManager, so a 640 MB download survives the
 * app being closed. By default only on unmetered networks (Wi-Fi), to spare mobile data plans.
 */
object SpeechModelDownloads {

    private const val KEY_MODEL_ID = "model_id"
    private const val KEY_DONE = "done"
    private const val KEY_TOTAL = "total"
    private const val KEY_ERROR = "error"

    fun enqueue(context: Context, modelId: String, wifiOnly: Boolean = true) {
        val request = OneTimeWorkRequestBuilder<SpeechModelDownloadWorker>()
            .setInputData(workDataOf(KEY_MODEL_ID to modelId))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .setRequiresStorageNotLow(true)
                    .build(),
            )
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(workName(modelId), ExistingWorkPolicy.KEEP, request)
    }

    fun cancel(context: Context, modelId: String) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(modelId))
    }

    fun observe(context: Context, modelId: String): Flow<SpeechDownloadState> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(workName(modelId)).map { infos ->
            val info = infos.lastOrNull() ?: return@map SpeechDownloadState.NotStarted
            when (info.state) {
                WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> SpeechDownloadState.Queued
                WorkInfo.State.RUNNING -> SpeechDownloadState.Running(info.progress.getLong(KEY_DONE, 0), info.progress.getLong(KEY_TOTAL, 0))
                WorkInfo.State.SUCCEEDED -> SpeechDownloadState.Done
                WorkInfo.State.FAILED -> SpeechDownloadState.Failed(info.outputData.getString(KEY_ERROR) ?: "Download fehlgeschlagen")
                WorkInfo.State.CANCELLED -> SpeechDownloadState.NotStarted
            }
        }

    internal fun workName(modelId: String) = "care-speech-download-$modelId"

    internal fun progressData(done: Long, total: Long): Data = workDataOf(KEY_DONE to done, KEY_TOTAL to total)
    internal fun errorData(message: String): Data = workDataOf(KEY_ERROR to message)
    internal fun modelId(data: Data): String? = data.getString(KEY_MODEL_ID)
}

class SpeechModelDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = SpeechModelDownloads.modelId(inputData) ?: return Result.failure(SpeechModelDownloads.errorData("Kein Modell angegeben"))
        val spec = CareModels.speechCatalog(applicationContext).byId(id)
            ?: return Result.failure(SpeechModelDownloads.errorData("Unbekanntes Sprachmodell '$id'"))
        return try {
            var lastReported = -1L
            SpeechModelStore(applicationContext).download(spec) { p ->
                // WorkManager progress is persisted; report at most every 4 MB
                if (p.downloadedBytes - lastReported >= 4L * 1024 * 1024 || p.downloadedBytes == p.totalBytes) {
                    lastReported = p.downloadedBytes
                    setProgressAsync(SpeechModelDownloads.progressData(p.downloadedBytes, p.totalBytes))
                }
            }
            Result.success()
        } catch (e: DownloadException) {
            if (e.retryable && runAttemptCount < MAX_RETRIES) Result.retry()
            else Result.failure(SpeechModelDownloads.errorData(e.message ?: "Download fehlgeschlagen"))
        }
    }

    private companion object {
        const val MAX_RETRIES = 3
    }
}
