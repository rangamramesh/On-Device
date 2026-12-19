package com.ramesh.care.core.report

/**
 * The instruction sent to the language model with each dictation.
 *
 * It is written in German, like the dictations, and goes into the user turn rather than a system
 * message: some Gemma builds on LiteRT-LM fail when the system instruction is sent separately.
 * The rules target the mistakes small models make most: inventing values, converting units,
 * merging two readings, and adding diagnoses the nurse never said.
 */
object ExtractionPrompt {

    /** Bump when the wording changes, so evaluation results can be compared per version. */
    const val VERSION = 1

    fun build(transcript: String, strict: Boolean = false): String = buildString {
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
