package com.ramesh.gemmarouter.router

import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.InferenceConfig
import com.ramesh.gemmarouter.benchmark.BenchmarkPrompts
import com.ramesh.gemmarouter.benchmark.BenchmarkResult
import com.ramesh.gemmarouter.benchmark.BenchmarkRunner
import com.ramesh.gemmarouter.device.DeviceProfile
import com.ramesh.gemmarouter.device.marketedRamGb
import com.ramesh.gemmarouter.models.ModelCatalog
import com.ramesh.gemmarouter.models.ModelSpec

/**
 * What "good enough" means for the app.
 *
 * @property minDecodeTokensPerSecond Slower answers feel broken; ~8 tok/s is about reading speed.
 * @property maxTimeToFirstTokenMs Longest acceptable wait before text appears.
 * @property ramHeadroomMb Free RAM to keep on top of the model file, for the app and the OS.
 * @property requireImages Only consider models that accept images.
 * @property allowGpu Set false to force CPU (e.g. a phone known to have GPU driver bugs).
 */
data class SelectionLimits(
    val minDecodeTokensPerSecond: Double = 8.0,
    val maxTimeToFirstTokenMs: Double = 2_000.0,
    val ramHeadroomMb: Long = 1_024,
    val requireImages: Boolean = false,
    val allowGpu: Boolean = true,
)

/** A model with the hardware to run it on. */
data class Candidate(val spec: ModelSpec, val backend: ComputeBackend) {
    override fun toString() = "${spec.id}/$backend"
}

/** The catalog sorted for one phone; see [ModelSelector.groupForDevice]. */
data class ModelGroups(
    val ramGb: Int,
    val recommended: ModelSpec?,
    val alsoRuns: List<ModelSpec>,
    val tooBig: List<Pair<ModelSpec, String>>,
)

/** Speed measured by a quick probe run. */
data class ProbeResult(val decodeTokensPerSecond: Double, val timeToFirstTokenMs: Double)

/** The outcome, with a line per candidate saying why it was or wasn't chosen. */
data class Selection(val choice: Candidate?, val probe: ProbeResult?, val reasons: List<String>) {
    val isOnDevicePossible: Boolean get() = choice != null
}

/**
 * Picks the largest model and the fastest backend that run well on this phone.
 *
 * 1. [candidates]: models whose RAM needs fit the phone, largest first, GPU before CPU.
 * 2. [select]: probes downloaded candidates in that order and takes the first that meets
 *    [SelectionLimits]. If none does, it falls back to the fastest one that runs at all.
 */
object ModelSelector {

    /** Candidates that fit this phone, best first. No model is run. */
    fun candidates(profile: DeviceProfile, catalog: ModelCatalog, limits: SelectionLimits = SelectionLimits()): List<Candidate> =
        catalog.models
            .filter { fits(it, profile, limits) == null }
            .sortedByDescending { it.sizeBytes }
            .flatMap { spec -> backendsFor(profile, limits).map { Candidate(spec, it) } }

    /**
     * Sorts the catalog for the Models screen by total RAM only (free RAM changes from minute to
     * minute, so it would make the list jump): the best model that fits, the other models that
     * fit, and the ones too big for this phone with the reason.
     */
    fun groupForDevice(catalog: ModelCatalog, totalRamMb: Long): ModelGroups {
        val ramGb = marketedRamGb(totalRamMb)
        val (fit, tooBig) = catalog.models.partition { ramGb >= it.minRamGb }
        val best = fit.sortedByDescending { it.sizeBytes }
        return ModelGroups(
            ramGb = ramGb,
            recommended = best.firstOrNull(),
            alsoRuns = best.drop(1),
            tooBig = tooBig.sortedBy { it.minRamGb }.map { it to "Needs ${it.minRamGb} GB RAM, this phone has $ramGb GB" },
        )
    }

    /** The model to suggest downloading: the largest that fits, or null if none does. */
    fun recommendDownload(profile: DeviceProfile, catalog: ModelCatalog, limits: SelectionLimits = SelectionLimits()): ModelSpec? =
        candidates(profile, catalog, limits).firstOrNull()?.spec

