package com.ramesh.care.core.report

/**
 * Finds the numbers in a German dictation, whether recognised as digits ("140", "36,8") or as
 * words ("hundertvierzig", "sechsunddreißig komma acht").
 *
 * Used to check that every value the language model reports was actually said, which catches the
 * most dangerous failure of an extraction model: a plausible number that nobody dictated.
 * Covers 0–9999 and decimals, which is the whole range of vital signs.
 */
object GermanNumbers {

    private val UNITS = mapOf(
        "null" to 0, "ein" to 1, "eins" to 1, "eine" to 1, "einen" to 1, "zwei" to 2, "zwo" to 2, "drei" to 3,
        "vier" to 4, "fünf" to 5, "sechs" to 6, "sieben" to 7, "acht" to 8, "neun" to 9,
    )
    private val TEENS = mapOf(
        "zehn" to 10, "elf" to 11, "zwölf" to 12, "dreizehn" to 13, "vierzehn" to 14, "fünfzehn" to 15,
        "sechzehn" to 16, "siebzehn" to 17, "achtzehn" to 18, "neunzehn" to 19,
    )
    private val TENS = mapOf(
        "zwanzig" to 20, "dreißig" to 30, "vierzig" to 40, "fünfzig" to 50, "sechzig" to 60,
        "siebzig" to 70, "achtzig" to 80, "neunzig" to 90,
    )
    private val DIGIT_NUMBER = Regex("""\d+(?:[.,]\d+)?""")
    private val WORD = Regex("""[\p{L}]+""")
    private val SPOKEN_COMMA = Regex("""(\d+)\s*komma\s*(\d+)""", RegexOption.IGNORE_CASE)

    /** Every number in [text], in order of appearance. */
    fun extract(input: String): List<Double> = extractWithPositions(input).map { it.second }

    /**
     * Every number with the character index where it starts. Indexes refer to [input], except
     * that "36 Komma 8" is shortened to "36,8" first, which only moves numbers after it closer.
     */
    fun extractWithPositions(input: String): List<Pair<Int, Double>> {
        // "36 Komma 8" (digits with the decimal comma spoken) → "36,8"
        val text = SPOKEN_COMMA.replace(input) { "${it.groupValues[1]},${it.groupValues[2]}" }
        val found = mutableListOf<Pair<Int, Double>>()
        DIGIT_NUMBER.findAll(text).forEach { m -> m.value.replace(',', '.').toDoubleOrNull()?.let { found += m.range.first to it } }

        val words = WORD.findAll(text).toList()
        var i = 0
        while (i < words.size) {
            val whole = parseWord(words[i].value)
            if (whole == null) { i++; continue }
            // "sechsunddreißig komma acht" / "siebenunddreißig komma zwei fünf"
            var value = whole.toDouble()
            var next = i + 1
            if (next < words.size && words[next].value.lowercase() == "komma") {
                val decimals = StringBuilder()
                var j = next + 1
                while (j < words.size) {
                    val d = parseWord(words[j].value)
                    if (d == null || d > 9) break
                    decimals.append(d)
                    j++
                }
                if (decimals.isNotEmpty()) {
                    value = "$whole.$decimals".toDouble()
                    next = j
                }
            }
            found += words[i].range.first to value
            i = next
        }
        return found.sortedBy { it.first }
    }

    /** True when [value] is said in [text] (to within [tolerance]). */
    fun mentions(text: String, value: Double, tolerance: Double = 0.001): Boolean =
        extract(text).any { kotlin.math.abs(it - value) <= tolerance }

    /** Value of one German number word such as "hundertvierzig", or null if it is not one. */
    fun parseWord(raw: String): Int? {
        val w = raw.lowercase().replace("ss", "ß").replace("dreisig", "dreißig")
        if (w.isEmpty()) return null
        if (w.contains("tausend")) {
            val head = w.substringBefore("tausend")
            val tail = w.substringAfter("tausend")
            val thousands = if (head.isEmpty()) 1 else below1000(head) ?: return null
            val rest = if (tail.isEmpty()) 0 else below1000(tail) ?: return null
            return thousands * 1000 + rest
        }
        return below1000(w)
    }

    private fun below1000(w: String): Int? {
        if (!w.contains("hundert")) return below100(w)
        val head = w.substringBefore("hundert")
        val tail = w.substringAfter("hundert").removePrefix("und")
        val hundreds = if (head.isEmpty()) 1 else UNITS[head]?.takeIf { it > 0 } ?: return null
        val rest = if (tail.isEmpty()) 0 else below100(tail) ?: return null
        return hundreds * 100 + rest
    }

    private fun below100(w: String): Int? {
        UNITS[w]?.let { return it }
        TEENS[w]?.let { return it }
        TENS[w]?.let { return it }
        val und = w.indexOf("und")
        if (und > 0) {
            val unit = UNITS[w.substring(0, und)]?.takeIf { it > 0 } ?: return null
            val tens = TENS[w.substring(und + 3)] ?: return null
            return tens + unit
        }
        return null
    }
}
