package org.iosclone.keyboard.ui

import org.iosclone.keyboard.ime.Ethiopic
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.7.2: Amharic and Tigrinya letters from a consonant key and a vowel key. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EthiopicTest {
    @Test fun joinsConsonantAndVowel() {
        assertEquals('ሰ', Ethiopic.join('ስ', 'አ'))
        assertEquals('ላ', Ethiopic.join('ል', 'ኣ'))
        assertEquals('ቆ', Ethiopic.join('ቅ', 'ኦ'))
        assertNull(Ethiopic.join('ሰ', 'አ')); assertNull(Ethiopic.join(null, 'አ')); assertNull(Ethiopic.join('ስ', 'ም'))
        for (w in listOf("ሰላም", "አማርኛ", "ኢትዮጵያ", "እንዴት", "ነህ", "ትግርኛ")) assertEquals(w, Ethiopic.compose(Ethiopic.keysOf(w)))
    }

    @Test fun typedOnTheKeyboard() {
        val h = TypingHarness { enabledLanguages = listOf(LanguageLayout.AMHARIC); activeLanguage = LanguageLayout.AMHARIC; autocorrectEnabled = false }
        h.type("ስአልኣም "); h.settle()
        assertEquals("ሰላም ", h.text)
        h.type("ኢትዮጵኣ"); assertEquals("ሰላም ኢትዮጳ", h.text)
        h.type("\b"); assertEquals("ሰላም ኢትዮ", h.text)
    }
}
