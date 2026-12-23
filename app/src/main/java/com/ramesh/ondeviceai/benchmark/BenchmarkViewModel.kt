package com.ramesh.ondeviceai.benchmark

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.InferenceConfig
import com.ramesh.gemmarouter.benchmark.BenchmarkJson
import com.ramesh.gemmarouter.benchmark.BenchmarkResult
import com.ramesh.gemmarouter.benchmark.BenchmarkRunner
import com.ramesh.gemmarouter.benchmark.ResultSharing
import com.ramesh.gemmarouter.benchmark.ResultUploader
import com.ramesh.gemmarouter.benchmark.SharingConsent
import com.ramesh.gemmarouter.benchmark.shouldAutoShare
import com.ramesh.gemmarouter.firebase.FirestoreResultUploader
import com.ramesh.gemmarouter.models.PrefsStore
import android.util.Log
import com.ramesh.gemmarouter.device.DeviceProfiler
import com.ramesh.ondeviceai.background.BackgroundBenchmarks
import com.ramesh.ondeviceai.background.EngineGuard
import com.ramesh.ondeviceai.data.ModelFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class BenchmarkUiState(
    val backend: ComputeBackend = ComputeBackend.GPU,
    val isRunning: Boolean = false,
    val status: String = "Runs 3 prompts: 1 warm-up and 3 measured runs each. Takes a few minutes.",
    val results: List<BenchmarkResult> = emptyList(),
    val savedFile: String? = null,
    val deviceSummary: String = "",
    /** e.g. "Google Pixel 8" */
    val deviceName: String = "",
    /** e.g. "Tensor G3 · 8 GB RAM · Android API 35" */
    val deviceDetails: String = "",
    /** e.g. "Mid tier · GPU usable" */
    val deviceAdvice: String = "",
    /** Model the benchmark will load, e.g. "Gemma 3 1B". */
    val modelLabel: String = "",
    /** Anonymous sharing is possible (Firebase is set up in this build). */
    val shareAvailable: Boolean = false,
    /** The user chose to share automatically after every run. */
    val alwaysShare: Boolean = false,
    val share: ShareStatus = ShareStatus.Idle,
    /** Benchmarks run by themselves when the phone is idle. On by default. */
    val backgroundEnabled: Boolean = true,
    /** Why a backend can't run this model on this phone (e.g. CPU needs too much memory); absent = OK. */
    val blocked: Map<ComputeBackend, String> = emptyMap(),
) {
    /** False when the phone throttled for heat during any run: numbers are lower than normal. */
    val representative: Boolean get() = results.all { it.isRepresentative }
}

/** Progress of the anonymous upload of the last run. */
enum class ShareStatus { Idle, Sending, Sent, Failed }

class BenchmarkViewModel(application: Application) : AndroidViewModel(application) {

    private val uploader: ResultUploader? = runCatching { FirestoreResultUploader.ifConfigured(application) }
        .onFailure { Log.w("BenchmarkViewModel", "Result sharing unavailable", it) }.getOrNull()
    private val consent = SharingConsent(PrefsStore(application, "gemma_router_sharing"))

    private val _uiState = MutableStateFlow(
        initialState(application).copy(
            shareAvailable = uploader != null,
            alwaysShare = consent.isOptedIn,
            backgroundEnabled = com.ramesh.ondeviceai.background.BackgroundStore(application).enabled,
        )
    )
    val uiState: StateFlow<BenchmarkUiState> = _uiState.asStateFlow()

    private var job: kotlinx.coroutines.Job? = null

    /** Stops a running benchmark. */
    fun stop() {
        job?.cancel()
        _uiState.update { it.copy(isRunning = false, status = "Stopped.") }
    }

    fun setBackend(backend: ComputeBackend) {
        if (!_uiState.value.isRunning && backend !in _uiState.value.blocked) _uiState.update { it.copy(backend = backend) }
    }

