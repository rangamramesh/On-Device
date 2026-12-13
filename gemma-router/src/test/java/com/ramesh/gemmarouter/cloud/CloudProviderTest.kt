package com.ramesh.gemmarouter.cloud

import com.ramesh.gemmarouter.Prompt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class CloudProviderTest {

    /** A fake provider, as router tests (T19) will use. */
    private class FakeCloud(private val chunks: List<String>, private val available: Boolean = true) : CloudProvider {
        override val name = "fake"
        val prompts = mutableListOf<Prompt>()
        override fun isAvailable() = available
        override fun generate(prompt: Prompt): Flow<String> { prompts += prompt; return flowOf(*chunks.toTypedArray()) }
    }

    @Test
    fun `chunks accumulate into the growing answer`() = runTest {
        val cloud = FakeCloud(listOf("Hel", "", "lo", " world"))
        assertEquals(listOf("Hel", "Hello", "Hello world"), cloud.generate(Prompt("hi")).accumulate().toList())
        assertEquals("hi", cloud.prompts.single().text)
    }

    @Test
    fun `an unconfigured provider reports unavailable`() {
        assertFalse(FakeCloud(emptyList(), available = false).isAvailable())
    }

    @Test
    fun `image types are detected from their magic bytes`() {
        fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }
        assertEquals("image/jpeg", ImageMime.sniff(bytes(0xFF, 0xD8, 0xFF, 0xE0)))
        assertEquals("image/png", ImageMime.sniff(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A)))
        assertEquals("image/gif", ImageMime.sniff("GIF89a".toByteArray()))
        assertEquals("image/webp", ImageMime.sniff("RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".toByteArray()))
        assertNull(ImageMime.sniff("RIFF\u0000\u0000\u0000\u0000WAVE".toByteArray()))
        assertNull(ImageMime.sniff(bytes(0xFF)))
        assertNull(ImageMime.sniff(ByteArray(0)))
    }

    @Test
    fun `cloud errors carry whether a retry may help`() {
        val e = CloudException("quota", retryable = true)
        assertEquals(true, e.retryable)
    }
}
