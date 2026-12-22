package org.iosclone.keyboard.ui

import org.iosclone.keyboard.dictionary.DictionaryEngine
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

/** 1.7.0 (#7): Persian keyboard with half-space, Persian digits and Arabic-script punctuation. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class PersianKeyboardTest {
    private fun letters() = KeyboardLayoutFactory.createLayout(LanguageLayout.PERSIAN, KeyboardMode.LOWERCASE)

    @Test fun persianLetters() {
        val keys = letters().rows.flatten().filter { it.keyType == KeyType.CHARACTER }.map { it.label }
        for (c in listOf("پ", "چ", "ژ", "گ", "ی", "ک")) assertTrue(c, c in keys)
        assertFalse("Arabic yeh", "ي" in keys)
        assertFalse("Arabic kaf", "ك" in keys)
        assertTrue("no shift", letters().rows.flatten().none { it.keyType == KeyType.SHIFT })
        assertTrue(letters().rows.flatten().first { it.label == "ی" }.accents.contains("ي"))
    }

    @Test fun halfSpaceKey() {
        val bottom = letters().rows.last()
        val zwnj = bottom.first { it.label == KeyboardLayoutFactory.ZWNJ }
        assertEquals(0x200C, zwnj.code)
        val i = bottom.indexOf(zwnj)
        assertEquals(KeyType.SPACE, bottom[i - 1].keyType)
        assertEquals(KeyType.RETURN, bottom[i + 1].keyType)
        // Not on Arabic or English.
        assertTrue(KeyboardLayoutFactory.createLayout(LanguageLayout.ARABIC, KeyboardMode.LOWERCASE).rows.flatten().none { it.label == KeyboardLayoutFactory.ZWNJ })
    }

    @Test fun persianDigits() {
        val row = KeyboardLayoutFactory.createLayout(LanguageLayout.PERSIAN, KeyboardMode.NUMERIC).rows[0]
        assertEquals("۱۲۳۴۵۶۷۸۹۰", row.joinToString("") { it.label })
        assertTrue(row[0].accents.contains("1"))
        val latin = KeyboardLayoutFactory.createLayout(LanguageLayout.PERSIAN, KeyboardMode.NUMERIC, persianDigits = false).rows[0]
        assertEquals("1234567890", latin.joinToString("") { it.label })
        assertTrue(latin[0].accents.contains("۱"))
        val row3 = KeyboardLayoutFactory.createLayout(LanguageLayout.PERSIAN, KeyboardMode.NUMERIC).rows[2].map { it.label }
        assertTrue("؟" in row3 && "،" in row3)
        val quote = KeyboardLayoutFactory.createLayout(LanguageLayout.PERSIAN, KeyboardMode.NUMERIC).rows[1].first { it.label == "\"" }
        assertTrue(quote.accents.containsAll(listOf("«", "»")))
    }

    @Test fun arabicLettersBecomePersian() {
        assertEquals("کتابی", DictionaryEngine.persianForm("كتابي"))
    }

    private fun harness() = TypingHarness {
        enabledLanguages = listOf(LanguageLayout.PERSIAN); activeLanguage = LanguageLayout.PERSIAN
    }.also { it.settle() }

    @Test fun typesHalfSpace() {
        val h = harness()
        h.tapType("می")
        h.tapKey(h.keyLabeled(KeyboardLayoutFactory.ZWNJ))
        h.tapType("خواهم")
        assertEquals("می\u200Cخواهم", h.text)
    }

    @Test fun typesQuestionMark() {
        val h = harness()
        h.tapType("سلام")
        h.tapType("؟")
        assertEquals("سلام؟", h.text)
    }
}
