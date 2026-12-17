package com.ramesh.gemmarouter.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HuggingFaceApiTest {
    private val sha = "a1b2c3d4".repeat(8)

    @Test
    fun `reads the SHA-256 of the model file from the file list`() {
        val json = """[
          {"type":"file","path":"README.md","size":1200},
          {"type":"file","path":"gemma-4-E2B-it.litertlm","size":2588147712,"lfs":{"oid":"$sha","size":2588147712,"pointerSize":135}}
        ]"""
        assertEquals(HuggingFaceApi.RemoteFile(sha, 2588147712), HuggingFaceApi.parseTree(json, "gemma-4-E2B-it.litertlm"))
        assertNull(HuggingFaceApi.parseTree(json, "other.litertlm"))
        assertNull(HuggingFaceApi.parseTree("not json", "x"))
    }

    @Test
    fun `reads licence and gating`() {
        assertEquals(HuggingFaceApi.RemoteModel("apache-2.0", false), HuggingFaceApi.parseModel("""{"gated":false,"cardData":{"license":"apache-2.0"}}"""))
        assertEquals(HuggingFaceApi.RemoteModel("gemma", true), HuggingFaceApi.parseModel("""{"gated":"manual","cardData":{"license":"gemma"}}"""))
        assertEquals(HuggingFaceApi.RemoteModel(null, false), HuggingFaceApi.parseModel("""{"id":"x"}"""))
    }

    @Test
    fun `an ungated Apache model needs no accepted terms`() {
        val spec = ModelSpec(
            id = "gemma-4-e2b-it", displayName = "Gemma 4 E2B", huggingFaceRepo = "litert-community/gemma-4-E2B-it-litert-lm",
            revision = "r", fileName = "f.litertlm", sizeBytes = 1, sha256 = null, minRamGb = 8, supportsImages = true,
            license = "Gemma Terms of Use", licenseUrl = "https://ai.google.dev/gemma/terms", requiresLicenseAcceptance = true,
        )
        val apache = HuggingFaceApi.withRemote(spec, HuggingFaceApi.RemoteModel("apache-2.0", gated = false))
        assertEquals("Apache License 2.0", apache.license)
        assertFalse(apache.requiresLicenseAcceptance)
        val gemma = HuggingFaceApi.withRemote(spec, HuggingFaceApi.RemoteModel("gemma", gated = true))
        assertTrue(gemma.requiresLicenseAcceptance)
        assertEquals(spec, HuggingFaceApi.withRemote(spec, null)) // offline: catalog values
    }
}
