package com.ramesh.ondeviceai

import com.ramesh.gemmarouter.models.ModelSpec
import com.ramesh.ondeviceai.data.ModelFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelFilesTest {

    private fun spec(id: String, size: Long, images: Boolean) = ModelSpec(
        id = id, displayName = id, huggingFaceRepo = "o/r", revision = "a".repeat(40), fileName = "$id.litertlm",
        sizeBytes = size, sha256 = null, minRamGb = 4, supportsImages = images, license = "L",
        licenseUrl = "https://x", requiresLicenseAcceptance = true,
    )

    private val small = spec("small", 500, images = false)
    private val big = spec("big", 3_000, images = true)

    @Test
    fun `a downloaded model wins over one copied in with adb`() {
        val m = ModelFiles.choose("/llm/model.litertlm", legacyExists = true, downloaded = listOf(small)) { "/models/${it.id}" }
        assertEquals("/models/small", m.path)
    }

    @Test
    fun `a model copied in with adb is used when nothing is downloaded`() {
        val m = ModelFiles.choose("/llm/model.litertlm", legacyExists = true, downloaded = emptyList()) { error("unused") }
        assertEquals("/llm/model.litertlm", m.path)
        assertTrue(m.supportsImages)
    }

    @Test
    fun `the most recently downloaded model is used, with its own image support`() {
        val times = mapOf("small" to 200L, "big" to 100L)
        val m = ModelFiles.choose("/llm/model.litertlm", legacyExists = false, downloaded = listOf(big, small), downloadedAt = { times.getValue(it.id) }) { "/models/${it.id}" }
        assertEquals("/models/small", m.path)
        assertFalse(m.supportsImages)
        assertEquals("small", m.name)
        val newer = ModelFiles.choose("/llm/model.litertlm", false, listOf(big, small), downloadedAt = { if (it.id == "big") 300L else 200L }) { "/models/${it.id}" }
        assertEquals("/models/big", newer.path)
    }

    @Test
    fun `nothing on the phone points at the legacy path for a clear error`() {
        val m = ModelFiles.choose("/llm/model.litertlm", legacyExists = false, downloaded = emptyList()) { error("unused") }
        assertEquals("/llm/model.litertlm", m.path)
    }
}
