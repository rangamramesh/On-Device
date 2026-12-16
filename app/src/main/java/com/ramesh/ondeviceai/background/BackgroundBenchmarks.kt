package com.ramesh.ondeviceai.background

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.ListenableWorker.Result
import androidx.work.WorkerParameters
import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.InferenceConfig
import com.ramesh.gemmarouter.benchmark.BenchmarkJson
import com.ramesh.gemmarouter.benchmark.BenchmarkResult
import com.ramesh.gemmarouter.benchmark.BenchmarkRunner
import com.ramesh.gemmarouter.benchmark.ResultSharing
import com.ramesh.gemmarouter.benchmark.SharingConsent
import com.ramesh.gemmarouter.device.DeviceProfiler
import com.ramesh.gemmarouter.firebase.FirestoreResultUploader
import com.ramesh.gemmarouter.models.KeyValueStore
import com.ramesh.gemmarouter.models.PrefsStore
import com.ramesh.ondeviceai.data.ModelFiles
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Stops two copies of a model being in memory at once. */
object EngineGuard {
    /** The chat has a model loaded. */
    val chatLoaded = AtomicBoolean(false)
    /** A benchmark is running, from the Benchmark screen or in the background. */
    val benchmarkRunning = AtomicBoolean(false)
    val busy: Boolean get() = chatLoaded.get() || benchmarkRunning.get()
}

/** What has been measured in the current round. A round restarts when the model, app or Android changes, or after 30 days. */
data class RoundState(val fingerprint: String?, val startedMs: Long, val done: Set<ComputeBackend>, val attempts: Int) {
    /** [backend] is measured (or given up on); the attempt count starts over for the next one. */
    fun finish(backend: ComputeBackend) = copy(done = done + backend, attempts = 0)
}

/** Pure decisions, unit-tested. */
object BackgroundPlan {
    const val ROUND_MS = 30L * 24 * 60 * 60 * 1000
    /** A backend that keeps getting interrupted (e.g. too slow to finish in the background) is skipped after this. */
    const val MAX_ATTEMPTS = 3

    /** The state for this round: the same one, or a fresh one if something changed or it is old. */
    fun current(state: RoundState, fingerprint: String, nowMs: Long): RoundState =
        if (state.fingerprint == fingerprint && nowMs - state.startedMs < ROUND_MS) state
        else RoundState(fingerprint, nowMs, emptySet(), 0)

    /** The next backend to measure, or null when this round is complete. GPU only where it is usable. */
    fun next(state: RoundState, gpuUsable: Boolean): ComputeBackend? =
        listOfNotNull(ComputeBackend.CPU, ComputeBackend.GPU.takeIf { gpuUsable })
            .firstOrNull { it !in state.done }

    /** "about 23 words a second" from tokens per second (1 token ≈ ¾ of an English word). */
    fun wordsPerSecond(tokensPerSecond: Double): Int = Math.round(tokensPerSecond * 0.75).toInt()
}

/** Settings and saved state for background benchmarks. */
class BackgroundStore(private val store: KeyValueStore) {
    constructor(context: Context) : this(PrefsStore(context, "background_benchmark"))

    /** On unless the user turned it off. */
    var enabled: Boolean
        get() = store.get("enabled") != "no"
        set(v) = store.put("enabled", if (v) null else "no")

    /** The one-time "share anonymously?" question was answered. */
    var consentAsked: Boolean
        get() = store.get("consent_asked") == "yes"
        set(v) = store.put("consent_asked", if (v) "yes" else null)

    /** Best measured speed waiting to be shared, for the question card; 0 if none. */
    var pendingBestTokensPerSecond: Double
        get() = store.get("pending_best")?.toDoubleOrNull() ?: 0.0
        set(v) = store.put("pending_best", if (v > 0) v.toString() else null)

    var pendingModel: String
        get() = store.get("pending_model").orEmpty()
        set(v) = store.put("pending_model", v.ifEmpty { null })

    /** A just-downloaded model to measure before the one in use; cleared once it's measured. */
    var priorityModelPath: String
        get() = store.get("priority_model").orEmpty()
        set(v) = store.put("priority_model", v.ifEmpty { null })

