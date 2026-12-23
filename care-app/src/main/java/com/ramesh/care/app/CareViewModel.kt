package com.ramesh.care.app

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ramesh.care.android.AudioRecorder
import com.ramesh.care.android.CareModels
import com.ramesh.care.android.SherpaSpeechEngine
import com.ramesh.care.android.SpeechDownloadState
import com.ramesh.care.android.SpeechModelDownloads
import com.ramesh.care.android.SpeechModelStore
import com.ramesh.care.android.SpeechSpeedStore
import com.ramesh.care.android.ble.BleScanner
import com.ramesh.care.android.ble.BleVitalsMonitor
import com.ramesh.care.android.ble.DeviceReading
import com.ramesh.care.android.ble.ScannedDevice
import com.ramesh.care.app.i18n.Localized
import com.ramesh.care.app.i18n.stringsFor
import com.ramesh.care.core.i18n.Language
import com.ramesh.care.core.ble.VitalsMerger
import com.ramesh.care.core.pipeline.DictationState
import com.ramesh.care.core.pipeline.VisitDictationPipeline
import com.ramesh.care.core.report.ExtractionResult
import com.ramesh.care.core.report.StructuredGenerator
import com.ramesh.care.core.report.ValueSource
import com.ramesh.care.core.report.VisitReport
import com.ramesh.care.core.report.VisitReportExtractor
import com.ramesh.care.core.report.VisitReportValidator
import com.ramesh.care.core.report.VitalSign
import com.ramesh.care.core.report.VitalSuggestions
import com.ramesh.care.core.speech.SpeechModelChoice
import com.ramesh.care.core.speech.SpeechModelSpec
import com.ramesh.care.core.speech.Transcript
import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.EngineState
import com.ramesh.gemmarouter.InferenceConfig
import com.ramesh.gemmarouter.LiteRtEngine
import com.ramesh.gemmarouter.loadWithCpuFallback
import com.ramesh.gemmarouter.models.ModelCatalog
import com.ramesh.gemmarouter.models.ModelDownloads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/** Where the app is. Kept as state instead of a navigation library: four screens, one flow. */
sealed interface Screen {
    object Today : Screen
    data class Recording(val visitId: String) : Screen
    data class Review(val visitId: String) : Screen
    object Settings : Screen
    object Devices : Screen
}

/** The report being checked, with everything the review screen needs. */
data class ReviewState(
    val visitId: String,
    val processing: Boolean = true,
    val transcript: Transcript? = null,
    val report: VisitReport = VisitReport(),
    val issues: List<com.ramesh.care.core.report.ValidationIssue> = emptyList(),
    val error: Localized? = null,
    val followUpsDone: Set<Int> = emptySet(),
) {
    val hasErrors: Boolean get() = issues.any { it.severity == com.ramesh.care.core.report.IssueSeverity.ERROR }
    val openWarnings: Int get() = issues.count { it.severity == com.ramesh.care.core.report.IssueSeverity.WARNING }
    fun issuesFor(field: String) = issues.filter { it.field == field }

    /** The value probably said instead of a flagged one ("37,2" for a reported 37,8), if clear. */
    fun suggestionFor(index: Int): VitalSign? {
        val v = report.vitals.getOrNull(index) ?: return null
        if (v.source != ValueSource.SPOKEN) return null
        return transcript?.let { VitalSuggestions.spokenAlternative(v, it.text) }
    }
}

class CareViewModel(app: Application) : AndroidViewModel(app) {

    private val context = app

    // ---- Visits and navigation --------------------------------------------------------------

    private val _visits = MutableStateFlow(DemoTour.visits())
    val visits: StateFlow<List<Visit>> = _visits.asStateFlow()

    private val _screen = MutableStateFlow<Screen>(Screen.Today)
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    private val _messages = MutableSharedFlow<Localized>(extraBufferCapacity = 4)

    /** Snackbar messages, worded when shown so they follow the language. */
    val messages: SharedFlow<Localized> = _messages.asSharedFlow()

    // ---- Language ---------------------------------------------------------------------------

    private val settings = app.getSharedPreferences("care_settings", android.content.Context.MODE_PRIVATE)
    private val _language = MutableStateFlow(Language.fromCode(settings.getString(KEY_LANGUAGE, null)))

    /** App and dictation language. English unless the nurse switched to German. */
    val language: StateFlow<Language> = _language.asStateFlow()

