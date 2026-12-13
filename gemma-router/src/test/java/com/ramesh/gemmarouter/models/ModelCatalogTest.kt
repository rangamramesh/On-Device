package com.ramesh.gemmarouter.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ModelCatalogTest {

    /** The catalog that ships in the library's assets. */
    private val shipped = File("src/main/assets/${ModelCatalog.ASSET_NAME}").readText()

    @Test
    fun `shipped catalog parses, smallest model first`() {
        val catalog = ModelCatalog.fromJson(shipped)
        assertEquals(4, catalog.models.size)
        assertEquals("gemma3-1b-it-int4", catalog.models.first().id)
        assertEquals(catalog.models.map { it.sizeBytes }.sorted(), catalog.models.map { it.sizeBytes })
        assertTrue(catalog.models.all { it.requiresLicenseAcceptance })
    }

    @Test
    fun `download url uses the pinned revision`() {
        val model = ModelCatalog.fromJson(shipped).byId("gemma3-1b-it-int4")!!
        assertEquals(
            "https://huggingface.co/litert-community/Gemma3-1B-IT/resolve/" +
                "42d538a932e8d5b12e6b3b455f5572560bd60b2c/gemma3-1b-it-int4.litertlm",
            model.downloadUrl,
        )
        assertEquals(557L, model.sizeMb)
        assertNull(model.sha256)
    }

    private fun entry(id: String = "m", revision: String = "a".repeat(40), sha: String? = null, file: String = "m.litertlm") =
        """{"id":"$id","displayName":"M","huggingFaceRepo":"o/r","revision":"$revision","fileName":"$file",
           "sizeBytes":10,"sha256":${sha?.let { "\"$it\"" } ?: "null"},"minRamGb":4,"supportsImages":false,
           "license":"L","licenseUrl":"https://x","requiresLicenseAcceptance":true}"""

    private fun catalog(vararg entries: String) = """{"schemaVersion":1,"models":[${entries.joinToString(",")}]}"""

    @Test
    fun `sha256 is accepted in any case and stored lowercase`() {
        val spec = ModelCatalog.fromJson(catalog(entry(sha = "AB".repeat(32)))).models.single()
        assertEquals("ab".repeat(32), spec.sha256)
    }

    @Test
    fun `bad entries give readable errors`() {
        assertError("schemaVersion") { ModelCatalog.fromJson("""{"schemaVersion":2,"models":[]}""") }
        assertError("no models") { ModelCatalog.fromJson("""{"schemaVersion":1,"models":[]}""") }
        assertError("revision") { ModelCatalog.fromJson(catalog(entry(revision = "main"))) }
        assertError("sha256") { ModelCatalog.fromJson(catalog(entry(sha = "123"))) }
        assertError(".litertlm") { ModelCatalog.fromJson(catalog(entry(file = "m.task"))) }
        assertError("Duplicate") { ModelCatalog.fromJson(catalog(entry(id = "x"), entry(id = "x"))) }
        assertError("models[0].id is missing") {
            ModelCatalog.fromJson("""{"schemaVersion":1,"models":[{"displayName":"M"}]}""")
        }
        assertError("not valid JSON") { ModelCatalog.fromJson("{not json") }
    }

    private fun assertError(expected: String, block: () -> Unit) {
        try {
            block()
        } catch (e: IllegalArgumentException) {
            assertTrue("'${e.message}' should contain '$expected'", e.message!!.contains(expected))
            return
        }
        throw AssertionError("Expected IllegalArgumentException containing '$expected'")
    }
}