    /** Progress per model, so measuring a new model doesn't restart the old one's round. */
    fun round(modelKey: String): RoundState {
        val k = key(modelKey)
        return RoundState(
            fingerprint = store.get("round_fp$k"),
            startedMs = store.get("round_start$k")?.toLongOrNull() ?: 0,
            done = store.get("round_done$k").orEmpty().split(',').mapNotNull { n -> ComputeBackend.entries.firstOrNull { it.name == n } }.toSet(),
            attempts = store.get("round_attempts$k")?.toIntOrNull() ?: 0,
        )
    }

    fun setRound(modelKey: String, v: RoundState) {
        val k = key(modelKey)
        store.put("round_fp$k", v.fingerprint)
        store.put("round_start$k", v.startedMs.toString())
        store.put("round_done$k", v.done.joinToString(",") { it.name })
        store.put("round_attempts$k", v.attempts.toString())
    }

    private fun key(modelKey: String) = ":" + modelKey.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_")
}

/**
 * Background benchmarks: measure the model the user already has, when the phone is idle (not in
 * use, screen off) and the battery isn't low. They never change the user's model and never
 * download anything. Results are shared only with the user's consent.
 */
object BackgroundBenchmarks {
    private const val PERIODIC = "background-benchmark"
    private const val NEXT = "background-benchmark-next"
    private const val SYNC = "background-benchmark-sync"
    private const val TAG = "BackgroundBenchmarks"
    /** One-time runs (after a download, or the second backend), which give way when the user opens the chat. */
    private const val ONCE_TAG = "background-benchmark-once"
    internal const val KEY_IMMEDIATE = "immediate"

    private fun idleConstraints() = Constraints.Builder()
        .setRequiresDeviceIdle(true)
        .setRequiresBatteryNotLow(true)
        .setRequiresStorageNotLow(true)
        .build()

    /** Right away, as long as the battery isn't low. */
    private fun soonConstraints() = Constraints.Builder()
        .setRequiresBatteryNotLow(true)
        .setRequiresStorageNotLow(true)
        .build()

    private fun onceRequest(immediate: Boolean) = OneTimeWorkRequestBuilder<BackgroundBenchmarkWorker>()
        .setConstraints(if (immediate) soonConstraints() else idleConstraints())
        .setInputData(androidx.work.workDataOf(KEY_IMMEDIATE to immediate))
        .addTag(ONCE_TAG)
        .build()

    /**
     * Work to chain after [spec]'s download: measure the new model as soon as it's on the phone,
     * instead of waiting for an idle moment. Null when background benchmarks are off.
     */
    fun afterDownload(context: Context, spec: com.ramesh.gemmarouter.models.ModelSpec): androidx.work.OneTimeWorkRequest? {
        val store = BackgroundStore(context)
        if (!store.enabled) return null
        store.priorityModelPath = com.ramesh.gemmarouter.models.ModelDownloads.file(context, spec).path
        return onceRequest(immediate = true)
    }

    /**
     * The user wants the model (chat or a manual benchmark): stop one-time background runs and
     * wait briefly for their model to be freed. Unfinished work resumes at the next idle moment.
     */
    suspend fun yieldToUser(context: Context) {
        WorkManager.getInstance(context).cancelAllWorkByTag(ONCE_TAG)
        kotlinx.coroutines.withTimeoutOrNull(10_000) {
            while (EngineGuard.benchmarkRunning.get()) kotlinx.coroutines.delay(100)
        }
    }

    /** Call at start-up and when the setting changes. */
    fun apply(context: Context) {
        val wm = WorkManager.getInstance(context)
        if (BackgroundStore(context).enabled) {
            wm.enqueueUniquePeriodicWork(
                PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<BackgroundBenchmarkWorker>(1, TimeUnit.DAYS).setConstraints(idleConstraints()).build(),
            )
        } else {
            wm.cancelUniqueWork(PERIODIC)
            wm.cancelUniqueWork(NEXT)
        }
    }

