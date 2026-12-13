package com.ramesh.gemmarouter.models

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonParseException

/**
 * One downloadable model.
 *
 * @property revision Pinned Hugging Face commit, so the file can't change under us.
 * @property sha256 Expected SHA-256 of the file (lowercase hex), or null if not known yet;
 *   downloads are then checked by size only.
 * @property minRamGb Smallest total RAM the model is meant for.
 */
data class ModelSpec(
    val id: String,
    val displayName: String,
    val huggingFaceRepo: String,
    val revision: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String?,
    val minRamGb: Int,
    val supportsImages: Boolean,
    val license: String,
    val licenseUrl: String,
    val requiresLicenseAcceptance: Boolean,
) {
    /** Direct download link for the pinned revision. */
    val downloadUrl: String get() = "https://huggingface.co/$huggingFaceRepo/resolve/$revision/$fileName"

    val sizeMb: Long get() = sizeBytes / (1024 * 1024)
}

/** The models the router can choose from, smallest first. */
class ModelCatalog(models: List<ModelSpec>) {

    val models: List<ModelSpec> = models.sortedBy { it.sizeBytes }

    fun byId(id: String): ModelSpec? = models.firstOrNull { it.id == id }

    companion object {
        const val ASSET_NAME = "gemma_router_model_catalog.json"
        const val SCHEMA_VERSION = 1

        private val HEX_64 = Regex("^[0-9a-f]{64}$")
        private val COMMIT = Regex("^[0-9a-f]{40}$")

        /** The catalog shipped with the library. */
        fun loadDefault(context: Context): ModelCatalog =
            context.assets.open(ASSET_NAME).bufferedReader().use { fromJson(it.readText()) }

        /**
         * Parses and validates catalog JSON.
         * @throws IllegalArgumentException with a readable message if anything is wrong.
         */
        fun fromJson(json: String): ModelCatalog {
            val file = try {
                Gson().fromJson(json, CatalogFile::class.java)
            } catch (e: JsonParseException) {
                throw IllegalArgumentException("Model catalog is not valid JSON: ${e.message}", e)
            } ?: throw IllegalArgumentException("Model catalog is empty")

            require(file.schemaVersion == SCHEMA_VERSION) {
                "Unsupported catalog schemaVersion ${file.schemaVersion}, expected $SCHEMA_VERSION"
            }
            val entries = file.models ?: emptyList()
            require(entries.isNotEmpty()) { "Model catalog has no models" }

            val specs = entries.mapIndexed { i, e -> e.toSpec("models[$i]") }
            val duplicate = specs.groupBy { it.id }.entries.firstOrNull { it.value.size > 1 }?.key
            require(duplicate == null) { "Duplicate model id '$duplicate'" }
            return ModelCatalog(specs)
        }

        private fun CatalogEntry.toSpec(at: String): ModelSpec {
            fun <T> need(value: T?, name: String): T = requireNotNull(value) { "$at.$name is missing" }
            val spec = ModelSpec(
                id = need(id, "id"),
                displayName = need(displayName, "displayName"),
                huggingFaceRepo = need(huggingFaceRepo, "huggingFaceRepo"),
                revision = need(revision, "revision"),
                fileName = need(fileName, "fileName"),
                sizeBytes = need(sizeBytes, "sizeBytes"),
                sha256 = sha256?.lowercase(),
                minRamGb = need(minRamGb, "minRamGb"),
                supportsImages = supportsImages ?: false,
                license = need(license, "license"),
                licenseUrl = need(licenseUrl, "licenseUrl"),
                requiresLicenseAcceptance = requiresLicenseAcceptance ?: true,
            )
            require(spec.sizeBytes > 0) { "$at.sizeBytes must be positive" }
            require(spec.minRamGb > 0) { "$at.minRamGb must be positive" }
            require(COMMIT.matches(spec.revision)) { "$at.revision must be a 40-character commit hash" }
            require(spec.fileName.endsWith(".litertlm")) { "$at.fileName must be a .litertlm file" }
            require(spec.sha256 == null || HEX_64.matches(spec.sha256)) { "$at.sha256 must be 64 hex characters" }
            return spec
        }
    }

    /** JSON shapes; all nullable so missing fields give a clear error instead of a crash. */
    private class CatalogFile(val schemaVersion: Int? = null, val models: List<CatalogEntry>? = null)

    private class CatalogEntry(
        val id: String? = null,
        val displayName: String? = null,
        val huggingFaceRepo: String? = null,
        val revision: String? = null,
        val fileName: String? = null,
        val sizeBytes: Long? = null,
        val sha256: String? = null,
        val minRamGb: Int? = null,
        val supportsImages: Boolean? = null,
        val license: String? = null,
        val licenseUrl: String? = null,
        val requiresLicenseAcceptance: Boolean? = null,
    )
}
