package com.ramesh.care.core.report

/**
 * Finds numbers spoken as English words in a dictation: "one hundred forty", "a hundred and
 * twenty", "thirty-six point eight", "ninety eight". Digits are found by [GermanNumbers] already
 * (they look the same in both languages), so this only adds the word forms.
 */
object EnglishNumbers {

    private val SMALL = mapOf(
        "zero" to 0, "oh" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7,
        "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14,
        "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19,
    )
    private val TENS = mapOf(
        "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90,
    )
    private val WORD = Regex("""[A-Za-z]+""")

    fun extract(text: String): List<Double> = extractWithPositions(text).map { it.second }

    fun extractWithPositions(text: String): List<Pair<Int, Double>> {
        val words = WORD.findAll(text).map { it.range.first to it.value.lowercase() }.toList()
        val out = mutableListOf<Pair<Int, Double>>()
        var i = 0
        while (i < words.size) {
            val start = i
            var total = 0
            var current = 0
            var any = false
            loop@ while (i < words.size) {
                val w = words[i].second
                when {
                    w in SMALL && w != "oh" -> { current += SMALL.getValue(w); any = true }
                    w in TENS -> { current += TENS.getValue(w); any = true }
                    w == "hundred" && (any || (i > start && words[i - 1].second == "a") || i == start) -> {
                        current = (if (current == 0) 1 else current) * 100; any = true
                    }
                    w == "thousand" && any -> { total += current * 1000; current = 0 }
                    w == "a" && i + 1 < words.size && words[i + 1].second == "hundred" && !any -> Unit
                    w == "and" && any && i + 1 < words.size && (words[i + 1].second in SMALL || words[i + 1].second in TENS) -> Unit
                    else -> break@loop
                }
                i++
            }
            if (!any) { i = start + 1; continue }
            var value = (total + current).toDouble()
            // "thirty-six point eight", "ninety eight point six"
            if (i + 1 < words.size && words[i].second == "point") {
                val digits = StringBuilder()
                var j = i + 1
                while (j < words.size && words[j].second in SMALL && SMALL.getValue(words[j].second) <= 9) {
                    digits.append(SMALL.getValue(words[j].second)); j++
                }
                if (digits.isNotEmpty()) { value = "${total + current}.$digits".toDouble(); i = j }
            }
            out += words[start].first to value
        }
        return out
    }
}
