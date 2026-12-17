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

    /** Last background run, for the status card: when, what, and the error if it failed. */
    val lastRunMs: Long get() = store.get("last_run_ms")?.toLongOrNull() ?: 0
    val lastRunSummary: String get() = store.get("last_run").orEmpty()
    val lastRunError: String? get() = store.get("last_run_error")

    fun recordRun(atMs: Long, summary: String, error: String?) {
        store.put("last_run_ms", atMs.toString())
        store.put("last_run", summary)
        store.put("last_run_error", error)
    }

    /** Last decision of the background job, e.g. "Waiting: the chat is using the model". */
    val lastCheckMs: Long get() = store.get("last_check_ms")?.toLongOrNull() ?: 0
    val lastCheck: String get() = store.get("last_check").orEmpty()

    fun recordCheck(atMs: Long, what: String) {
        store.put("last_check_ms", atMs.toString())
        store.put("last_check", what)
    }

    /** Last upload to Firebase: when it worked, or why it failed. */
    val lastSyncMs: Long get() = store.get("last_sync_ms")?.toLongOrNull() ?: 0
    val lastSyncError: String? get() = store.get("last_sync_error")

    fun recordSync(atMs: Long, error: String?) {
        if (error == null) store.put("last_sync_ms", atMs.toString())
        store.put("last_sync_error", error)
    }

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
 * Background benchmarks: measure each downloaded model once (again after an app or Android update,
 * or after 30 days), CPU then GPU, while our chat isn't using a model, the battery isn't low and the
 * phone isn't hot. The app may be closed. They never change the user's model and never download
 * anything. Results are shared only with the user's consent.
 */
object BackgroundBenchmarks {
    private const val PERIODIC = "background-benchmark"
    private const val NEXT = "background-benchmark-next"
    private const val SYNC = "background-benchmark-sync"
    private const val TAG = "BackgroundBenchmarks"
    /** One-time runs, stopped (and re-queued) when the user opens the chat. */
    private const val ONCE_TAG = "background-benchmark-once"
    /** How long to wait before trying again while the chat uses the model, or the phone is warm. */
    private const val RETRY_MINUTES = 15L

    private fun constraints() = Constraints.Builder()
        .setRequiresBatteryNotLow(true)
        .setRequiresStorageNotLow(true)
        .build()

    private fun onceRequest() = OneTimeWorkRequestBuilder<BackgroundBenchmarkWorker>()
        .setConstraints(constraints())
        .setBackoffCriteria(BackoffPolicy.LINEAR, RETRY_MINUTES, TimeUnit.MINUTES)
        .addTag(ONCE_TAG)
        .build()

    /** Work to chain after [spec]'s download: measure the new model as soon as it's on the phone. Null when turned off. */
    fun afterDownload(context: Context, spec: com.ramesh.gemmarouter.models.ModelSpec): androidx.work.OneTimeWorkRequest? {
        val store = BackgroundStore(context)
        if (!store.enabled) return null
        store.priorityModelPath = com.ramesh.gemmarouter.models.ModelDownloads.file(context, spec).path
        return onceRequest()
    }

    /**
     * The user wants the model (chat or a manual benchmark): stop a running background benchmark,
     * wait for its model to be freed, and queue it again. The new run waits while the chat holds
     * the model and tries again every [RETRY_MINUTES] minutes.
     */
    suspend fun yieldToUser(context: Context) {
        val wm = WorkManager.getInstance(context)
        val wasRunning = EngineGuard.benchmarkRunning.get()
        wm.cancelAllWorkByTag(ONCE_TAG)
        kotlinx.coroutines.withTimeoutOrNull(10_000) {
            while (EngineGuard.benchmarkRunning.get()) kotlinx.coroutines.delay(100)
        }
        if (wasRunning || BackgroundStore(context).priorityModelPath.isNotEmpty()) enqueueNext(context)
    }

    /** Call at start-up and when the setting changes. */
    fun apply(context: Context) {
        val wm = WorkManager.getInstance(context)
        if (BackgroundStore(context).enabled) {
            // Daily check: cheap when nothing changed, measures again after an app or Android update
            wm.enqueueUniquePeriodicWork(
                PERIODIC, ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<BackgroundBenchmarkWorker>(1, TimeUnit.DAYS)
                    .setConstraints(constraints())
                    .setBackoffCriteria(BackoffPolicy.LINEAR, RETRY_MINUTES, TimeUnit.MINUTES)
                    .build(),
            )
            // And one check now, so an update is measured soon (KEEP: don't reset one already waiting)
            wm.enqueueUniqueWork(NEXT, ExistingWorkPolicy.KEEP, onceRequest())
        } else {
            wm.cancelUniqueWork(PERIODIC)
            wm.cancelUniqueWork(NEXT)
            wm.cancelAllWorkByTag(ONCE_TAG)
        }
    }

    fun setEnabled(context: Context, on: Boolean) {
        BackgroundStore(context).enabled = on
        apply(context)
    }