    fun setLanguage(language: Language) {
        if (language == _language.value) return
        _language.value = language
        settings.edit().putString(KEY_LANGUAGE, language.code).apply()
        _speechChoice.value = CareModels.chooseSpeechModel(context, language.code)
    }

    fun open(screen: Screen) {
        _screen.value = screen
    }

    fun back() {
        when (val s = _screen.value) {
            is Screen.Recording -> cancelDictation()
            is Screen.Review -> { _review.value = null; ble.stop(); _screen.value = Screen.Today }
            Screen.Devices -> { stopScan(); _screen.value = if (activeVisitId != null) Screen.Recording(activeVisitId!!) else Screen.Settings }
            Screen.Settings -> _screen.value = Screen.Today
            Screen.Today -> Unit
        }
    }

    fun visit(id: String): Visit? = _visits.value.firstOrNull { it.id == id }

    // ---- Models -----------------------------------------------------------------------------

    private val speechStore = SpeechModelStore(app)
    val speechModels: List<SpeechModelSpec> = CareModels.speechCatalog(app).models

    private val _speechChoice = MutableStateFlow(CareModels.chooseSpeechModel(app, _language.value.code))
    val speechChoice: StateFlow<SpeechModelChoice> = _speechChoice.asStateFlow()

    private val _installedSpeech = MutableStateFlow(installedSpeechIds())
    val installedSpeech: StateFlow<Set<String>> = _installedSpeech.asStateFlow()

    private val _reportModel = MutableStateFlow(findReportModel())

    /** The Gemma file used for reports, or null if none is on the phone. */
    val reportModel: StateFlow<File?> = _reportModel.asStateFlow()

    val totalRamGb: Double = CareModels.totalRamGb(app)

    private val speech = SherpaSpeechEngine()
    val speechState = speech.state
    private val llm = LiteRtEngine()
    val llmState: StateFlow<EngineState> = llm.state
    private val modelMutex = Mutex()

    fun speechDownload(id: String): Flow<SpeechDownloadState> =
        SpeechModelDownloads.observe(context, id).catch { emit(SpeechDownloadState.NotStarted) }

    fun downloadSpeech(id: String, wifiOnly: Boolean = true) = SpeechModelDownloads.enqueue(context, id, wifiOnly)

    fun deleteSpeech(spec: SpeechModelSpec) {
        speech.close()
        speechStore.delete(spec)
        refreshModels()
    }

    fun refreshModels() {
        _installedSpeech.value = installedSpeechIds()
        _speechChoice.value = CareModels.chooseSpeechModel(context, _language.value.code)
        _reportModel.value = findReportModel()
    }

    private fun installedSpeechIds() = speechModels.filter { speechStore.isInstalled(it) }.map { it.id }.toSet()

    /**
     * The report model: one downloaded in the Gemma Router library (E2B preferred, it is the
     * lightest model that follows the schema well), else one copied to `files/llm/model.litertlm`.
     */
    private fun findReportModel(): File? {
        val fromCatalog = runCatching {
            val catalog = ModelCatalog.loadDefault(context)
            listOf("gemma-4-e2b-it", "gemma-4-e4b-it", "gemma-3n-e2b-it-int4")
                .mapNotNull { catalog.byId(it) }
                .firstOrNull { ModelDownloads.isDownloaded(context, it) }
                ?.let { ModelDownloads.file(context, it) }
        }.getOrNull()
        return fromCatalog ?: File(context.filesDir, "llm/model.litertlm").takeIf { it.isFile }
    }

    /** Loads the speech model (best installed fit) and the report model if they are on the phone. */
    private suspend fun ensureModels() = modelMutex.withLock {
        val installed = speechChoice.value.model?.let { speechStore.installed(it) }
            ?: speechModels.firstNotNullOfOrNull { speechStore.installed(it) }
        if (installed != null) speech.load(installed)
        val model = _reportModel.value
        if (model != null && llm.state.value != EngineState.Ready) {
            llm.loadWithCpuFallback(InferenceConfig(modelPath = model.path, backend = ComputeBackend.GPU, maxTokens = 4096, cacheDir = context.cacheDir.path))
        }
    }

    // ---- Dictation --------------------------------------------------------------------------

    val recorder = AudioRecorder(app)

    private val generator = StructuredGenerator { request ->
        if (llm.state.value != EngineState.Ready) throw IllegalStateException(NO_REPORT_MODEL)
        llm.generateStructured(request.prompt, request.jsonSchema, request.maxOutputTokens)
    }
    private val pipeline = VisitDictationPipeline(speech, VisitReportExtractor(generator))
    val dictation: StateFlow<DictationState> = pipeline.state
    private val validator = VisitReportValidator()

