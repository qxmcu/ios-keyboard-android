package org.iosclone.keyboard.dictionary

/**
 * Languages that build words out of a stem and endings (Armenian, Georgian, Tamil, Telugu …): no
 * list has every form, so a word that splits into a listed stem and a common ending is real and
 * must not be "corrected". The endings are learned from the word list itself.
 */
class WordEndings(private val lexicon: SymSpellLexicon) {
    /** Ending → how much of the stems take it, as ln. */
    private val endings: Map<String, Double>

    init {
        val n = HashMap<String, Int>()
        for (i in 0 until minOf(lexicon.size, 40_000)) {
            val w = lexicon.words[i]
            for (k in 1..LONGEST) if (w.length - k >= STEM && lexicon.contains(w.substring(0, w.length - k))) n.merge(w.substring(w.length - k), 1, Int::plus)
        }
        val all = n.values.sum().coerceAtLeast(1)
        endings = n.filter { it.value >= 25 }.mapValuesTo(HashMap()) { kotlin.math.ln(it.value.toDouble() / all) }
    }

    fun looksReal(word: String): Boolean = likelihood(word, 1.0) != null

    /** ln P(a listed stem) + ln P(its ending), or null when [word] doesn't split into the two. */
    fun likelihood(word: String, lnTotal: Double): Double? {
        var best: Double? = null
        for (k in 1..LONGEST) {
            if (word.length - k < STEM) break
            val e = endings[word.substring(word.length - k)] ?: continue
            val r = lexicon.rankOf(word.substring(0, word.length - k))
            if (r !in 0 until COMMON) continue
            val p = kotlin.math.ln(lexicon.counts[r] + 1.0) - lnTotal + e
            if (best == null || p > best) best = p
        }
        return best
    }

    private companion object {
        const val LONGEST = 5
        const val STEM = 3
        const val COMMON = 40_000
    }
}
