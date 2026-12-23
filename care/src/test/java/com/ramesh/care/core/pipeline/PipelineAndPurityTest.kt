package com.ramesh.care.core.pipeline

import com.ramesh.care.core.report.ExtractionResult
import com.ramesh.care.core.report.VisitReportExtractor
import com.ramesh.care.core.speech.InstalledSpeechModel
import com.ramesh.care.core.speech.PcmAudio
import com.ramesh.care.core.speech.SpeechEngine
import com.ramesh.care.core.speech.SpeechEngineState
import com.ramesh.care.core.speech.Transcript
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

private class FakeSpeech(private val text: String, private val fail: Exception? = null) : SpeechEngine {
    override val state: StateFlow<SpeechEngineState> = MutableStateFlow(SpeechEngineState.Ready("fake"))
    val progress = mutableListOf<Float>()
    override suspend fun load(model: InstalledSpeechModel) = Unit
    override suspend fun transcribe(audio: PcmAudio, language: String, onProgress: (Float) -> Unit): Transcript {
        fail?.let { throw it }
        onProgress(0.5f); onProgress(1f)
        return Transcript(text, emptyList(), "fake", language, audio.durationSeconds, 1.0)
    }
    override fun close() = Unit
}

class VisitDictationPipelineTest {

    private val audio = PcmAudio(FloatArray(16000 * 3))
    private val json = """{"patient_name":null,"vitals":[{"type":"pulse","value":72,"value2":null,"unit":null}],"care_tasks":[],"observations":[],"patient_statements":[],"follow_ups":[]}"""

    @Test fun `audio becomes a validated report`() = runBlocking {
        val p = VisitDictationPipeline(FakeSpeech("Puls 72"), VisitReportExtractor({ json }))
        val done = p.process(audio) as DictationState.Done
        assertEquals("Puls 72", done.transcript.text)
        assertEquals("de", done.transcript.language)
        assertTrue(done.extraction is ExtractionResult.Success)
        assertEquals(done, p.state.value)
    }

    @Test fun `nothing recognised fails before the language model runs`() = runBlocking {
        var called = false
        val p = VisitDictationPipeline(FakeSpeech("  "), VisitReportExtractor({ called = true; json }))
        val r = p.process(audio)
        assertTrue(r is DictationState.Failed)
        assertTrue(!called)
    }

    @Test fun `speech engine crash is reported, not thrown`() = runBlocking {
        val p = VisitDictationPipeline(FakeSpeech("", IllegalStateException("model file damaged")), VisitReportExtractor({ json }))
        val r = p.process(audio) as DictationState.Failed
        assertTrue(r.message.contains("model file damaged"))
    }

    @Test fun `failed extraction keeps the transcript`() = runBlocking {
        val p = VisitDictationPipeline(FakeSpeech("Puls 72"), VisitReportExtractor({ "kaputt" }))
        val r = p.process(audio) as DictationState.Done
        assertEquals("Puls 72", r.transcript.text)
        assertTrue(r.extraction is ExtractionResult.Failure)
    }
}

/**
 * Task 4 of Phase 1: patient audio never leaves the phone. The care module must not use Android's
 * system speech recognizer (which can send audio to Google), and its core must stay free of
 * Android so it runs in plain JVM tests.
 */
class PrivacyAndPurityTest {

    private fun sources(dir: String) = File(dir).walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test fun `care module never uses the system speech recognizer`() {
        val offenders = sources("src/main/java").filter {
            val text = it.readText()
            text.contains("android.speech") || text.contains("RecognizerIntent") || text.contains("SpeechRecognizer")
        }
        assertTrue("System speech recognition found in: $offenders", offenders.isEmpty())
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue("care module must not declare a speech RecognitionService query", !manifest.contains("RecognitionService"))
    }

    @Test fun `core is plain Kotlin`() {
        val core = sources("src/main/java/com/ramesh/care/core")
        assertTrue(core.size > 10)
        val offenders = core.filter { f -> f.readLines().any { it.startsWith("import android.") || it.startsWith("import androidx.") } }
        assertTrue("Android imports in core: $offenders", offenders.isEmpty())
    }
}
