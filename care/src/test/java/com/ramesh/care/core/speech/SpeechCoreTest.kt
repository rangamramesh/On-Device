package com.ramesh.care.core.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

class AudioSegmenterTest {

    private val rate = PcmAudio.SAMPLE_RATE

    private fun tone(seconds: Double, amp: Float = 0.1f) = FloatArray((seconds * rate).toInt()) { i -> (amp * sin(2 * PI * 220 * i / rate)).toFloat() }
    private fun silence(seconds: Double) = FloatArray((seconds * rate).toInt())
    private fun audio(vararg parts: FloatArray) = PcmAudio(parts.reduce { a, b -> a + b })

    @Test fun `silence gives no segments`() {
        assertTrue(AudioSegmenter().split(audio(silence(3.0))).isEmpty())
        assertTrue(AudioSegmenter().split(PcmAudio(FloatArray(0))).isEmpty())
    }

    @Test fun `short speech is one segment with leading and trailing silence trimmed`() {
        val spans = AudioSegmenter().split(audio(silence(2.0), tone(3.0), silence(2.0)))
        assertEquals(1, spans.size)
        val s = spans[0]
        // starts within the padding before speech, ends within padding after it
        assertTrue("start ${s.start}", s.start in (1.7 * rate).toInt()..(2.0 * rate).toInt())
        assertTrue("end ${s.end}", s.end in (5.0 * rate).toInt()..(5.3 * rate).toInt())
    }

    @Test fun `long speech is cut at the pause, every piece under the limit`() {
        // 18 s speech, 1 s pause, 18 s speech: limit 25 s forces one cut, which must be in the pause
        val spans = AudioSegmenter(maxSegmentSeconds = 25.0).split(audio(tone(18.0), silence(1.0), tone(18.0)))
        assertEquals(2, spans.size)
        spans.forEach { assertTrue("${it.length / rate.toDouble()} s", it.length <= 25 * rate) }
        val cut = spans[0].end / rate.toDouble()
        assertTrue("cut at $cut s should be inside the pause 18..19 s", cut in 18.0..19.0)
        assertTrue("second piece must start in or after the pause", spans[1].start / rate.toDouble() >= 18.0)
    }

    @Test fun `continuous speech without pauses is still cut at the limit`() {
        val spans = AudioSegmenter(maxSegmentSeconds = 10.0).split(audio(tone(35.0)))
        assertEquals(4, spans.size)
        spans.forEach { assertTrue(it.length <= 10 * rate) }
        assertEquals(35 * rate, spans.sumOf { it.length })
    }

    @Test fun `pcm16 conversion scales to minus one to one`() {
        val a = PcmAudio.fromPcm16(shortArrayOf(0, 16384, -32768, 32767))
        assertEquals(0f, a.samples[0], 0f)
        assertEquals(0.5f, a.samples[1], 1e-6f)
        assertEquals(-1f, a.samples[2], 0f)
        assertEquals(4.0 / rate, a.durationSeconds, 1e-9)
    }
}

class WavReaderTest {

    private fun wav(samples: ShortArray, channels: Int = 1, rate: Int = 16000, bits: Int = 16): ByteArray {
        val data = samples.size * 2
        return ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + data); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(channels.toShort()); putInt(rate)
            putInt(rate * channels * 2); putShort((channels * 2).toShort()); putShort(bits.toShort())
            put("data".toByteArray()); putInt(data)
            samples.forEach { putShort(it) }
        }.array()
    }

    @Test fun `reads mono 16-bit`() {
        val a = WavReader.parse(wav(shortArrayOf(0, 16384, -16384)))
        assertEquals(16000, a.sampleRate)
        assertEquals(3, a.samples.size)
        assertEquals(0.5f, a.samples[1], 1e-6f)
    }

    @Test fun `mixes stereo down to mono`() {
        val a = WavReader.parse(wav(shortArrayOf(16384, 0, -16384, -16384), channels = 2))
        assertEquals(2, a.samples.size)
        assertEquals(0.25f, a.samples[0], 1e-6f)
        assertEquals(-0.5f, a.samples[1], 1e-6f)
    }

    @Test fun `rejects non-wav and 8-bit files`() {
        try { WavReader.parse("hello world, not audio".toByteArray()); fail() } catch (e: IllegalArgumentException) { }
        try { WavReader.parse(wav(shortArrayOf(1, 2), bits = 8)); fail() } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("16-bit"))
        }
    }
}

