package com.ramesh.care.android

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.ramesh.care.core.speech.PcmAudio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/**
 * Records 16 kHz mono speech from the microphone into memory. Nothing is written to disk, so no
 * patient audio is left on the phone after the dictation is processed.
 *
 * ```
 * scope.launch { val audio = recorder.record() }   // until stop() or maxSeconds
 * recorder.stop()                                     // finish; cancel the job instead to discard
 * ```
 */
class AudioRecorder(
    private val context: Context,
    private val maxSeconds: Int = 300,
) {
    init {
        require(maxSeconds in 1..1800) { "maxSeconds must be 1..1800" }
    }

    private val _level = MutableStateFlow(0f)

    /** Loudness of the last 100 ms, 0..1, for the recording screen's level meter. */
    val level: StateFlow<Float> = _level.asStateFlow()

    private val _elapsedSeconds = MutableStateFlow(0.0)
    val elapsedSeconds: StateFlow<Double> = _elapsedSeconds.asStateFlow()

    @Volatile
    private var stopRequested = false

    fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Ends the current recording; [record] then returns what was recorded. */
    fun stop() {
        stopRequested = true
    }

    /**
     * Records until [stop], [maxSeconds], or cancellation (which discards the audio).
     * @throws SecurityException without the RECORD_AUDIO permission.
     * @throws IllegalStateException if the microphone is unavailable (e.g. used by a call).
     */
    @SuppressLint("MissingPermission") // checked explicitly below
    suspend fun record(): PcmAudio = withContext(Dispatchers.IO) {
        if (!hasPermission()) throw SecurityException("Mikrofon-Berechtigung fehlt")
        stopRequested = false
        _elapsedSeconds.value = 0.0

        val rate = PcmAudio.SAMPLE_RATE
        val minBuffer = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minBuffer > 0) { "Mikrofon unterstützt keine 16-kHz-Aufnahme" }
        val chunk = rate / 10 // 100 ms
        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, // tuned for speech: no AGC pumping, little processing
            rate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuffer, chunk * 2 * 4),
        )
        try {
            check(record.state == AudioRecord.STATE_INITIALIZED) { "Mikrofon ist nicht verfügbar" }
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Mikrofon wird von einer anderen App verwendet" }

            val maxSamples = rate * maxSeconds
            var pcm = ShortArray(rate * 30)
            var count = 0
            val buffer = ShortArray(chunk)
            while (!stopRequested && count < maxSamples) {
                ensureActive()
                val n = record.read(buffer, 0, buffer.size)
                if (n < 0) error("Aufnahme fehlgeschlagen (Fehler $n)")
                if (n == 0) continue
                if (count + n > pcm.size) pcm = pcm.copyOf(minOf(maxOf(pcm.size * 2, count + n), maxSamples))
                val take = minOf(n, maxSamples - count)
                buffer.copyInto(pcm, count, 0, take)
                count += take
                _level.value = rms(buffer, n)
                _elapsedSeconds.value = count.toDouble() / rate
            }
            PcmAudio.fromPcm16(pcm, count)
        } finally {
            runCatching { record.stop() }
            record.release()
            _level.value = 0f
        }
    }

    private fun rms(buf: ShortArray, n: Int): Float {
        var sum = 0.0
        for (i in 0 until n) { val s = buf[i] / 32768.0; sum += s * s }
        // speech RMS rarely exceeds 0.3; stretch so the meter moves visibly
        return (sqrt(sum / n) * 3.3).toFloat().coerceIn(0f, 1f)
    }
}
