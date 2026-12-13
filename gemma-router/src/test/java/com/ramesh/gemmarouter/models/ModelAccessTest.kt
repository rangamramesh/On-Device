package com.ramesh.gemmarouter.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelAccessTest {

    private class MemoryStore : KeyValueStore {
        val map = mutableMapOf<String, String>()
        override fun get(key: String) = map[key]
        override fun put(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
    }

    /** Reversible stand-in for the Keystore cipher. */
    private object ReverseCipher : SecretCipher {
        override fun encrypt(plain: String) = "enc:" + plain.reversed()
        override fun decrypt(encrypted: String) = encrypted.removePrefix("enc:").reversed()
    }

    private val token = "hf_" + "a".repeat(34)

    @Test
    fun `token is saved encrypted and read back`() {
        val store = MemoryStore()
        val tokens = HuggingFaceTokens(store, ReverseCipher)
        tokens.save("  $token  ")

        assertEquals(token, tokens.get())
        assertTrue(tokens.hasToken())
        assertFalse("stored value must not be the plain token", store.map.values.any { it.contains(token) })
    }

    @Test(expected = IllegalArgumentException::class)
    fun `non-token text is rejected`() {
        HuggingFaceTokens(MemoryStore(), ReverseCipher).save("my password")
    }

    @Test
    fun `clear removes the token, and unreadable values count as no token`() {
        val store = MemoryStore()
        val tokens = HuggingFaceTokens(store, ReverseCipher)
        tokens.save(token)
        tokens.clear()
        assertNull(tokens.get())

        val broken = object : SecretCipher {
            override fun encrypt(plain: String) = "x"
            override fun decrypt(encrypted: String): String = throw IllegalStateException("key gone")
        }
        HuggingFaceTokens(store, broken).save(token)
        assertNull(HuggingFaceTokens(store, broken).get())
    }

    @Test
    fun `plausible token check`() {
        assertTrue(HuggingFaceTokens.isPlausible(token))
        assertFalse(HuggingFaceTokens.isPlausible("hf_short"))
        assertFalse(HuggingFaceTokens.isPlausible("abc" + "a".repeat(30)))
        assertFalse(HuggingFaceTokens.isPlausible("hf_" + "a".repeat(20) + " x"))
    }

    private fun spec(needsLicense: Boolean = true, licenseUrl: String = "https://ai.google.dev/gemma/terms") = ModelSpec(
        id = "gemma", displayName = "Gemma", huggingFaceRepo = "o/r", revision = "a".repeat(40),
        fileName = "g.litertlm", sizeBytes = 1, sha256 = null, minRamGb = 4, supportsImages = false,
        license = "Gemma Terms of Use", licenseUrl = licenseUrl, requiresLicenseAcceptance = needsLicense,
    )

    @Test
    fun `licence must be accepted once per model`() {
        val acceptance = LicenseAcceptance(MemoryStore(), nowMs = { 123L })
        assertFalse(acceptance.isAccepted(spec()))
        acceptance.accept(spec())
        assertTrue(acceptance.isAccepted(spec()))
        acceptance.revoke(spec())
        assertFalse(acceptance.isAccepted(spec()))
    }

    @Test
    fun `changed terms need accepting again, open models need nothing`() {
        val acceptance = LicenseAcceptance(MemoryStore())
        acceptance.accept(spec())
        assertFalse(acceptance.isAccepted(spec(licenseUrl = "https://ai.google.dev/gemma/terms-v2")))
        assertTrue(acceptance.isAccepted(spec(needsLicense = false)))
    }
}
