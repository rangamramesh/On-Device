package com.ramesh.ondeviceai

import com.ramesh.ondeviceai.ui.speakableText
import org.junit.Assert.assertEquals
import org.junit.Test

class SpeakableTextTest {

    @Test
    fun `option buttons are not read aloud`() {
        assertEquals(
            "Pick a topic:",
            speakableText("Pick a topic: [Science] [History]"),
        )
    }

    @Test
    fun `plain text is unchanged`() {
        assertEquals("Hello there.", speakableText("Hello there."))
    }
}