    fun setEnabled(context: Context, on: Boolean) {
        BackgroundStore(context).enabled = on
        apply(context)
    }

    /** Measures the other backend next: right away after a download, otherwise at the next idle moment. */
    internal fun enqueueNext(context: Context, immediate: Boolean) {
        WorkManager.getInstance(context).enqueueUniqueWork(NEXT, ExistingWorkPolicy.REPLACE, onceRequest(immediate))
    }

    /** Uploads saved results once there is a connection. */
    fun enqueueSync(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            SYNC, ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<ResultSyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build(),
        )
    }

    /** Folder of anonymous payloads waiting to be uploaded. */
    internal fun pendingDir(context: Context) = File(context.filesDir, "benchmarks-pending").apply { mkdirs() }

    fun pendingPayloads(context: Context): List<File> =
        pendingDir(context).listFiles { f -> f.extension == "json" }?.sortedBy { it.name }.orEmpty()

    /** User said yes to sharing: remember it and upload what's waiting. */
    fun acceptSharing(context: Context) {
        SharingConsent(PrefsStore(context, "gemma_router_sharing")).isOptedIn = true
        BackgroundStore(context).consentAsked = true
        enqueueSync(context)
    }

    /** User said not now: don't ask again and forget the waiting results. */
    fun declineSharing(context: Context) {
        BackgroundStore(context).apply { consentAsked = true; pendingBestTokensPerSecond = 0.0; pendingModel = "" }
        pendingPayloads(context).forEach { it.delete() }
    }

    /** True when the one-time question should be shown. */
    fun shouldAskConsent(context: Context): Boolean {
        val store = BackgroundStore(context)
        return !store.consentAsked && store.pendingBestTokensPerSecond > 0 &&
            !SharingConsent(PrefsStore(context, "gemma_router_sharing")).isOptedIn &&
            pendingPayloads(context).isNotEmpty()
    }

    internal fun appVersion(context: Context): String = runCatching {
        "app-" + context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrDefault("app")

    internal fun log(msg: String) = Log.i(TAG, msg)
}

