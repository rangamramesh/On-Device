package com.ramesh.ondeviceai

import android.app.Application
import com.ramesh.gemmarouter.models.ModelDownloads
import com.ramesh.ondeviceai.data.LoadGuard
import com.ramesh.ondeviceai.telemetry.Events
import com.ramesh.ondeviceai.telemetry.Telemetry

class OnDeviceApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // A model load or benchmark that was running when the last run ended: a crash only if
        // Android says so (cheap: a settings read, plus one system query when a marker exists)
        val loadCrash = runCatching { LoadGuard.forDevice(this).recordCrashIfAny() }.getOrNull()
        Telemetry.init(this, loadCrash)
        ModelDownloads.onDownloaded = { spec, seconds ->
            Telemetry.event(Events.MODEL_DOWNLOAD_DONE, "model" to spec.id, "size_mb" to spec.sizeBytes / 1_000_000, "seconds" to seconds)
        }
    }
}