    private var activeVisitId: String? = null
    private var recordJob: Job? = null
    private var modelsJob: Job? = null

    private val _review = MutableStateFlow<ReviewState?>(null)
    val review: StateFlow<ReviewState?> = _review.asStateFlow()

    /** Starts recording for [visitId]. Models load while the nurse speaks. */
    fun startDictation(visitId: String) {
        activeVisitId = visitId
        visitReadings.clear()
        _review.value = null
        ble.start()
        _screen.value = Screen.Recording(visitId)
        modelsJob = viewModelScope.launch(Dispatchers.Default) { ensureModels() }
        recordJob = viewModelScope.launch {
            val audio = try {
                recorder.record()
            } catch (e: SecurityException) {
                _messages.tryEmit { it.micPermissionMissing }; _screen.value = Screen.Today; return@launch
            } catch (e: IllegalStateException) {
                _messages.tryEmit { it.micUnavailable }; _screen.value = Screen.Today; return@launch
            }
            process(visitId, audio)
        }
    }

    /** "Fertig": ends the recording and opens the review while the report is made. */
    fun finishDictation() {
        val id = activeVisitId ?: return
        _review.value = ReviewState(visitId = id)
        _screen.value = Screen.Review(id)
        recorder.stop()
    }

    fun cancelDictation() {
        recordJob?.cancel()
        recordJob = null
        activeVisitId = null
        ble.stop()
        _screen.value = Screen.Today
    }

    private suspend fun process(visitId: String, audio: com.ramesh.care.core.speech.PcmAudio) {
        _review.value = _review.value ?: ReviewState(visitId = visitId)
        modelsJob?.join()
        if (speech.state.value !is com.ramesh.care.core.speech.SpeechEngineState.Ready) {
            val detail = (speech.state.value as? com.ramesh.care.core.speech.SpeechEngineState.Error)?.message
            val error: Localized = if (detail != null) { s -> s.speechModelProblem(detail) } else { s -> s.noSpeechModel }
            _review.value = ReviewState(visitId, processing = false, error = error, report = withDeviceValues(VisitReport()))
            return
        }
        when (val result = pipeline.process(audio, _language.value)) {
            is DictationState.Done -> {
                SpeechSpeedStore(context).record(result.transcript)
                val extraction = result.extraction
                val report = when (extraction) {
                    is ExtractionResult.Success -> extraction.validated.report
                    is ExtractionResult.Failure -> VisitReport()
                }
                val error = (extraction as? ExtractionResult.Failure)?.let(::failureText)
                setReview(ReviewState(visitId, processing = false, transcript = result.transcript, error = error), withDeviceValues(report))
            }
            is DictationState.Failed -> _review.value = ReviewState(visitId, processing = false, error = { s -> result.text(s.language) }, report = withDeviceValues(VisitReport()))
            else -> Unit
        }
    }

    // ---- Review edits -----------------------------------------------------------------------

    private fun setReview(base: ReviewState, report: VisitReport) {
        val v = validator.validate(report, base.transcript?.text.orEmpty())
        _review.value = base.copy(report = v.report, issues = v.issues)
    }

    private fun edit(change: (ReviewState) -> VisitReport) {
        val r = _review.value ?: return
        setReview(r, change(r))
    }

    fun updateVital(index: Int, value: Double, secondary: Double?) = edit { r ->
        r.report.copy(vitals = r.report.vitals.mapIndexed { i, v -> if (i == index) v.copy(value = value, secondaryValue = secondary, source = ValueSource.MANUAL) else v })
    }

    fun applySuggestion(index: Int) {
        val s = _review.value?.suggestionFor(index) ?: return
        edit { r -> r.report.copy(vitals = r.report.vitals.mapIndexed { i, v -> if (i == index) s else v }) }
    }

    /** "Keep" a flagged value: the nurse confirms it, so it counts as typed by her. */
    fun confirmVital(index: Int) = edit { r ->
        r.report.copy(vitals = r.report.vitals.mapIndexed { i, v -> if (i == index) v.copy(source = ValueSource.MANUAL) else v })
    }

    fun removeVital(index: Int) = edit { r -> r.report.copy(vitals = r.report.vitals.filterIndexed { i, _ -> i != index }) }

    fun addVital(v: VitalSign) = edit { r -> r.report.copy(vitals = r.report.vitals + v.copy(source = ValueSource.MANUAL)) }

