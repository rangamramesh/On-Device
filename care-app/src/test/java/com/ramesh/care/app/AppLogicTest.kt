package com.ramesh.care.app

import com.ramesh.care.app.i18n.English
import com.ramesh.care.app.i18n.German
import com.ramesh.care.app.i18n.stringsFor
import com.ramesh.care.app.ui.formatNumber
import com.ramesh.care.app.ui.mainText
import com.ramesh.care.app.ui.parseDecimal
import com.ramesh.care.core.i18n.Language
import com.ramesh.care.core.report.ValueSource
import com.ramesh.care.core.report.VisitReport
import com.ramesh.care.core.report.VitalSign
import com.ramesh.care.core.report.VitalType
import com.ramesh.care.core.speech.Transcript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class AppLogicTest {

    @Test fun `numbers follow the language`() {
        assertEquals(37.8, parseDecimal(" 37,8 ")!!, 1e-9)
        assertEquals(37.8, parseDecimal("37.8")!!, 1e-9)
        assertNull(parseDecimal("lots"))
        assertEquals("37.8", formatNumber(37.8, Language.EN))
        assertEquals("37,8", formatNumber(37.8, Language.DE))
        assertEquals("140/90", VitalSign(VitalType.BLOOD_PRESSURE, 140.0, 90.0).mainText(Language.DE))
    }

    @Test fun `English is the default, German on request`() {
        assertEquals(Language.EN, Language.fromCode(null))
        assertEquals(Language.DE, Language.fromCode("de"))
        assertSame(English, stringsFor(Language.EN))
        assertSame(German, stringsFor(Language.DE))
        assertEquals("1 value to check", English.checkValues(1))
        assertEquals("2 Werte bitte prüfen", German.checkValues(2))
        assertEquals(English.hints.size, German.hints.size)
        assertEquals(English.privacyPoints.size, German.privacyPoints.size)
    }

    @Test fun `patient names and tags in both languages`() {
        val v = DemoTour.visits().first { it.id == "v3" }
        assertEquals("Mrs Elke Müller", v.patient(English))
        assertEquals("Frau Elke Müller", v.patient(German))
        assertEquals("EM", v.initials)
        assertEquals("Wound dressing", v.tags.first().label(Language.EN))
        assertEquals("Verbandswechsel", v.tags.first().label(Language.DE))
        assertNotEquals(English.today, German.today)
    }

    @Test fun `review suggests the spoken value only for spoken vitals`() {
        val t = Transcript("Temperature 37.2", emptyList(), "parakeet", "en", 10.0, 1.0)
        val spoken = ReviewState("v", processing = false, transcript = t, report = VisitReport(vitals = listOf(VitalSign(VitalType.TEMPERATURE, 37.8))))
        assertEquals(37.2, spoken.suggestionFor(0)!!.value, 1e-9)
        val device = spoken.copy(report = VisitReport(vitals = listOf(VitalSign(VitalType.TEMPERATURE, 37.8, source = ValueSource.DEVICE))))
        assertNull(device.suggestionFor(0))
        assertNull(spoken.suggestionFor(5))
    }

    @Test fun `demo tour has a next open visit`() {
        val open = DemoTour.visits().filter { it.status == VisitStatus.OPEN }
        assertEquals("v3", open.first().id)
        assertEquals(6, DemoTour.visits().map { it.id }.toSet().size)
    }
}
