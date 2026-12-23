package org.iosclone.keyboard.ui

import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Every letter of a language's common words must be on a key or in a key's accent bar. */
class AlphabetCoverageTest {
    private val files = mapOf(
        LanguageLayout.QWERTY to "en", LanguageLayout.SPANISH to "es", LanguageLayout.AZERTY to "fr", LanguageLayout.QWERTZ to "de",
        LanguageLayout.CYRILLIC to "ru", LanguageLayout.ITALIAN to "it", LanguageLayout.PORTUGUESE to "pt", LanguageLayout.DUTCH to "nl",
        LanguageLayout.POLISH to "pl", LanguageLayout.SWEDISH to "sv", LanguageLayout.NORWEGIAN to "no", LanguageLayout.DANISH to "da",
        LanguageLayout.TURKISH to "tr", LanguageLayout.INDONESIAN to "id", LanguageLayout.UKRAINIAN to "uk",
        LanguageLayout.HINDI to "hi", LanguageLayout.THAI to "th", LanguageLayout.PERSIAN to "fa"
    ) + org.iosclone.keyboard.layout.ImportedLayouts.specs.mapValues { it.value.code }

    /** Arabic, Hindi, Thai, Korean have no word list: check their full alphabets. */
    private val alphabets = mapOf(
        LanguageLayout.ARABIC to "ابتثجحخدذرزسشصضطظعغفقكلمنهويءآأإؤئةى",
        LanguageLayout.THAI to "กขฃคฅฆงจฉชซฌญฎฏฐฑฒณดตถทธนบปผฝพฟภมยรลวศษสหฬอฮะัาำิีึืุูเแโใไ่้๊๋็์",
        LanguageLayout.KOREAN to "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎㅏㅐㅑㅒㅓㅔㅕㅖㅗㅛㅜㅠㅡㅣ",
        LanguageLayout.HINDI to "अआइईउऊऋएऐओऔकखगघङचछजझञटठडढणतथदधनपफबभमयरलवशषसहािीुूृेैोौंःँ्",
        LanguageLayout.CYRILLIC to "абвгдеёжзийклмнопрстуфхцчшщъыьэюя",
        LanguageLayout.UKRAINIAN to "абвгґдеєжзиіїйклмнопрстуфхцчшщьюя"
    )

    private fun typeable(lang: LanguageLayout): Set<String> {
        val out = HashSet<String>()
        for (mode in listOf(KeyboardMode.LOWERCASE, KeyboardMode.UPPERCASE)) {
            for (k in KeyboardLayoutFactory.createLayout(lang, mode).rows.flatten()) {
                out += k.label; out += k.label.lowercase(); out += k.accents; out += k.accents.map { it.lowercase() }
            }
        }
        return out
    }

    @Test fun everyLetterCanBeTyped() {
        val missing = ArrayList<String>()
        for ((lang, code) in files) {
            // Words of this language's script only (subtitle lists contain some English, and Russian in Ukrainian).
            val cyr = lang.isCyrillic
            val src = File(System.getProperty("packs.dir"), "dictionaries/${code}_words.txt").takeIf { it.isFile } ?: File("src/main/assets/dictionaries/${code}_words.txt")
            if (!src.isFile) { missing += "$lang: no word list"; continue }
            // A 1.7.0 keyboard: only words written in that keyboard's script.
            val script = org.iosclone.keyboard.layout.ImportedLayouts.specs[lang]?.let { Character.UnicodeScript.of(it.rows.joinToString("").first { c -> c.isLetter() }.code) }
            val chars = src.readLines().take(3000)
                .map { it.substringBefore('\t') }
                .filter { w -> script == null || w.filter { it.isLetter() }.all { Character.UnicodeScript.of(it.code) == script } }
                .filter { w -> if (cyr) w.all { it in '\u0400'..'\u04FF' } else w.none { it in '\u0400'..'\u04FF' } }
                .filter { w -> lang != LanguageLayout.UKRAINIAN || w.none { it in "ъыэё" } }
                .filter { w -> lang != LanguageLayout.CYRILLIC || w.all { it in "абвгдеёжзийклмнопрстуфхцчшщъыьэюя-" } }
                .flatMap { it.filter { c -> c.isLetter() && c != 'ـ' || c in '\u0900'..'\u0DFF' }.map { c -> c.toString() } }.toSet()
            val ok = if (lang.isEthiopic) typeable(lang) + (typeable(lang).filter { it.length == 1 }.flatMap { k -> "አኡኢኣኤኦኧ".mapNotNull { org.iosclone.keyboard.ime.Ethiopic.join(k[0], it)?.toString() } }) else typeable(lang)
            // Vowel signs can also be typed in their parts.
            fun parts(c: String) = java.text.Normalizer.normalize(c, java.text.Normalizer.Form.NFD).let { d -> d.length > 1 && d.all { it.toString() in ok } }
            val miss = chars.filter { it !in ok && it.lowercase() !in ok && !parts(it) }
            if (miss.isNotEmpty()) missing += "$lang: ${miss.sorted().joinToString("")}"
        }
        for ((lang, abc) in alphabets) {
            val ok = typeable(lang)
            val miss = abc.map { it.toString() }.filter { it !in ok }
            if (miss.isNotEmpty()) missing += "$lang: ${miss.joinToString("")}"
        }
        assertTrue(missing.joinToString("\n"), missing.isEmpty())
    }
}
