package org.iosclone.keyboard.dictionary

/**
 * Languages that build words out of a stem and endings (Armenian, Georgian, Tamil, Telugu …): no
 * list has every form, so a word that splits into a listed stem and a common ending is real and
 * must not be "corrected". The endings are learned from the word list itself.
 */
class WordEndings(private val lexicon: SymSpellLexicon) {
    private val endings: Set<String>

    init {
        val n = HashMap<String, Int>()
        for (i in 0 until minOf(lexicon.size, 40_000)) {
            val w = lexicon.words[i]
            for (k in 1..LONGEST) if (w.length - k >= STEM && lexicon.contains(w.substring(0, w.length - k))) n.merge(w.substring(w.length - k), 1, Int::plus)
        }
        endings = n.filter { it.value >= 25 }.keys.toHashSet()
    }

    fun looksReal(word: String): Boolean =
        (1..LONGEST).any { k -> word.length - k >= STEM && word.substring(word.length - k) in endings && lexicon.rankOf(word.substring(0, word.length - k)) in 0 until COMMON }

    private companion object {
        const val LONGEST = 5
        const val STEM = 3
        const val COMMON = 40_000
    }
}
