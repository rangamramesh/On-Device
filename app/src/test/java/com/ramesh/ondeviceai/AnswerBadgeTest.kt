package com.ramesh.ondeviceai

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.ramesh.gemmarouter.router.AnswerSource
import com.ramesh.gemmarouter.router.FallbackReason
import com.ramesh.ondeviceai.data.ChatMessage
import com.ramesh.ondeviceai.data.Role
import com.ramesh.ondeviceai.data.answerBadge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnswerBadgeTest {
    @Test
    fun `badge names the source and the fallback reason`() {
        assertEquals("On-device", answerBadge(AnswerSource.ON_DEVICE, null))
        assertEquals("Cloud", answerBadge(AnswerSource.CLOUD, null))
        assertEquals("Cloud · low memory", answerBadge(AnswerSource.CLOUD, FallbackReason.LOW_MEMORY))
        assertEquals("On-device · cloud failed", answerBadge(AnswerSource.ON_DEVICE, FallbackReason.CLOUD_ERROR))
        assertNull(answerBadge(null, null))
    }

    @Test
    fun `every fallback reason has a label`() {
        FallbackReason.entries.forEach { assertEquals(true, answerBadge(AnswerSource.CLOUD, it)!!.startsWith("Cloud · ")) }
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
