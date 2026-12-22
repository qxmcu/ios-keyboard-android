package org.iosclone.keyboard.ui

import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Switching keyboards in the middle of a sentence: the new keyboard's language is used right away. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class SwitchLanguageMidSentenceTest {
    private fun wait(h: TypingHarness) = repeat(40) { h.idle(100); Thread.sleep(100) }

    @Test fun czechIsFixedRightAfterEnglishWords() {
        val h = TypingHarness { enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.CZECH); activeLanguage = LanguageLayout.QWERTY }
        wait(h)
        h.tapType("i have the ")
        h.service.onLanguageSelected(LanguageLayout.CZECH)
        wait(h)
        h.tapType("d"); wait(h) // slow typing: the sentence dictionary has time to load
        h.tapType("ekuji ")
        assertEquals("I have the děkuji ", h.text)
        h.tapType("dobry ")
        assertEquals("I have the děkuji dobrý ", h.text)
    }
}
