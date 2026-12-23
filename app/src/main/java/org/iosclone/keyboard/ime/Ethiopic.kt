package org.iosclone.keyboard.ime

/**
 * Amharic and Tigrinya: a letter is a consonant with its vowel (ሰ ሱ ሲ ሳ ሴ ስ ሶ). The keys have the
 * consonants as they sound alone (ስ), and a vowel key right after one gives it its vowel: ስ + አ = ሰ,
 * ል + ኣ = ላ. The same way as the Ge'ez Frontier keyboards for Keyman (MIT), without a new page of keys
 * for every letter. Letters of the block come in rows of eight, in vowel order.
 */
object Ethiopic {
    private const val START = 0x1200
    private const val END = 0x1357
    private const val ALONE = 5
    /** The vowel keys, and the place in a letter's row they stand for. */
    private val VOWELS = mapOf('አ' to 0, 'ኡ' to 1, 'ኢ' to 2, 'ኣ' to 3, 'ኤ' to 4, 'ኦ' to 6, 'ኧ' to 7)

    fun isLetter(c: Char) = c.code in START..END

    /** [before] with the vowel of [key], or null when the key types itself. */
    fun join(before: Char?, key: Char): Char? {
        val v = VOWELS[key] ?: return null
        if (before == null || !isLetter(before) || (before.code - START) % 8 != ALONE) return null
        // A vowel letter carries no second vowel.
        if (before == 'እ') return null
        val c = (before.code - ALONE + v).toChar()
        return c.takeIf { Character.isDefined(it) }
    }

    /** The key for the consonant of [c] (ሰ → ስ): letters of one row are one key apart. */
    fun consonant(c: Char): Char = if (isLetter(c)) (c.code - (c.code - START) % 8 + ALONE).toChar() else c

    /** The keys that type [word]. */
    fun keysOf(word: String): String = buildString {
        for (c in word) {
            val k = consonant(c)
            append(if (c == k || c in VOWELS || k == 'እ') c else k)
            if (c != k && c !in VOWELS && k != 'እ') VOWELS.entries.firstOrNull { it.value == (c.code - START) % 8 }?.let { append(it.key) }
        }
    }

    /** A vowel that changed the letter before it, as its own sign: ስአ typed as two letters is not ሰ. */
    private const val MARKS = '\u2D80'

    /** The keys pressed for [word], one sign each: ሰላም → ስ+ኧ ል+ኣ ም. Slips are compared on these. */
    fun pressed(word: String): String = buildString(word.length * 2) {
        for (c in word) {
            val k = consonant(c)
            if (c == k || c in VOWELS || k == 'እ') append(c) else { append(k); append(MARKS + (c.code - START) % 8) }
        }
    }

    /** The word that [pressed] was made from. */
    fun written(pressed: String): String = buildString(pressed.length) {
        for (c in pressed) if (isMark(c) && isNotEmpty()) setCharAt(length - 1, this[length - 1] - ALONE + (c - MARKS)) else append(c)
    }

    fun isMark(c: Char) = c in MARKS..(MARKS + 7)

    /** The key a sign of [pressed] is on. */
    fun keyOf(c: Char): Char = if (isMark(c)) VOWEL_KEYS[c - MARKS] else c
    private val VOWEL_KEYS = CharArray(8) { v -> VOWELS.entries.firstOrNull { it.value == v }?.key ?: 'እ' }

    /** What [keys] type. */
    fun compose(keys: String): String = buildString {
        for (c in keys) join(lastOrNull(), c)?.let { setCharAt(length - 1, it) } ?: append(c)
    }
}