    /** Re-checks which backends can run the model (free memory changes); call when the screen shows. */
    fun refreshBackends() {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val blocked = blockedBackends(app)
            _uiState.update { s ->
                val usable = ComputeBackend.entries.filter { it !in blocked }
                s.copy(blocked = blocked, backend = if (s.backend in blocked && usable.isNotEmpty()) usable.first() else s.backend)
            }
        }
    }

    fun run() {
        if (_uiState.value.isRunning) return
        val app = getApplication<Application>()
        val backend = _uiState.value.backend
        _uiState.update { it.copy(isRunning = true, status = "Running on $backend…", results = emptyList(), savedFile = null) }

        job = viewModelScope.launch(Dispatchers.Default) {
            BackgroundBenchmarks.yieldToUser(app)
            val model = ModelFiles.resolve(app)
            // Checked again here: loading a model that doesn't fit makes Android kill the app
            com.ramesh.ondeviceai.data.BackendCheck.blockReason(app, model.path, backend)?.let { why ->
                _uiState.update { it.copy(isRunning = false, status = "Failed: $why") }
                return@launch
            }
            val guard = com.ramesh.ondeviceai.data.LoadGuard.forDevice(app)
            EngineGuard.benchmarkRunning.set(true)
            com.ramesh.ondeviceai.telemetry.Telemetry.modelContext(app, model.path, backend.name, "manual_benchmark")
            guard.begin(model.path, backend) // if the app dies during the run, the next start knows why
            try {
                val config = InferenceConfig(
                    modelPath = model.path,
                    backend = backend,
                    visionBackend = if (model.supportsImages) backend else null, // same setup as the chat
                    cacheDir = app.cacheDir.path,
                )
                val results = BenchmarkRunner.forDevice(app).run(config)
                com.ramesh.ondeviceai.data.BackendCheck.recordCpuMemory(app, model.path, results)
                com.ramesh.ondeviceai.telemetry.Telemetry.event(com.ramesh.ondeviceai.telemetry.Events.BENCHMARK_DONE, "model" to model.path, "backend" to backend.name, "trigger" to "manual", "decode_tps" to (results.maxOfOrNull { it.decodeTokensPerSecond } ?: 0.0))
                val file = save(results, backend)
                _uiState.update {
                    it.copy(isRunning = false, status = "Done.", results = results, savedFile = file.absolutePath, share = ShareStatus.Idle)
                }
                if (shouldAutoShare(consent.isOptedIn, uploader != null, results)) shareAnonymously()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isRunning = false, status = "Failed: ${e.localizedMessage}") }
            } finally {
                guard.end()
                EngineGuard.benchmarkRunning.set(false)
            }
        }
    }

    /** Exactly what [shareAnonymously] sends, pretty-printed for the "See what's shared" dialog. */
    fun sharePreview(): String = runCatching {
        org.json.JSONObject(ResultSharing.payload(_uiState.value.results, appVersion())).toString(2)
    }.getOrDefault("")

    /** Uploads the last run's anonymous payload (phone model, chip, Android, RAM in GB, month, speeds). */
    fun shareAnonymously() {
        val up = uploader ?: return
        val results = _uiState.value.results
        if (results.isEmpty() || _uiState.value.share == ShareStatus.Sending) return
        _uiState.update { it.copy(share = ShareStatus.Sending) }
        viewModelScope.launch(Dispatchers.IO) {
            val ok = runCatching { up.upload(ResultSharing.payload(results, appVersion())) }
                .onFailure { Log.w("BenchmarkViewModel", "Upload failed", it) }.isSuccess
            _uiState.update { it.copy(share = if (ok) ShareStatus.Sent else ShareStatus.Failed) }
        }
    }

    /** Turns background benchmarks on or off. */
    fun setBackground(on: Boolean) {
        BackgroundBenchmarks.setEnabled(getApplication(), on)
        _uiState.update { it.copy(backgroundEnabled = on) }
    }

    /** Standing consent: share automatically after every run. Off by default. */
    fun setAlwaysShare(on: Boolean) {
        consent.isOptedIn = on
        _uiState.update { it.copy(alwaysShare = on) }
        com.ramesh.ondeviceai.telemetry.Telemetry.event(com.ramesh.ondeviceai.telemetry.Events.SHARE_CHOICE, "choice" to if (on) "always" else "off")
        val app = getApplication<Application>()
        com.ramesh.ondeviceai.background.BackgroundStore(app).consentAsked = true
        if (on) BackgroundBenchmarks.enqueueSync(app) // send background results that were waiting
        if (on && _uiState.value.results.isNotEmpty() && _uiState.value.share == ShareStatus.Idle) shareAnonymously()
    }

    private fun appVersion(): String = runCatching {
        val app = getApplication<Application>()
        "app-" + app.packageManager.getPackageInfo(app.packageName, 0).versionName
    }.getOrDefault("app")

    /** JSON of the last run, for sharing. */
    fun json(): String = BenchmarkJson.encode(_uiState.value.results)

    fun shareIntent(): Intent =
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_SUBJECT, "On-device benchmark results")
                putExtra(Intent.EXTRA_TEXT, json())
            },
            "Share benchmark results",
        )

    /** Saves to the app's external files folder, so `adb pull` can fetch it without root. */
    private fun save(results: List<BenchmarkResult>, backend: ComputeBackend): File {
        val app = getApplication<Application>()
        val dir = File(app.getExternalFilesDir(null) ?: app.filesDir, "benchmarks").apply { mkdirs() }
        val first = results.first()
        val name = benchmarkFileName(first.device.model, backend, first.timestampMs)
        return File(dir, name).apply { writeText(BenchmarkJson.encode(results)) }
    }
}

private fun initialState(app: Application): BenchmarkUiState {
    val profile = runCatching { DeviceProfiler.read(app) }.getOrNull()
    val model = runCatching { ModelFiles.resolve(app) }.getOrNull()
    return BenchmarkUiState(
        deviceSummary = profile?.summary().orEmpty(),
        deviceName = profile?.let { "${it.info.manufacturer} ${it.info.model}" }.orEmpty(),
        deviceDetails = profile?.let { listOfNotNull(it.info.socModel, "${com.ramesh.gemmarouter.device.marketedRamGb(it.info.totalRamMb)} GB RAM", "Android API ${it.info.androidSdk}").joinToString(" · ") }.orEmpty(),
        deviceAdvice = profile?.let { "${it.tier.name.lowercase().replaceFirstChar(Char::uppercase)} tier · GPU ${if (it.gpuLikelyUsable) "usable" else "not usable"}" }.orEmpty(),
        modelLabel = model?.let { if (it.name == "model.litertlm") "Copied model" else it.name }.orEmpty(),
    )
}

/** e.g. "bench-pixel-9-gpu-1765584000000.json" */
internal fun benchmarkFileName(deviceModel: String, backend: ComputeBackend, timestampMs: Long): String {
    val slug = deviceModel.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "device" }
    return "bench-$slug-${backend.name.lowercase()}-$timestampMs.json"
}

/** Backends that can't run the model in use on this phone, with the reason. */
internal fun blockedBackends(app: Application): Map<ComputeBackend, String> {
    val model = runCatching { ModelFiles.resolve(app) }.getOrNull() ?: return emptyMap()
    return ComputeBackend.entries.mapNotNull { b -> com.ramesh.ondeviceai.data.BackendCheck.blockReason(app, model.path, b)?.let { b to it } }.toMap()
}

