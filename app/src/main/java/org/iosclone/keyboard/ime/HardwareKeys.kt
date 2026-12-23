package org.iosclone.keyboard.ime

import android.view.KeyCharacterMap
import android.view.KeyEvent
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout

/**
 * Turns the keys of a real (Bluetooth / USB) keyboard into the letters of the language being typed.
 * Dead keys join the next letter (´ + e = é). A Latin keyboard types other scripts by position:
 * the key where Q is types the first key of the first letter row (й, ㅂ, ض).
 */
class HardwareKeys {
    private var dead = 0
    private var cached: Pair<LanguageLayout, Boolean>? = null
    private var rows: List<List<String>> = emptyList()

    fun reset() { dead = 0 }

    /** What [event] types: null = not a typing key, "" = a dead key waiting for its letter. */
    fun text(event: KeyEvent, language: LanguageLayout): String? {
        val code = event.unicodeChar
        if (code == 0) return null
        if (code and KeyCharacterMap.COMBINING_ACCENT != 0) {
            dead = code and KeyCharacterMap.COMBINING_ACCENT_MASK
            return ""
        }
        val joined = if (dead != 0) KeyCharacterMap.getDeadChar(dead, code) else 0
        val before = dead; dead = 0
        if (joined != 0) return String(Character.toChars(joined))
        if (code < 32) return null
        val own = String(Character.toChars(code))
        // The accent and the letter don't join: both are typed.
        if (before != 0) return String(Character.toChars(before)) + own
        return byPosition(own, event.isShiftPressed, language) ?: own
    }

    /** The letter of [language] at the same place, when the real keyboard types Latin and it doesn't. */
    fun byPosition(typed: String, shift: Boolean, language: LanguageLayout): String? {
        if (language.isLatin || typed.length != 1 || typed[0].code > 126) return null
        val c = typed[0].lowercaseChar()
        val row = PLACES.indexOfFirst { c in it }
        if (row < 0) return null
        val letters = letterRows(language, shift)
        if (letters.size < 3 || letters.any { r -> typed.lowercase() in r && typed[0].isLetter() }) return null
        return letters.takeLast(3)[row].getOrNull(PLACES[row].indexOf(c))
    }

    private fun letterRows(language: LanguageLayout, shift: Boolean): List<List<String>> {
        if (cached == language to shift) return rows
        val l = KeyboardLayoutFactory.createLayout(language, if (shift) KeyboardMode.UPPERCASE else KeyboardMode.LOWERCASE)
        rows = l.rows.dropLast(1).map { r -> r.filter { it.keyType == KeyType.CHARACTER }.map { it.label } }.filter { it.isNotEmpty() }
        cached = language to shift
        return rows
    }

    private companion object {
        val PLACES = listOf("qwertyuiop[]", "asdfghjkl;'", "zxcvbnm,.")
    }
}
