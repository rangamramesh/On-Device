package com.ramesh.care.android

import android.app.ActivityManager
import android.content.Context
import com.ramesh.care.core.eval.EvalSet
import com.ramesh.care.core.report.StructuredGenerator
import com.ramesh.care.core.report.StructuredRequest
import com.ramesh.care.core.speech.SpeechDeviceInfo
import com.ramesh.care.core.speech.SpeechModelCatalog
import com.ramesh.care.core.speech.SpeechModelChoice
import com.ramesh.care.core.speech.SpeechModelSelector
import com.ramesh.care.core.speech.Transcript
import com.ramesh.gemmarouter.LiteRtEngine

/** Entry points that read the module's assets and this phone's facts. */
object CareModels {

    fun speechCatalog(context: Context): SpeechModelCatalog =
        context.assets.open(SpeechModelCatalog.ASSET_NAME).bufferedReader().use { SpeechModelCatalog.fromJson(it.readText()) }

    fun evalSet(context: Context): EvalSet =
        context.assets.open(EvalSet.ASSET_NAME).bufferedReader().use { EvalSet.fromJson(it.readText()) }

    fun totalRamGb(context: Context): Double {
        val info = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        return info.totalMem / (1024.0 * 1024 * 1024)
    }

    /** The best speech model for this phone, using measured speeds when there are any. */
    fun chooseSpeechModel(context: Context, language: String = "de"): SpeechModelChoice =
        SpeechModelSelector().choose(
            speechCatalog(context),
            SpeechDeviceInfo(totalRamGb(context), SpeechSpeedStore(context).all()),
            language,
        )
}

/**
 * Remembers how fast each speech model ran on this phone (real-time factor, smoothed), so the
 * selector can switch to a lighter model where the best one is too slow.
 */
class SpeechSpeedStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("care_speech_speed", Context.MODE_PRIVATE)

    fun record(transcript: Transcript) {
        // Very short clips are dominated by fixed overhead and would make every model look slow
        if (transcript.audioSeconds < MIN_AUDIO_SECONDS) return
        val old = prefs.getFloat(transcript.modelId, -1f)
        val rtf = transcript.realTimeFactor.toFloat()
        val smoothed = if (old < 0) rtf else old * 0.7f + rtf * 0.3f
        prefs.edit().putFloat(transcript.modelId, smoothed).apply()
    }

    fun all(): Map<String, Double> = prefs.all.mapNotNull { (k, v) -> (v as? Float)?.let { k to it.toDouble() } }.toMap()

    private companion object {
        const val MIN_AUDIO_SECONDS = 5.0
    }
}

/**
 * [StructuredGenerator] on the phone: Gemma through LiteRT-LM with constrained decoding, so the
 * answer always follows the visit-report JSON schema. The engine must be loaded first.
 */
class LiteRtStructuredGenerator(private val engine: LiteRtEngine) : StructuredGenerator {
    override suspend fun generateJson(request: StructuredRequest): String =
        engine.generateStructured(request.prompt, request.jsonSchema, request.maxOutputTokens)
}
