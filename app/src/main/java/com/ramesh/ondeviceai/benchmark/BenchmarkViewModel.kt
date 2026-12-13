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
import com.ramesh.gemmarouter.device.DeviceProfiler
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
)

class BenchmarkViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(
        BenchmarkUiState(deviceSummary = runCatching { DeviceProfiler.read(application).summary() }.getOrDefault(""))
    )
    val uiState: StateFlow<BenchmarkUiState> = _uiState.asStateFlow()

    fun setBackend(backend: ComputeBackend) {
        if (!_uiState.value.isRunning) _uiState.update { it.copy(backend = backend) }
    }

    fun run() {
        if (_uiState.value.isRunning) return
        val app = getApplication<Application>()
        val backend = _uiState.value.backend
        _uiState.update { it.copy(isRunning = true, status = "Running on $backend…", results = emptyList(), savedFile = null) }

        viewModelScope.launch(Dispatchers.Default) {
            try {
                val model = ModelFiles.resolve(app)
                val config = InferenceConfig(
                    modelPath = model.path,
                    backend = backend,
                    visionBackend = if (model.supportsImages) backend else null, // same setup as the chat
                    cacheDir = app.cacheDir.path,
                )
                val results = BenchmarkRunner.forDevice(app).run(config)
                val file = save(results, backend)
                _uiState.update {
                    it.copy(isRunning = false, status = "Done.", results = results, savedFile = file.absolutePath)
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isRunning = false, status = "Failed: ${e.localizedMessage}") }
            }
        }
    }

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

/** e.g. "bench-pixel-9-gpu-1765584000000.json" */
internal fun benchmarkFileName(deviceModel: String, backend: ComputeBackend, timestampMs: Long): String {
    val slug = deviceModel.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "device" }
    return "bench-$slug-${backend.name.lowercase()}-$timestampMs.json"
}