    fun toggleFollowUp(index: Int) {
        _review.update { r -> r?.copy(followUpsDone = if (index in r.followUpsDone) r.followUpsDone - index else r.followUpsDone + index) }
    }

    /** Runs extraction again on a transcript the nurse corrected by hand. */
    fun correctTranscript(text: String) {
        val r = _review.value ?: return
        val t = r.transcript ?: return
        if (text.isBlank() || text == t.text) return
        _review.value = r.copy(processing = true)
        viewModelScope.launch {
            val corrected = t.copy(text = text.trim())
            when (val result = pipeline.reextract(corrected, _language.value)) {
                is DictationState.Done -> {
                    val extraction = result.extraction
                    val report = (extraction as? ExtractionResult.Success)?.validated?.report ?: r.report
                    setReview(r.copy(processing = false, transcript = corrected, error = (extraction as? ExtractionResult.Failure)?.let(::failureText)), withDeviceValues(report))
                }
                else -> _review.value = r.copy(processing = false)
            }
        }
    }

    /**
     * Confirms the report. Phase 1 keeps reports in memory for the session; offline storage and
     * export follow in Phase 2.
     */
    fun saveReport() {
        val r = _review.value ?: return
        if (r.processing) return
        if (r.hasErrors) {
            _messages.tryEmit { it.fixRedFirst }
            return
        }
        _visits.update { list -> list.map { if (it.id == r.visitId) it.copy(status = VisitStatus.DOCUMENTED, report = r.report) else it } }
        val saved = visit(r.visitId)
        _messages.tryEmit { s -> s.reportSavedFor(saved?.patient(s) ?: "") }
        _review.value = null
        activeVisitId = null
        ble.stop()
        _screen.value = Screen.Today
    }

    // ---- Bluetooth devices ------------------------------------------------------------------

    val ble = BleVitalsMonitor(app)
    private val scanner = BleScanner(app)
    private val visitReadings = mutableListOf<DeviceReading>()

    private val _scanned = MutableStateFlow<List<ScannedDevice>>(emptyList())
    val scanned: StateFlow<List<ScannedDevice>> = _scanned.asStateFlow()
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()
    private var scanJob: Job? = null

    init {
        viewModelScope.launch {
            ble.readings.collect { reading ->
                if (activeVisitId == null) return@collect
                synchronized(visitReadings) { visitReadings += reading }
                val r = _review.value
                if (r != null && !r.processing) setReview(r, withDeviceValues(r.report))
            }
        }
    }

    private fun withDeviceValues(report: VisitReport): VisitReport =
        report.copy(vitals = VitalsMerger.merge(report.vitals, synchronized(visitReadings) { visitReadings.flatMap { it.vitals } }))

    fun startScan() {
        if (scanJob?.isActive == true) return
        _scanned.value = emptyList()
        _scanning.value = true
        scanJob = viewModelScope.launch {
            try {
                scanner.scan().collect { d ->
                    if (ble.devices.value.any { it.device.address == d.address }) return@collect
                    _scanned.update { list -> (list.filterNot { it.address == d.address } + d).sortedByDescending { it.rssi } }
                }
            } catch (e: IllegalStateException) {
                _messages.tryEmit { it.bluetoothSearchFailed }
            } finally {
                _scanning.value = false
            }
        }
        // Scanning drains the battery: stop by itself after 30 s
        viewModelScope.launch { kotlinx.coroutines.delay(30_000); stopScan() }
    }

    fun stopScan() {
        scanJob?.cancel()
        _scanning.value = false
    }

    fun pair(device: ScannedDevice) {
        try {
            ble.pair(device)
            _scanned.update { list -> list.filterNot { it.address == device.address } }
        } catch (e: IllegalStateException) {
            _messages.tryEmit { it.pairingFailed }
        }
    }

    fun forget(address: String) = ble.forget(address)

    /** A failed extraction in words; "no report model" gets its own, clearer text. */
    private fun failureText(f: ExtractionResult.Failure): Localized =
        if (f.detail == NO_REPORT_MODEL) { s -> s.noReportModelLoaded } else { s -> f.text(s.language) }

    override fun onCleared() {
        ble.stop()
        speech.close()
        llm.close()
        Log.d("CareViewModel", "cleared")
    }

    private companion object {
        const val KEY_LANGUAGE = "language"
        const val NO_REPORT_MODEL = "no-report-model"
    }
}
