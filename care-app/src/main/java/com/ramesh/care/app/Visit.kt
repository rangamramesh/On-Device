package com.ramesh.care.app

import com.ramesh.care.app.i18n.AppStrings
import com.ramesh.care.core.i18n.Language
import com.ramesh.care.core.report.VisitReport

enum class VisitStatus { OPEN, DOCUMENTED }

enum class Title { MRS, MR }

/** What is planned for a visit, shown as chips on the tour. */
enum class CareTag(private val en: String, private val de: String) {
    WOUND_DRESSING("Wound dressing", "Verbandswechsel"),
    BLOOD_PRESSURE("Blood pressure", "Blutdruck"),
    MEDICATION("Medication", "Medikamente"),
    INSULIN("Insulin", "Insulin"),
    BLOOD_SUGAR("Blood sugar", "Blutzucker"),
    PERSONAL_CARE("Personal care", "Körperpflege"),
    PAIN("Pain", "Schmerzen"),
    INHALATION("Inhalation", "Inhalation"),
    TEMPERATURE("Temperature", "Temperatur"),
    OXYGEN("Oxygen", "Sauerstoff"),
    SATURATION("Saturation", "Sättigung"),
    TALK("Talk", "Gespräch");

    fun label(language: Language) = if (language == Language.DE) de else en
}

/** One stop on today's tour. */
data class Visit(
    val id: String,
    val time: String,
    val title: Title,
    val name: String,
    val address: String,
    val durationMinutes: Int,
    val tags: List<CareTag>,
    val status: VisitStatus = VisitStatus.OPEN,
    val report: VisitReport? = null,
) {
    /** "Mrs Müller" / "Frau Müller". */
    fun patient(s: AppStrings): String = "${if (title == Title.MRS) s.mrs else s.mr} $name"

    /** "EM" for "Elke Müller". */
    val initials: String
        get() = name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "?" }
}

/**
 * A sample tour until the tour plan comes from the care service's software (Phase 2). Invented
 * people at invented addresses: no real patient data in the app or its tests.
 */
object DemoTour {
    fun visits(): List<Visit> = listOf(
        Visit("v1", "08:00", Title.MRS, "Novak", "Am Kanal 4, Potsdam", 20, listOf(CareTag.INHALATION, CareTag.TEMPERATURE), VisitStatus.DOCUMENTED),
        Visit("v2", "09:15", Title.MR, "Wagner", "Brandenburger Str. 31, Potsdam", 30, listOf(CareTag.OXYGEN, CareTag.SATURATION), VisitStatus.DOCUMENTED),
        Visit("v3", "10:30", Title.MRS, "Elke Müller", "Lindenstraße 12, Potsdam", 25, listOf(CareTag.WOUND_DRESSING, CareTag.BLOOD_PRESSURE, CareTag.MEDICATION)),
        Visit("v4", "11:15", Title.MR, "Schmidt", "Gutenbergstr. 8, Potsdam", 20, listOf(CareTag.INSULIN, CareTag.BLOOD_SUGAR)),
        Visit("v5", "12:00", Title.MRS, "Yilmaz", "Zeppelinstr. 55, Potsdam", 40, listOf(CareTag.PERSONAL_CARE, CareTag.PAIN)),
        Visit("v6", "13:30", Title.MR, "Becker", "Kastanienallee 2, Potsdam", 25, listOf(CareTag.MEDICATION, CareTag.TALK)),
    )
}
