package com.ramesh.care.core.speech

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Reads 16-bit PCM WAV files (mono, or stereo mixed down to mono). Used by the evaluation harness
 * to feed recorded test dictations to a [SpeechEngine].
 */
object WavReader {

    fun read(file: File): PcmAudio = parse(file.readBytes(), file.name)

    fun parse(bytes: ByteArray, name: String = "audio"): PcmAudio {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(bytes.size >= 12 && tag(buf, 0) == "RIFF" && tag(buf, 8) == "WAVE") { "$name is not a WAV file" }

        var channels = 0
        var sampleRate = 0
        var bits = 0
        var format = 0
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val id = tag(buf, pos)
            val size = buf.getInt(pos + 4)
            val body = pos + 8
            require(size >= 0 && body + size <= bytes.size || id == "data") { "$name has a broken '$id' chunk" }
            when (id) {
                "fmt " -> {
                    format = buf.getShort(body).toInt() and 0xffff
                    channels = buf.getShort(body + 2).toInt()
                    sampleRate = buf.getInt(body + 4)
                    bits = buf.getShort(body + 14).toInt()
                }
                "data" -> {
                    require(format == 1 || format == 0xFFFE) { "$name must be PCM, was format $format" }
                    require(bits == 16) { "$name must be 16-bit, was $bits-bit" }
                    require(channels in 1..2) { "$name must be mono or stereo, has $channels channels" }
                    val available = minOf(size, bytes.size - body)
                    val frames = available / (2 * channels)
                    val out = FloatArray(frames) { f ->
                        var sum = 0f
                        for (c in 0 until channels) sum += buf.getShort(body + (f * channels + c) * 2) / 32768f
                        sum / channels
                    }
                    return PcmAudio(out, sampleRate)
                }
            }
            pos = body + size + (size and 1) // chunks are padded to even length
        }
        throw IllegalArgumentException("$name has no audio data")
    }

    private fun tag(buf: ByteBuffer, at: Int): String =
        String(ByteArray(4) { buf.get(at + it) }, Charsets.US_ASCII)
}