    /** Null if [spec] can run here, else the reason it can't. */
    fun fits(spec: ModelSpec, profile: DeviceProfile, limits: SelectionLimits): String? {
        val totalMb = profile.info.totalRamMb
        return when {
            limits.requireImages && !spec.supportsImages -> "${spec.id}: no image support"
            marketedRamGb(totalMb) < spec.minRamGb -> "${spec.id}: needs ${spec.minRamGb} GB RAM, phone has ${marketedRamGb(totalMb)} GB"
            profile.availableRamMb < spec.sizeMb + limits.ramHeadroomMb ->
                "${spec.id}: needs ${spec.sizeMb + limits.ramHeadroomMb} MB free RAM, only ${profile.availableRamMb} MB free"
            else -> null
        }
    }

    fun backendsFor(profile: DeviceProfile, limits: SelectionLimits): List<ComputeBackend> =
        if (limits.allowGpu && profile.gpuLikelyUsable) listOf(ComputeBackend.GPU, ComputeBackend.CPU) else listOf(ComputeBackend.CPU)

    /**
     * @param isDownloaded Whether a model's file is on the phone.
     * @param probe Runs a short prompt with a candidate; null when it fails to load or run.
     */
    suspend fun select(
        profile: DeviceProfile,
        catalog: ModelCatalog,
        limits: SelectionLimits = SelectionLimits(),
        isDownloaded: (ModelSpec) -> Boolean,
        probe: suspend (Candidate) -> ProbeResult?,
    ): Selection {
        val reasons = mutableListOf<String>()
        catalog.models.forEach { spec -> fits(spec, profile, limits)?.let { reasons += "skip $it" } }

        val runnable = mutableListOf<Pair<Candidate, ProbeResult>>()
        for (candidate in candidates(profile, catalog, limits)) {
            if (!isDownloaded(candidate.spec)) {
                reasons += "skip $candidate: not downloaded"
                continue
            }
            val result = probe(candidate)
            if (result == null) {
                reasons += "skip $candidate: failed to load or run"
                continue
            }
            val tooSlow = result.decodeTokensPerSecond < limits.minDecodeTokensPerSecond
            val tooLate = result.timeToFirstTokenMs > limits.maxTimeToFirstTokenMs
            if (!tooSlow && !tooLate) {
                reasons += "chose $candidate: ${fmt(result.decodeTokensPerSecond)} tok/s, first token ${result.timeToFirstTokenMs.toLong()} ms"
                return Selection(candidate, result, reasons)
            }
            reasons += "skip $candidate: " + listOfNotNull(
                if (tooSlow) "${fmt(result.decodeTokensPerSecond)} tok/s < ${fmt(limits.minDecodeTokensPerSecond)}" else null,
                if (tooLate) "first token ${result.timeToFirstTokenMs.toLong()} ms > ${limits.maxTimeToFirstTokenMs.toLong()} ms" else null,
            ).joinToString(", ")
            runnable += candidate to result
        }

        val fallback = runnable.maxByOrNull { it.second.decodeTokensPerSecond }
        return if (fallback != null) {
            reasons += "fallback ${fallback.first}: fastest that runs, below the limits"
            Selection(fallback.first, fallback.second, reasons)
        } else {
            reasons += "no on-device model available: use the cloud"
            Selection(null, null, reasons)
        }
    }

    /** A probe that runs the short benchmark prompt once (no warm-up) with [baseConfig]'s settings. */
    fun benchmarkProbe(
        runner: BenchmarkRunner,
        baseConfig: (Candidate) -> InferenceConfig,
    ): suspend (Candidate) -> ProbeResult? = { candidate ->
        runCatching {
            runner.run(baseConfig(candidate), prompts = listOf(BenchmarkPrompts.SHORT), repeats = 1, warmupRuns = 0)
                .single()
                .toProbe()
        }.getOrNull()
    }

    internal fun BenchmarkResult.toProbe() = ProbeResult(decodeTokensPerSecond, timeToFirstTokenMs)

    private fun fmt(v: Double) = String.format(java.util.Locale.ROOT, "%.1f", v)
}
