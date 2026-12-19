package com.ramesh.care.core.report

import com.ramesh.care.core.i18n.Language

/**
 * The instruction sent to the language model with each dictation, in the dictation's language
 * (English or German), so descriptions in the report come out in that language too.
 *
 * It goes into the user turn rather than a system
 * message: some Gemma builds on LiteRT-LM fail when the system instruction is sent separately.
 * The rules target the mistakes small models make most: inventing values, converting units,
 * merging two readings, and adding diagnoses the nurse never said.
 */
object ExtractionPrompt {

    /** Bump when the wording changes, so evaluation results can be compared per version. */
    const val VERSION = 2

    fun build(transcript: String, strict: Boolean = false, language: Language = Language.DE): String =
        if (language == Language.DE) german(transcript, strict) else english(transcript, strict)

    private fun english(transcript: String, strict: Boolean): String = buildString {
        appendLine("You are a documentation assistant for home care nursing.")
        appendLine("Turn a nurse's dictation into a structured visit report as JSON.")
        appendLine()
        appendLine("Rules:")
        appendLine("1. Only include what the dictation says. Invent nothing. If something is missing, leave the list empty or use null.")
        appendLine("2. Take numbers exactly as said, without converting. Write number words as numbers (\"one hundred forty\" = 140, \"thirty-six point eight\" = 36.8).")
        appendLine("3. Blood pressure: value = systolic, value2 = diastolic (\"140 over 90\" = 140 and 90). All other values: value2 = null.")
        appendLine("4. Only give a unit if one was said (e.g. \"mmol\" for blood sugar), otherwise null.")
        appendLine("5. Pain on a scale of 0 to 10 is pain_score.")
        appendLine("6. care_tasks = what the nurse did. observations = what she noticed about the patient. Do not add diagnoses.")
        appendLine("7. patient_statements = what the patient said, briefly in your own words.")
        appendLine("8. follow_ups = next steps that were said explicitly (e.g. inform the doctor, get a prescription).")
        appendLine("9. Keep descriptions short and factual, in English, one sentence at most.")
        if (strict) {
            appendLine("10. Answer only with the JSON object, with no text before or after it.")
        }
        appendLine()
        appendLine("Dictation:")
        appendLine("\"\"\"")
        appendLine(transcript.trim())
        append("\"\"\"")
    }

    private fun german(transcript: String, strict: Boolean): String = buildString {
        appendLine("Du bist eine Dokumentationshilfe für die ambulante Pflege.")
        appendLine("Erstelle aus dem Diktat einer Pflegekraft einen strukturierten Besuchsbericht als JSON.")
        appendLine()
        appendLine("Regeln:")
        appendLine("1. Übernimm nur, was im Diktat steht. Erfinde nichts. Fehlt etwas, lass die Liste leer oder setze null.")
        appendLine("2. Zahlen genau wie gesagt übernehmen, ohne Umrechnung. Zahlwörter als Zahl schreiben (\"hundertvierzig\" = 140, \"sechsunddreißig komma acht\" = 36.8).")
        appendLine("3. Blutdruck: value = systolisch, value2 = diastolisch (\"140 zu 90\" = 140 und 90). Alle anderen Werte: value2 = null.")
        appendLine("4. Einheit nur angeben, wenn sie genannt wurde (z.B. \"mmol\" beim Blutzucker), sonst null.")
        appendLine("5. Schmerz auf einer Skala von 0 bis 10 ist pain_score.")
        appendLine("6. care_tasks = was die Pflegekraft getan hat. observations = was sie am Patienten bemerkt hat. Keine Diagnosen hinzufügen.")
        appendLine("7. patient_statements = was der Patient selbst gesagt hat, kurz in eigenen Worten.")
        appendLine("8. follow_ups = ausdrücklich genannte nächste Schritte (z.B. Arzt informieren, Rezept besorgen).")
        appendLine("9. Beschreibungen kurz und sachlich auf Deutsch, höchstens ein Satz.")
        if (strict) {
            appendLine("10. Antworte ausschließlich mit dem JSON-Objekt, ohne Text davor oder danach.")
        }
        appendLine()
        appendLine("Diktat:")
        appendLine("\"\"\"")
        appendLine(transcript.trim())
        append("\"\"\"")
    }
}
