package com.ramesh.ondeviceai

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.ramesh.gemmarouter.router.AnswerSource
import com.ramesh.gemmarouter.router.FallbackReason
import com.ramesh.ondeviceai.data.ChatMessage
import com.ramesh.ondeviceai.data.Role
import com.ramesh.ondeviceai.data.answerBadge
import com.ramesh.ondeviceai.data.answerReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnswerBadgeTest {
    @Test
    fun `badge only says where the answer came from`() {
        assertEquals("On device", answerBadge(AnswerSource.ON_DEVICE, null))
        assertEquals("Cloud", answerBadge(AnswerSource.CLOUD, FallbackReason.LOW_MEMORY))
        assertEquals("On device", answerBadge(AnswerSource.ON_DEVICE, FallbackReason.CLOUD_ERROR))
        assertNull(answerBadge(null, null))
    }

    @Test
    fun `tapping the badge explains why`() {
        assertEquals(
            "Answered in the cloud (Gemini) because the model on this phone reads text only, not images.",
            answerReason(AnswerSource.CLOUD, FallbackReason.IMAGE_NOT_SUPPORTED),
        )
        FallbackReason.entries.forEach { assertEquals(true, answerReason(AnswerSource.CLOUD, it)!!.startsWith("Answered in the cloud")) }
        assertEquals(true, answerReason(AnswerSource.ON_DEVICE, null)!!.contains("Nothing left the phone"))
    }

    @Test
    fun `phone-only image error says what to do`() {
        val e = com.ramesh.gemmarouter.router.NoRouteException(FallbackReason.IMAGE_NOT_SUPPORTED, policy = com.ramesh.gemmarouter.router.RoutingPolicy.ON_DEVICE_ONLY)
        assertEquals(true, com.ramesh.ondeviceai.ui.errorText(e).startsWith("The model on this phone reads text only"))
        assertEquals("boom", com.ramesh.ondeviceai.ui.errorText(IllegalStateException("boom")))
    }

    @Test
    fun `photos are never saved in the history, and old files with one still load without it`() {
        assertEquals(true, java.lang.reflect.Modifier.isTransient(ChatMessage::class.java.getDeclaredField("image").modifiers))
        val gson = Gson()
        val type = object : TypeToken<List<ChatMessage>>() {}.type
        // Saved by an older version: a Bitmap's fields written as JSON. Reading it back used to crash the app when drawn.
        val old: List<ChatMessage> = gson.fromJson(
            """[{"id":"1","role":"USER","text":"what is this?","image":{"mNativePtr":123456,"mWidth":10,"mHeight":10},"timestamp":1,"isStreaming":false}]""", type,
        )
        assertNull(old.single().image)
        assertEquals("what is this?", old.single().text)
    }

    @Test
    fun `source survives the saved history, and old history without it still loads`() {
        val gson = Gson()
        val type = object : TypeToken<List<ChatMessage>>() {}.type
        val saved = listOf(ChatMessage(role = Role.MODEL, text = "hi", source = AnswerSource.CLOUD, fallbackReason = FallbackReason.TIMEOUT))
        val back: List<ChatMessage> = gson.fromJson(gson.toJson(saved), type)
        assertEquals(AnswerSource.CLOUD, back.single().source)
        assertEquals(FallbackReason.TIMEOUT, back.single().fallbackReason)

        val old: List<ChatMessage> = gson.fromJson("""[{"id":"1","role":"MODEL","text":"hi","timestamp":1,"isStreaming":false}]""", type)
        assertNull(old.single().source)
    }
}
