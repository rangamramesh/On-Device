package com.ramesh.care.app

import com.ramesh.care.app.ui.formatNumber
import com.ramesh.care.app.ui.mainText
import com.ramesh.care.app.ui.parseDecimal
import com.ramesh.care.core.report.ValueSource
import com.ramesh.care.core.report.VisitReport
import com.ramesh.care.core.report.VitalSign
import com.ramesh.care.core.report.VitalType
import com.ramesh.care.core.speech.Transcript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppLogicTest {

    @Test fun `German number input and output`() {
        assertEquals(37.8, parseDecimal(" 37,8 ")!!, 1e-9)
        assertEquals(140.0, parseDecimal("140")!!, 0.0)
        assertNull(parseDecimal("viel"))
        assertEquals("37,8", formatNumber(37.8))
        assertEquals("140", formatNumber(140.0))
        assertEquals("140/90", VitalSign(VitalType.BLOOD_PRESSURE, 140.0, 90.0).mainText())
    }

    @Test fun `initials skip titles`() {
        assertEquals("EM", Visit("x", "10:30", "Frau Elke Müller", "", 25, emptyList()).initials)
        assertEquals("S", Visit("x", "10:30", "Herr Schmidt", "", 25, emptyList()).initials)
    }

    @Test fun `review suggests the spoken value only for spoken vitals`() {
        val t = Transcript("Temperatur 37,2", emptyList(), "parakeet", "de", 10.0, 1.0)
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
