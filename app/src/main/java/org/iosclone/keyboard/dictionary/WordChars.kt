package org.iosclone.keyboard.dictionary

/**
 * A character that belongs to a word: letters, the apostrophe, and the marks that sit on or
 * beside a letter (Tamil and Bengali vowel signs, Arabic vowel marks). Marks aren't "letters"
 * in Unicode, but a word doesn't end at one. The joiner is part of Sinhala and Malayalam words.
 */
fun Char.inWord(): Boolean = isLetter() || this == '\'' || isMark() || this == '\u200D' || this == '\u06FD' || this == '\u06FE'

fun Char.isMark(): Boolean = when (Character.getType(this)) {
    Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt() -> true
    else -> false
}

/** Arabic vowel marks and the lengthening line (tatweel): written for looks or teaching, not spelling. */
object ArabicMarks {
    private fun Char.optional() = this == '\u0640' || this in '\u064B'..'\u0652' || this == '\u0653' || this == '\u0670'
    fun inWord(w: String) = w.any { it.optional() }
    fun strip(w: String) = w.filterNot { it.optional() }
}