    /** "Run now": measure the model in use again from scratch (CPU and GPU), as soon as possible. */
    fun runNow(context: Context) {
        val store = BackgroundStore(context)
        val path = ModelFiles.resolve(context).path
        store.setRound(path, RoundState(null, 0, emptySet(), 0))
        store.recordCheck(System.currentTimeMillis(), "Queued: starts right away unless the chat is using the model.")
        enqueueNext(context)
    }

    /** Queues a background benchmark as soon as possible, e.g. the other backend. */
    fun enqueueNext(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(NEXT, ExistingWorkPolicy.REPLACE, onceRequest())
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
        com.ramesh.ondeviceai.telemetry.Telemetry.event(com.ramesh.ondeviceai.telemetry.Events.SHARE_CHOICE, "choice" to "yes")
        SharingConsent(PrefsStore(context, "gemma_router_sharing")).isOptedIn = true
        BackgroundStore(context).consentAsked = true
        enqueueSync(context)
    }

    /** User said not now: don't ask again and forget the waiting results. */
    fun declineSharing(context: Context) {
        com.ramesh.ondeviceai.telemetry.Telemetry.event(com.ramesh.ondeviceai.telemetry.Events.SHARE_CHOICE, "choice" to "not_now")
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
        // Waiting is not failing: try again in a while, without counting an attempt
        val now = System.currentTimeMillis()
        fun check(what: String) { BackgroundBenchmarks.log(what); store.recordCheck(now, what) }
        if (EngineGuard.busy) { check("Waiting: the chat is using the model. Leave the chat and it starts."); return Result.retry() }
        if (tooWarm(ctx)) { check("Waiting: the phone is warm."); return Result.retry() }

        val target = pickModel(ctx, store) ?: run { check("Nothing to measure: no model downloaded."); return Result.success() }
        val (model, round0) = target
        val profile = DeviceProfiler.read(ctx)
        var round = round0
        val backend = BackgroundPlan.next(round, profile.gpuLikelyUsable) ?: run {
            store.setRound(model.path, round)
            check("Nothing to do: ${model.name} is already measured. Tap Run now to measure again.")
            return Result.success()
        }

        // Counted before running, so a backend that keeps failing (or keeps being cut short) is given up on
        round = round.copy(attempts = round.attempts + 1)
        store.setRound(model.path, round)
        if (round.attempts > BackgroundPlan.MAX_ATTEMPTS) {
            store.setRound(model.path, round.finish(backend))
            return next(ctx, store, model.path, profile.gpuLikelyUsable)
        }

        // Skip a backend that can't run this model here (too big for memory on CPU, or it crashed the app before)
        com.ramesh.ondeviceai.data.BackendCheck.blockReason(ctx, model.path, backend)?.let { why ->
            store.setRound(model.path, round.finish(backend))
            store.recordRun(now, "${model.name} · $backend", error = "Skipped: $why")
            check("Skipped $backend for ${model.name}: $why")
            return next(ctx, store, model.path, profile.gpuLikelyUsable)
        }

        check("Measuring ${model.name} on $backend… (a few minutes)")
        val guard = com.ramesh.ondeviceai.data.LoadGuard.forDevice(ctx)
        guard.recordCrashIfAny()
        com.ramesh.ondeviceai.telemetry.Telemetry.modelContext(ctx, model.path, backend.name, "background_benchmark")
        guard.begin(model.path, backend)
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
            throw e // the user opened the chat: yieldToUser queues this again
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            BackgroundBenchmarks.log("failed on $backend: $msg")
            store.recordRun(System.currentTimeMillis(), "${model.name} · $backend", error = msg)
            return if (round.attempts >= BackgroundPlan.MAX_ATTEMPTS) {
                store.setRound(model.path, round.finish(backend)) // e.g. GPU can't run this model: stop trying
                next(ctx, store, model.path, profile.gpuLikelyUsable)
            } else {
                Result.retry()
            }
        } finally {
            guard.end()
            EngineGuard.benchmarkRunning.set(false)
        }
        com.ramesh.ondeviceai.data.BackendCheck.recordCpuMemory(ctx, model.path, results)
        com.ramesh.ondeviceai.telemetry.Telemetry.event(com.ramesh.ondeviceai.telemetry.Events.BENCHMARK_DONE, "model" to model.path, "backend" to backend.name, "trigger" to "background", "decode_tps" to (results.maxOfOrNull { it.decodeTokensPerSecond } ?: 0.0))

        // Numbers from a hot phone aren't typical: try again later
        if (!results.all { it.isRepresentative }) {
            store.recordRun(System.currentTimeMillis(), "${model.name} · $backend", error = "Phone got too warm; will try again later")
            return Result.retry()
        }

