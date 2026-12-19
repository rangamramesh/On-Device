package com.ramesh.care.core.eval

/**
 * Word error rate of a speech model's output against what was really said:
 * (substitutions + deletions + insertions) / words in the reference.
 *
 * Both texts are normalised first (lower case, no punctuation, "ß" kept), so a model is not
 * punished for capitalisation or commas, which don't change the report.
 */
object WordErrorRate {

    data class Result(val errors: Int, val referenceWords: Int) {
        val rate: Double get() = if (referenceWords == 0) (if (errors == 0) 0.0 else 1.0) else errors.toDouble() / referenceWords

        operator fun plus(other: Result) = Result(errors + other.errors, referenceWords + other.referenceWords)
    }

    fun compute(reference: String, hypothesis: String): Result {
        val ref = normalise(reference)
        val hyp = normalise(hypothesis)
        return Result(editDistance(ref, hyp), ref.size)
    }

    fun normalise(text: String): List<String> =
        text.lowercase()
            .replace(Regex("""(\d)[.,](\d)"""), "$1komma$2") // keep "36,8" one token
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()
            .split(' ')
            .filter { it.isNotEmpty() }

    private fun editDistance(a: List<String>, b: List<String>): Int {
        var prev = IntArray(b.size + 1) { it }
        var cur = IntArray(b.size + 1)
        for (i in 1..a.size) {
            cur[0] = i
            for (j in 1..b.size) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.size]
    }
}
