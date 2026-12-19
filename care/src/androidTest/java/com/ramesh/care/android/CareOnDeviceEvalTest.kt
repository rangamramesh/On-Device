package com.ramesh.care.android

import android.os.Bundle
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ramesh.care.core.eval.EvalRunner
import com.ramesh.care.core.eval.WordErrorRate
import com.ramesh.care.core.report.VisitReportExtractor
import com.ramesh.care.core.speech.InstalledSpeechModel
import com.ramesh.care.core.speech.SpeechEngineState
import com.ramesh.care.core.speech.WavReader
import com.ramesh.gemmarouter.ComputeBackend
import com.ramesh.gemmarouter.EngineState
import com.ramesh.gemmarouter.InferenceConfig
import com.ramesh.gemmarouter.LiteRtEngine
import com.ramesh.gemmarouter.loadWithCpuFallback
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Accuracy runs on a real phone. Each test skips itself unless its model is on the device.
 *
 * Report extraction (Gemma, 60 German dictations):
 * ```
 * adb push gemma-4-E2B-it.litertlm /data/local/tmp/llm/model.litertlm
 * ./gradlew :care:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.ramesh.care.android.CareOnDeviceEvalTest#reportExtraction
 * ```
 * Speech recognition (word error rate): push the model's files to
 * `/data/local/tmp/speech/<model id>/` and pairs of `name.wav` (16 kHz mono) + `name.txt` (what
 * was said) to `/data/local/tmp/care-eval-audio/`, then run `#speechRecognition`.
 *
 * Results are printed to logcat (tag CareEval) and to the test output.
 * Override paths with `-Pandroid.testInstrumentationRunnerArguments.gemmaModel=/path`,
 * `speechModelId=…`, `speechModelDir=/path`, `audioDir=/path`.
 */
@RunWith(AndroidJUnit4::class)
class CareOnDeviceEvalTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val args: Bundle = InstrumentationRegistry.getArguments()

    private fun report(text: String) {
        text.lines().forEach { Log.i(TAG, it) }
        instrumentation.sendStatus(0, Bundle().apply { putString("stream", "\n$text\n") })
    }

    @Test
    fun reportExtraction() = runBlocking {
        val model = File(args.getString("gemmaModel") ?: "/data/local/tmp/llm/model.litertlm")
        assumeTrue("No Gemma model at $model; skipping", model.canRead())

        val engine = LiteRtEngine()
        engine.loadWithCpuFallback(InferenceConfig(modelPath = model.path, backend = ComputeBackend.GPU, maxTokens = 4096, cacheDir = context.cacheDir.path))
        assertEquals("Engine failed: ${engine.state.value}", EngineState.Ready, engine.state.value)
        try {
            val set = CareModels.evalSet(context)
            val extractor = VisitReportExtractor(LiteRtStructuredGenerator(engine))
            val result = EvalRunner(extractor).run(set, model.name) { r ->
                Log.i(TAG, "${r.case.id}: ${if (r.score == null) "FAILED ${r.error}" else if (r.score.exact) "exact" else "vitals ${r.score.vitals}"} (${r.millis} ms)")
            }
            report(result.summary())
            // Floors, not targets: a run below them means something is broken, not just weak
            assertTrue("Too many failed extractions: ${result.failures}", result.failures <= set.cases.size / 10)
            assertTrue("Vital precision too low: ${result.summary()}", result.total.vitals.precision >= 0.8)
        } finally {
            engine.close()
        }
    }

    @Test
    fun speechRecognition() = runBlocking {
        val catalog = CareModels.speechCatalog(context)
        val spec = catalog.byId(args.getString("speechModelId") ?: catalog.models.first().id)!!
        val dir = File(args.getString("speechModelDir") ?: "/data/local/tmp/speech/${spec.id}")
        val audioDir = File(args.getString("audioDir") ?: "/data/local/tmp/care-eval-audio")
        val pairs = audioDir.listFiles { f -> f.extension == "wav" }.orEmpty()
            .mapNotNull { wav -> File(wav.path.removeSuffix(".wav") + ".txt").takeIf { it.canRead() }?.let { wav to it } }
            .sortedBy { it.first.name }
        assumeTrue("No speech model in $dir; skipping", spec.files.values.all { File(dir, it).canRead() })
        assumeTrue("No .wav + .txt pairs in $audioDir; skipping", pairs.isNotEmpty())

        val engine = SherpaSpeechEngine()
        engine.load(InstalledSpeechModel(spec, dir))
        assertTrue("Engine failed: ${engine.state.value}", engine.state.value is SpeechEngineState.Ready)
        try {
            var total = WordErrorRate.Result(0, 0)
            var audioSeconds = 0.0
            var processingSeconds = 0.0
            for ((wav, txt) in pairs) {
                val t = engine.transcribe(WavReader.read(wav), "de")
                val wer = WordErrorRate.compute(txt.readText(), t.text)
                total += wer
                audioSeconds += t.audioSeconds
                processingSeconds += t.processingSeconds
                Log.i(TAG, "${wav.name}: WER ${"%.1f".format(wer.rate * 100)}%  RTF ${"%.2f".format(t.realTimeFactor)}  \"${t.text}\"")
            }
            report(
                "Speech eval: ${spec.id}, ${pairs.size} files, ${"%.0f".format(audioSeconds)} s audio\n" +
                    "  WER ${"%.1f".format(total.rate * 100)}%  (${total.errors} errors / ${total.referenceWords} words)\n" +
                    "  Real-time factor ${"%.2f".format(processingSeconds / audioSeconds)}",
            )
        } finally {
            engine.close()
        }
    }

    private companion object {
        const val TAG = "CareEval"
    }
}