/** Measures one backend per run (a background job may only last about 10 minutes). */
class BackgroundBenchmarkWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val store = BackgroundStore(ctx)
        if (!store.enabled) return Result.success()
        if (EngineGuard.busy) { BackgroundBenchmarks.log("skip: a model is already loaded"); return Result.success() }
        if (tooWarm(ctx)) { BackgroundBenchmarks.log("skip: phone is warm"); return Result.success() }

        val target = pickModel(ctx, store) ?: return Result.success() // nothing downloaded: never download in the background
        val (model, round0) = target
        val profile = DeviceProfiler.read(ctx)
        var round = round0
        val backend = BackgroundPlan.next(round, profile.gpuLikelyUsable) ?: run { store.setRound(model.path, round); return Result.success() }

        // Counted before running, so a backend the system keeps cutting short is eventually skipped
        round = round.copy(attempts = round.attempts + 1)
        store.setRound(model.path, round)
        if (round.attempts > BackgroundPlan.MAX_ATTEMPTS) {
            store.setRound(model.path, round.finish(backend))
            return Result.success()
        }

        EngineGuard.benchmarkRunning.set(true)
        val results = try {
            BenchmarkRunner.forDevice(ctx).run(
                InferenceConfig(
                    modelPath = model.path,
                    backend = backend,
                    visionBackend = if (model.supportsImages) backend else null,
                    cacheDir = ctx.cacheDir.path,
                ),
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e // the phone is in use again: stop quietly, try at the next idle moment
        } catch (e: Exception) {
            BackgroundBenchmarks.log("failed on $backend: ${e.message}")
            store.setRound(model.path, round.finish(backend)) // e.g. GPU can't run this model: don't retry every day
            return Result.success()
        } finally {
            EngineGuard.benchmarkRunning.set(false)
        }

        // Numbers from a hot phone aren't typical: keep the round open and try again another time
        if (!results.all { it.isRepresentative }) return Result.success()

        save(ctx, results, backend)
        val after = round.finish(backend)
        store.setRound(model.path, after)
        queueForSharing(ctx, store, results, model.name)
        if (BackgroundPlan.next(after, profile.gpuLikelyUsable) != null) {
            BackgroundBenchmarks.enqueueNext(ctx, immediate = inputData.getBoolean(BackgroundBenchmarks.KEY_IMMEDIATE, false))
        } else if (model.path == store.priorityModelPath) {
            store.priorityModelPath = "" // the new model is fully measured
        }
        return Result.success()
    }

    /** The just-downloaded model if it still needs measuring, else the model the chat uses; with its round. */
    private fun pickModel(ctx: Context, store: BackgroundStore): Pair<com.ramesh.ondeviceai.data.ResolvedModel, RoundState>? {
        val gpu = DeviceProfiler.read(ctx).gpuLikelyUsable
        val now = System.currentTimeMillis()
        fun withRound(m: com.ramesh.ondeviceai.data.ResolvedModel): Pair<com.ramesh.ondeviceai.data.ResolvedModel, RoundState> {
            val fingerprint = "${m.path}|${BackgroundBenchmarks.appVersion(ctx)}|${Build.FINGERPRINT}"
            return m to BackgroundPlan.current(store.round(m.path), fingerprint, now)
        }
        val priority = store.priorityModelPath
        if (priority.isNotEmpty() && File(priority).isFile) {
            val spec = runCatching { com.ramesh.gemmarouter.models.ModelCatalog.loadDefault(ctx).models }.getOrDefault(emptyList())
                .firstOrNull { com.ramesh.gemmarouter.models.ModelDownloads.file(ctx, it).path == priority }
            val m = com.ramesh.ondeviceai.data.ResolvedModel(priority, spec?.supportsImages ?: false, spec?.displayName ?: File(priority).name)
            val r = withRound(m)
            if (BackgroundPlan.next(r.second, gpu) != null) return r
            store.priorityModelPath = ""
        }
        val inUse = ModelFiles.resolve(ctx)
        return if (File(inUse.path).isFile) withRound(inUse) else null
    }

    private fun tooWarm(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE

    private fun save(ctx: Context, results: List<BenchmarkResult>, backend: ComputeBackend) {
        val dir = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "benchmarks").apply { mkdirs() }
        File(dir, "bench-background-${backend.name.lowercase()}-${results.first().timestampMs}.json").writeText(BenchmarkJson.encode(results))
    }

    private fun queueForSharing(ctx: Context, store: BackgroundStore, results: List<BenchmarkResult>, modelName: String) {
        val consent = SharingConsent(PrefsStore(ctx, "gemma_router_sharing"))
        if (!consent.isOptedIn && store.consentAsked) return // the user said no
        val payload = ResultSharing.payload(results, BackgroundBenchmarks.appVersion(ctx) + "-background")
        File(BackgroundBenchmarks.pendingDir(ctx), "${results.first().timestampMs}.json").writeText(payload)
        if (consent.isOptedIn) {
            BackgroundBenchmarks.enqueueSync(ctx)
        } else {
            store.pendingBestTokensPerSecond = maxOf(store.pendingBestTokensPerSecond, results.maxOf { it.decodeTokensPerSecond })
            store.pendingModel = modelName
        }
    }
}

/** Uploads waiting payloads; retries with back-off when offline or Firebase is unreachable. */
class ResultSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!SharingConsent(PrefsStore(ctx, "gemma_router_sharing")).isOptedIn) return Result.success()
        val uploader = runCatching { FirestoreResultUploader.ifConfigured(ctx) }.getOrNull() ?: return Result.success()
        for (file in BackgroundBenchmarks.pendingPayloads(ctx)) {
            val ok = runCatching { uploader.upload(file.readText()) }.onFailure { BackgroundBenchmarks.log("upload failed: ${it.message}") }.isSuccess
            if (!ok) return if (runAttemptCount < 5) Result.retry() else Result.failure()
            file.delete()
        }
        BackgroundStore(ctx).apply { pendingBestTokensPerSecond = 0.0; pendingModel = "" }
        return Result.success()
    }
}
