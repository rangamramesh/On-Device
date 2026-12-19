package com.ramesh.care.app

import com.ramesh.care.core.report.VisitReport

enum class VisitStatus { OPEN, DOCUMENTED }

/** One stop on today's tour. */
data class Visit(
    val id: String,
    val time: String,
    val patient: String,
    val address: String,
    val durationMinutes: Int,
    val tasks: List<String>,
    val status: VisitStatus = VisitStatus.OPEN,
    val report: VisitReport? = null,
) {
    /** "EM" for "Frau Elke Müller" style avatars; titles are skipped. */
    val initials: String
        get() = patient.split(' ').filter { it.isNotBlank() && it !in setOf("Frau", "Herr") }
            .take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "?" }
}

/**
 * A sample tour until the tour plan comes from the care service's software (Phase 2). Invented
 * people at invented addresses: no real patient data in the app or its tests.
 */
object DemoTour {
    fun visits(): List<Visit> = listOf(
        Visit("v1", "08:00", "Frau Novak", "Am Kanal 4, Potsdam", 20, listOf("Inhalation", "Temperatur"), VisitStatus.DOCUMENTED),
        Visit("v2", "09:15", "Herr Wagner", "Brandenburger Str. 31, Potsdam", 30, listOf("Sauerstoff", "Sättigung"), VisitStatus.DOCUMENTED),
        Visit("v3", "10:30", "Frau Elke Müller", "Lindenstraße 12, Potsdam", 25, listOf("Verbandswechsel", "Blutdruck", "Medikamente")),
        Visit("v4", "11:15", "Herr Schmidt", "Gutenbergstr. 8, Potsdam", 20, listOf("Insulin", "Blutzucker")),
        Visit("v5", "12:00", "Frau Yilmaz", "Zeppelinstr. 55, Potsdam", 40, listOf("Körperpflege", "Schmerzen")),
        Visit("v6", "13:30", "Herr Becker", "Kastanienallee 2, Potsdam", 25, listOf("Medikamente", "Gespräch")),
    )
}
