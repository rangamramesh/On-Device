package com.ramesh.gemmarouter.models

import com.google.gson.JsonParser
import java.net.HttpURLConnection
import java.net.URL

/**
 * Reads facts about a model from Hugging Face's public API, so nobody has to copy them into the
 * catalog by hand: each file's SHA-256 (to check a download) and the model's licence and whether
 * it is gated (needs its terms accepted). Every call returns null when Hugging Face can't be
 * reached; callers then fall back to the catalog's values.
 */
class HuggingFaceApi(
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val baseUrl: String = "https://huggingface.co",
) {
    /** A file as Hugging Face lists it. */
    data class RemoteFile(val sha256: String?, val sizeBytes: Long)

    /** A model's licence id (e.g. "apache-2.0", "gemma") and whether downloading needs accepted terms. */
    data class RemoteModel(val licenseId: String?, val gated: Boolean)

    /** The model file of [spec] at its pinned revision. */
    fun file(spec: ModelSpec, token: String?): RemoteFile? =
        get("$baseUrl/api/models/${spec.huggingFaceRepo}/tree/${spec.revision}", token)?.let { parseTree(it, spec.fileName) }

    /** Licence and gating of [spec]'s repository. */
    fun model(spec: ModelSpec, token: String?): RemoteModel? =
        get("$baseUrl/api/models/${spec.huggingFaceRepo}", token)?.let { parseModel(it) }

    private fun get(url: String, token: String?): String? = runCatching {
        val c = openConnection(URL(url)).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            token?.let { setRequestProperty("Authorization", "Bearer $it") }
        }
        try {
            if (c.responseCode != HttpURLConnection.HTTP_OK) null else c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    companion object {
        /** Finds [fileName] in a `/tree/` answer; the SHA-256 of a large (LFS) file is its `lfs.oid`. */
        internal fun parseTree(json: String, fileName: String): RemoteFile? = runCatching {
            JsonParser.parseString(json).asJsonArray.map { it.asJsonObject }
                .firstOrNull { it.get("path")?.asString == fileName }
                ?.let { entry ->
                    val lfs = entry.getAsJsonObject("lfs")
                    val sha = lfs?.get("oid")?.asString?.lowercase()?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
                    RemoteFile(sha256 = sha, sizeBytes = lfs?.get("size")?.asLong ?: entry.get("size")?.asLong ?: -1)
                }
        }.getOrNull()

        /** Reads `cardData.license` and `gated` (false, or "auto"/"manual" when terms must be accepted). */
        internal fun parseModel(json: String): RemoteModel? = runCatching {
            val o = JsonParser.parseString(json).asJsonObject
            val license = o.getAsJsonObject("cardData")?.get("license")?.let { if (it.isJsonArray) it.asJsonArray.firstOrNull()?.asString else it.asString }
            val gatedEl = o.get("gated")
            val gated = when {
                gatedEl == null || gatedEl.isJsonNull -> false
                gatedEl.isJsonPrimitive && gatedEl.asJsonPrimitive.isBoolean -> gatedEl.asBoolean
                else -> gatedEl.asString.let { it.isNotEmpty() && it != "false" }
            }
            RemoteModel(license, gated)
        }.getOrNull()

        /**
         * [spec] with the licence Hugging Face reports: the name and link shown in the app, and
         * whether the user must accept terms (only for gated models).
         */
        fun withRemote(spec: ModelSpec, remote: RemoteModel?): ModelSpec {
            remote ?: return spec
            val (name, url) = when (remote.licenseId?.lowercase()) {
                null -> spec.license to spec.licenseUrl
                "apache-2.0" -> "Apache License 2.0" to "https://www.apache.org/licenses/LICENSE-2.0"
                "gemma" -> "Gemma Terms of Use" to "https://ai.google.dev/gemma/terms"
                "mit" -> "MIT License" to "https://opensource.org/license/mit"
                else -> remote.licenseId to "https://huggingface.co/${spec.huggingFaceRepo}"
            }
            return spec.copy(license = name, licenseUrl = url, requiresLicenseAcceptance = remote.gated)
        }
    }
}
