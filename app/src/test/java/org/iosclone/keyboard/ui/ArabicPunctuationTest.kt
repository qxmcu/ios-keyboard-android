package org.iosclone.keyboard.ui

import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Issue #10: Arabic punctuation ؟ ، ؛ ٪ ٫ ٬ on the Arabic keyboard. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class ArabicPunctuationTest {
    private fun labels(lang: LanguageLayout, mode: KeyboardMode, row: Int, gboard: Boolean = false) =
        KeyboardLayoutFactory.createLayout(lang, mode, gboardSymbols = gboard).rows[row].filter { it.keyType == KeyType.CHARACTER }.map { it.label }

    @Test fun arabicNumberPage() {
        val row3 = labels(LanguageLayout.ARABIC, KeyboardMode.NUMERIC, 2)
        assertEquals(listOf(".", "،", "؟", "!", "'"), row3)
        assertFalse("?" in row3); assertFalse("," in row3)
        val q = KeyboardLayoutFactory.createLayout(LanguageLayout.ARABIC, KeyboardMode.NUMERIC).rows[2].first { it.label == "؟" }
        assertTrue("?" in q.accents && "¿" in q.accents)
        val semi = KeyboardLayoutFactory.createLayout(LanguageLayout.ARABIC, KeyboardMode.NUMERIC).rows[1].first { it.label == ";" }
        assertTrue("؛" in semi.accents)
    }

    @Test fun arabicSymbolPage() {
        val row2 = labels(LanguageLayout.ARABIC, KeyboardMode.SYMBOL, 1)
        assertTrue(row2.containsAll(listOf("٪", "٫", "٬")))
        assertFalse("€" in row2)
        val pct = KeyboardLayoutFactory.createLayout(LanguageLayout.ARABIC, KeyboardMode.SYMBOL).rows[0].first { it.label == "%" }
        assertTrue("٪" in pct.accents)
        assertTrue("؟" in labels(LanguageLayout.ARABIC, KeyboardMode.NUMERIC, 2, gboard = true))
    }

    @Test fun englishPagesUnchanged() {
        assertEquals(listOf(".", ",", "?", "!", "'"), labels(LanguageLayout.QWERTY, KeyboardMode.NUMERIC, 2))
        assertEquals(listOf("_", "\\", "|", "~", "<", ">", "€", "£", "¥", "•"), labels(LanguageLayout.QWERTY, KeyboardMode.SYMBOL, 1))
        assertEquals(listOf("*", "\"", "'", ":", ";", "!", "?"), labels(LanguageLayout.QWERTY, KeyboardMode.NUMERIC, 2, gboard = true))
    }

    @Test fun arabicCommaKeyNextToSpace() {
        val l = KeyboardLayoutFactory.createLayout(LanguageLayout.ARABIC, KeyboardMode.LOWERCASE, showCommaKey = true)
        assertTrue(l.rows.last().any { it.label == "،" })
        val en = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE, showCommaKey = true)
        assertTrue(en.rows.last().any { it.label == "," })
    }

    @Test fun typesArabicQuestionMark() {
        val h = TypingHarness {
            enabledLanguages = listOf(LanguageLayout.ARABIC); activeLanguage = LanguageLayout.ARABIC
        }
        h.settle()
        h.tapType("مرحبا")
        h.tapType("؟")
        assertEquals("مرحبا؟", h.text)
    }
}