class SpeechModelCatalogTest {

    private val shipped = File("src/main/assets/${SpeechModelCatalog.ASSET_NAME}").readText()

    @Test fun `shipped catalog is valid, Parakeet first`() {
        val c = SpeechModelCatalog.fromJson(shipped)
        assertEquals(listOf("parakeet-tdt-0.6b-v3-int8", "whisper-small-int8"), c.models.map { it.id })
        val p = c.models[0]
        assertEquals(SpeechModelFamily.PARAKEET_TDT, p.family)
        assertEquals("encoder.int8.onnx", p.files[SpeechFileRole.ENCODER])
        assertTrue(p.supports("de") && p.supports("DE"))
        assertEquals(
            "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8/resolve/2bda32ec70b097a55adaa07d9a7173915b43cc78/tokens.txt",
            p.downloadUrl("tokens.txt"),
        )
        assertTrue(c.models.all { it.supports("de") })
    }

    private fun expectError(json: String, fragment: String) {
        try {
            SpeechModelCatalog.fromJson(json); fail("expected an error mentioning '$fragment'")
        } catch (e: IllegalArgumentException) {
            assertTrue("'${e.message}' should mention '$fragment'", e.message!!.contains(fragment))
        }
    }

    @Test fun `rejects broken entries with readable messages`() {
        expectError(shipped.replace("2bda32ec70b097a55adaa07d9a7173915b43cc78", "main"), "revision")
        expectError(shipped.replace("\"joiner\": \"joiner.int8.onnx\",", ""), "missing joiner")
        expectError(shipped.replace("\"tokens\": \"tokens.txt\"", "\"tokens\": \"../tokens.txt\""), "plain file names")
        expectError(shipped.replace("\"family\": \"whisper\"", "\"family\": \"wav2vec\""), "unknown")
        expectError(shipped.replace("\"maxSegmentSeconds\": 28", "\"maxSegmentSeconds\": 40"), "30 s")
        expectError(shipped.replace("\"schemaVersion\": 1", "\"schemaVersion\": 2"), "schemaVersion")
        expectError(shipped.replace("whisper-small-int8", "parakeet-tdt-0.6b-v3-int8"), "Duplicate")
        expectError("[]", "")
    }
}

class SpeechModelSelectorTest {

    private val catalog = SpeechModelCatalog.fromJson(File("src/main/assets/${SpeechModelCatalog.ASSET_NAME}").readText())
    private val selector = SpeechModelSelector(maxRealTimeFactor = 0.5)

    @Test fun `big phone gets Parakeet`() {
        val c = selector.choose(catalog, SpeechDeviceInfo(totalRamGb = 7.4), "de")
        assertEquals("parakeet-tdt-0.6b-v3-int8", c.model?.id)
        assertTrue(c.skipped.isEmpty())
    }

    @Test fun `phone reporting slightly under nominal RAM still qualifies`() {
        assertEquals("parakeet-tdt-0.6b-v3-int8", selector.choose(catalog, SpeechDeviceInfo(3.6), "de").model?.id)
    }

    @Test fun `small phone falls back to Whisper with a reason`() {
        val c = selector.choose(catalog, SpeechDeviceInfo(totalRamGb = 2.9), "de")
        assertEquals("whisper-small-int8", c.model?.id)
        assertTrue(c.reason, c.reason.contains("needs 4 GB"))
    }

    @Test fun `slow benchmark skips Parakeet`() {
        val c = selector.choose(catalog, SpeechDeviceInfo(8.0, mapOf("parakeet-tdt-0.6b-v3-int8" to 0.9)), "de")
        assertEquals("whisper-small-int8", c.model?.id)
        assertTrue(c.reason.contains("too slow"))
    }

    @Test fun `language decides too`() {
        assertEquals("whisper-small-int8", selector.choose(catalog, SpeechDeviceInfo(8.0), "tr").model?.id)
        val none = selector.choose(catalog, SpeechDeviceInfo(8.0), "ja")
        assertNull(none.model)
        assertTrue(none.reason.startsWith("No speech model"))
    }
}
