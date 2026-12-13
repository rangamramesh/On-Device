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
    fun `a model copied in with adb wins`() {
        val m = ModelFiles.choose("/llm/model.litertlm", legacyExists = true, downloaded = listOf(small)) { "/models/${it.id}" }
        assertEquals("/llm/model.litertlm", m.path)
        assertTrue(m.supportsImages)
    }

    @Test
    fun `otherwise the smallest downloaded model, with its own image support`() {
        val m = ModelFiles.choose("/llm/model.litertlm", legacyExists = false, downloaded = listOf(big, small)) { "/models/${it.id}" }
        assertEquals("/models/small", m.path)
        assertFalse(m.supportsImages)
        assertEquals("small", m.name)
    }

    @Test
    fun `nothing on the phone points at the legacy path for a clear error`() {
        val m = ModelFiles.choose("/llm/model.litertlm", legacyExists = false, downloaded = emptyList()) { error("unused") }
        assertEquals("/llm/model.litertlm", m.path)
    }
}