        save(ctx, results, backend)
        store.setRound(model.path, round.finish(backend))
        val best = results.maxOf { it.decodeTokensPerSecond }
        store.recordRun(System.currentTimeMillis(), "${model.name} · $backend · about ${BackgroundPlan.wordsPerSecond(best)} words a second", error = null)
        queueForSharing(ctx, store, results, model.name)
        return next(ctx, store, model.path, profile.gpuLikelyUsable)
    }

    /** Queues the other backend if this model still needs it; clears the "new model" mark when done. */
    private fun next(ctx: Context, store: BackgroundStore, path: String, gpu: Boolean): Result {
        if (BackgroundPlan.next(store.round(path), gpu) != null) BackgroundBenchmarks.enqueueNext(ctx)
        else if (path == store.priorityModelPath) store.priorityModelPath = ""
        return Result.success()
    }

    /** The just-downloaded model if it still needs measuring, else the model the chat uses; with its round. */
    private fun pickModel(ctx: Context, store: BackgroundStore): Pair<com.ramesh.ondeviceai.data.ResolvedModel, RoundState>? {
        val gpu = DeviceProfiler.read(ctx).gpuLikelyUsable
        val now = System.currentTimeMillis()
        fun withRound(m: com.ramesh.ondeviceai.data.ResolvedModel): Pair<com.ramesh.ondeviceai.data.ResolvedModel, RoundState> {
            val fingerprint = "${m.path}|${com.ramesh.ondeviceai.data.buildId(ctx)}|${Build.FINGERPRINT}"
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
        val store = BackgroundStore(ctx)
        if (!SharingConsent(PrefsStore(ctx, "gemma_router_sharing")).isOptedIn) return Result.success()
        val uploader = runCatching { FirestoreResultUploader.ifConfigured(ctx) }.getOrNull()
            ?: run { store.recordSync(System.currentTimeMillis(), "Sharing isn't set up in this build"); return Result.success() }
        for (file in BackgroundBenchmarks.pendingPayloads(ctx)) {
            val failure = runCatching { uploader.upload(file.readText()) }.exceptionOrNull()
            if (failure != null) {
                BackgroundBenchmarks.log("upload failed: ${failure.message}")
                store.recordSync(System.currentTimeMillis(), (failure.message ?: "Upload failed") + if (runAttemptCount < 5) "; will retry" else "")
                return if (runAttemptCount < 5) Result.retry() else Result.failure()
            }
            file.delete() // only after Firebase confirmed it
        }
        store.recordSync(System.currentTimeMillis(), null)
        store.apply { pendingBestTokensPerSecond = 0.0; pendingModel = "" }
        return Result.success()
    }
}

/** What the Benchmark screen's status card shows. */
data class BackgroundStatus(val lines: List<Triple<String, String, Boolean>>, val canShare: Boolean)

fun backgroundStatus(context: Context): BackgroundStatus {
    val store = BackgroundStore(context)
    val shared = SharingConsent(PrefsStore(context, "gemma_router_sharing")).isOptedIn
    return statusLines(
        lastRunMs = store.lastRunMs, lastRun = store.lastRunSummary, lastRunError = store.lastRunError,
        pending = BackgroundBenchmarks.pendingPayloads(context).size, shared = shared,
        lastSyncMs = store.lastSyncMs, lastSyncError = store.lastSyncError, nowMs = System.currentTimeMillis(),
        lastCheckMs = store.lastCheckMs, lastCheck = store.lastCheck,
    )
}

/** Pure, unit-tested: the status card's rows. */
internal fun statusLines(
    lastRunMs: Long, lastRun: String, lastRunError: String?,
    pending: Int, shared: Boolean,
    lastSyncMs: Long, lastSyncError: String?, nowMs: Long,
    lastCheckMs: Long = 0, lastCheck: String = "",
): BackgroundStatus {
    val rows = mutableListOf<Triple<String, String, Boolean>>()
    if (lastCheckMs > 0 && lastCheck.isNotEmpty()) rows += Triple("Now", "$lastCheck (${whenText(lastCheckMs, nowMs)})", false)
    rows += if (lastRunMs == 0L) Triple("Last run", "Not yet. Starts after a model download or with “Run now”.", false)
    else if (lastRunError != null) Triple("Last run", "${whenText(lastRunMs, nowMs)} · $lastRun · $lastRunError", true)
    else Triple("Last run", "${whenText(lastRunMs, nowMs)} · $lastRun", false)
    rows += Triple(
        "Sharing",
        when {
            !shared && pending > 0 -> "$pending result${if (pending == 1) "" else "s"} waiting. Nothing is sent until you tap Share."
            !shared -> "Off. Results stay on this phone."
            pending > 0 -> "$pending result${if (pending == 1) "" else "s"} waiting for the internet"
            else -> "On. New results are sent automatically."
        },
        false,
    )
    if (lastSyncError != null) rows += Triple("Last upload", lastSyncError, true)
    else if (lastSyncMs > 0) rows += Triple("Last upload", "Sent to Firebase ${whenText(lastSyncMs, nowMs)}", false)
    return BackgroundStatus(rows, canShare = !shared && pending > 0)
}

/** "just now", "12 min ago", "3 h ago", "2 days ago" */
internal fun whenText(atMs: Long, nowMs: Long): String {
    val min = (nowMs - atMs) / 60_000
    return when {
        min < 1 -> "just now"
        min < 60 -> "$min min ago"
        min < 24 * 60 -> "${min / 60} h ago"
        else -> "${min / (24 * 60)} days ago"
    }
}
