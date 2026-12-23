package com.ramesh.care.core.speech

import com.google.gson.Gson
import com.google.gson.JsonParseException

/** How the runtime has to load a model. */
enum class SpeechModelFamily {
    /** NVIDIA Parakeet TDT (FastConformer transducer): encoder, decoder, joiner, tokens. */
    PARAKEET_TDT,

    /** OpenAI Whisper: encoder, decoder, tokens. Needs the language set and ≤30 s per segment. */
    WHISPER,
}

/** The part a file plays in a model. */
enum class SpeechFileRole { ENCODER, DECODER, JOINER, TOKENS }

/**
 * One downloadable speech-to-text model.
 *
 * @property revision Pinned Hugging Face commit, so files can't change under us.
 * @property files File name for each role, inside the repository.
 * @property approxSizeMb Total download, for the UI before sizes are known exactly. The real
 *   size and SHA-256 of every file are read from Hugging Face at the pinned revision and checked.
 * @property minRamGb Smallest total RAM the model is meant for.
 * @property languages ISO 639-1 codes the model handles well.
 * @property maxSegmentSeconds Longest piece of audio the model takes at once.
 */
data class SpeechModelSpec(
    val id: String,
    val displayName: String,
    val family: SpeechModelFamily,
    val huggingFaceRepo: String,
    val revision: String,
    val files: Map<SpeechFileRole, String>,
    val approxSizeMb: Int,
    val minRamGb: Int,
    val languages: Set<String>,
    val maxSegmentSeconds: Double,
    val license: String,
    val licenseUrl: String,
) {
    fun downloadUrl(fileName: String): String = "https://huggingface.co/$huggingFaceRepo/resolve/$revision/$fileName"

    fun supports(language: String): Boolean = language.lowercase() in languages
}

/** The speech models the app can choose from, best first. */
class SpeechModelCatalog(val models: List<SpeechModelSpec>) {

    fun byId(id: String): SpeechModelSpec? = models.firstOrNull { it.id == id }

    companion object {
        const val ASSET_NAME = "care_speech_models.json"
        const val SCHEMA_VERSION = 1

        private val COMMIT = Regex("^[0-9a-f]{40}$")
        private val ID = Regex("^[a-z0-9][a-z0-9._-]*$")
        private val SAFE_FILE = Regex("^[A-Za-z0-9._-]+$")

        private val REQUIRED_ROLES = mapOf(
            SpeechModelFamily.PARAKEET_TDT to setOf(SpeechFileRole.ENCODER, SpeechFileRole.DECODER, SpeechFileRole.JOINER, SpeechFileRole.TOKENS),
            SpeechModelFamily.WHISPER to setOf(SpeechFileRole.ENCODER, SpeechFileRole.DECODER, SpeechFileRole.TOKENS),
        )

        /**
         * Parses and validates catalog JSON. Order in the file is preference order.
         * @throws IllegalArgumentException with a readable message if anything is wrong.
         */
        fun fromJson(json: String): SpeechModelCatalog {
            val file = try {
                Gson().fromJson(json, CatalogFile::class.java)
            } catch (e: JsonParseException) {
                throw IllegalArgumentException("Speech model catalog is not valid JSON: ${e.message}", e)
            } ?: throw IllegalArgumentException("Speech model catalog is empty")

            require(file.schemaVersion == SCHEMA_VERSION) {
                "Unsupported speech catalog schemaVersion ${file.schemaVersion}, expected $SCHEMA_VERSION"
            }
            val entries = file.models.orEmpty()
            require(entries.isNotEmpty()) { "Speech model catalog has no models" }
            val specs = entries.mapIndexed { i, e -> e.toSpec("models[$i]") }
            val duplicate = specs.groupBy { it.id }.entries.firstOrNull { it.value.size > 1 }?.key
            require(duplicate == null) { "Duplicate speech model id '$duplicate'" }
            return SpeechModelCatalog(specs)
        }

        private fun CatalogEntry.toSpec(at: String): SpeechModelSpec {
            fun <T> need(value: T?, name: String): T = requireNotNull(value) { "$at.$name is missing" }
            val familyName = need(family, "family")
            val fam = SpeechModelFamily.entries.firstOrNull { it.name.equals(familyName, ignoreCase = true) }
                ?: throw IllegalArgumentException("$at.family '$familyName' is unknown; use one of ${SpeechModelFamily.entries}")
            val roleFiles = need(files, "files").mapKeys { (key, _) ->
                SpeechFileRole.entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
                    ?: throw IllegalArgumentException("$at.files has unknown role '$key'")
            }
            val spec = SpeechModelSpec(
                id = need(id, "id"),
                displayName = need(displayName, "displayName"),
                family = fam,
                huggingFaceRepo = need(huggingFaceRepo, "huggingFaceRepo"),
                revision = need(revision, "revision"),
                files = roleFiles,
                approxSizeMb = need(approxSizeMb, "approxSizeMb"),
                minRamGb = need(minRamGb, "minRamGb"),
                languages = need(languages, "languages").map { it.lowercase() }.toSet(),
                maxSegmentSeconds = need(maxSegmentSeconds, "maxSegmentSeconds"),
                license = need(license, "license"),
                licenseUrl = need(licenseUrl, "licenseUrl"),
            )
            require(ID.matches(spec.id)) { "$at.id '${spec.id}' must be lowercase letters, digits, '.', '_' or '-'" }
            require(COMMIT.matches(spec.revision)) { "$at.revision must be a 40-character commit hash" }
            val missing = REQUIRED_ROLES.getValue(fam) - spec.files.keys
            require(missing.isEmpty()) { "$at.files is missing ${missing.joinToString { it.name.lowercase() }} for a ${fam.name} model" }
            require(spec.files.values.all { SAFE_FILE.matches(it) }) { "$at.files must be plain file names without folders" }
            require(spec.approxSizeMb > 0) { "$at.approxSizeMb must be positive" }
            require(spec.minRamGb > 0) { "$at.minRamGb must be positive" }
            require(spec.languages.isNotEmpty()) { "$at.languages must not be empty" }
            require(spec.maxSegmentSeconds in 1.0..120.0) { "$at.maxSegmentSeconds must be 1..120" }
            require(fam != SpeechModelFamily.WHISPER || spec.maxSegmentSeconds <= 30.0) { "$at: Whisper takes at most 30 s per segment" }
            return spec
        }
    }

    /** JSON shapes; all nullable so missing fields give a clear error instead of a crash. */
    private class CatalogFile(val schemaVersion: Int? = null, val models: List<CatalogEntry>? = null)

    private class CatalogEntry(
        val id: String? = null,
        val displayName: String? = null,
        val family: String? = null,
        val huggingFaceRepo: String? = null,
        val revision: String? = null,
        val files: Map<String, String>? = null,
        val approxSizeMb: Int? = null,
        val minRamGb: Int? = null,
        val languages: List<String>? = null,
        val maxSegmentSeconds: Double? = null,
        val license: String? = null,
        val licenseUrl: String? = null,
    )
}
