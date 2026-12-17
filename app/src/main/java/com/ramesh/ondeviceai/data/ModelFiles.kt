package com.ramesh.ondeviceai.data

import android.content.Context
import com.ramesh.gemmarouter.models.ModelCatalog
import com.ramesh.gemmarouter.models.ModelDownloads
import com.ramesh.gemmarouter.models.ModelSpec
import java.io.File

/** The model file the app should load, and whether it understands images. */
data class ResolvedModel(val path: String, val supportsImages: Boolean, val name: String)

/**
 * Finds the model to load. A file copied in with adb (README "Setup") wins, because the user
 * put it there on purpose. Otherwise the smallest model downloaded in the app is used.
 */
object ModelFiles {

    fun legacyPath(context: Context): String = "${context.filesDir.absolutePath}/llm/model.litertlm"

    fun resolve(context: Context): ResolvedModel {
        val legacy = File(legacyPath(context))
        val downloaded = runCatching { ModelCatalog.loadDefault(context).models }
            .getOrDefault(emptyList())
            .filter { ModelDownloads.isDownloaded(context, it) }
        return choose(
            legacyPath = legacy.path,
            legacyExists = legacy.isFile,
            downloaded = downloaded,
            pathOf = { ModelDownloads.file(context, it).path },
            downloadedAt = { ModelDownloads.file(context, it).lastModified() },
        )
    }

    /**
     * Pure choice, unit-tested. When nothing is on the phone it still returns the legacy path,
     * so the engine reports a clear "Model not found at ..." error.
     */
    internal fun choose(
        legacyPath: String,
        legacyExists: Boolean,
        downloaded: List<ModelSpec>,
        downloadedAt: (ModelSpec) -> Long = { 0L },
        pathOf: (ModelSpec) -> String,
    ): ResolvedModel = when {
        // The model the user downloaded most recently is the one they want to use
        downloaded.isNotEmpty() -> downloaded.maxWith(compareBy<ModelSpec> { downloadedAt(it) }.thenBy { -it.sizeBytes }).let {
            ResolvedModel(pathOf(it), it.supportsImages, it.displayName)
        }
        // Copied by hand with adb: we can't know, so keep the earlier behaviour (images on).
        legacyExists -> ResolvedModel(legacyPath, supportsImages = true, name = "model.litertlm")
        else -> ResolvedModel(legacyPath, supportsImages = true, name = "model.litertlm")
    }
}
