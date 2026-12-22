package org.iosclone.keyboard.ui

import android.view.inputmethod.EditorInfo
import org.iosclone.keyboard.dictionary.TextReplacementManager
import org.iosclone.keyboard.layout.ButtonSpots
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

/** 1.7.0: Text Replacement with symbols (#28), Arabic vowel marks (#29) and the Kazakh letter row (#17). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class IssueFixesTest {
    private fun shortcuts(h: TypingHarness, vararg s: Pair<String, String>) =
        TextReplacementManager(h.service).addAll(s.toList()).also { h.settle() }

    // ------------------------------------------------ Text Replacement

    @Test fun symbolsAndDigitsInShortcuts() {
        val h = TypingHarness(EditorInfo.TYPE_CLASS_TEXT)
        shortcuts(h, "#ad" to "123 Main St", ";aws" to "https://console.aws.example", "@@" to "me@mail.com", "addr2" to "Second Home", ":)" to "🙂")
        for ((typed, want) in listOf("#ad " to "123 Main St ", ";aws " to "https://console.aws.example ", "@@ " to "me@mail.com ",
            "addr2 " to "Second Home ", ":) " to "🙂 ", "(#ad " to "(123 Main St ", "x#ad " to "x#ad ", "#add " to "#add ")) {
            h.field.setText(""); h.service.onFinishInput(); h.ic.finishComposingText()
            h.type(typed)
            assertEquals(typed, want, h.text)
        }
    }

    @Test fun phraseShowsInTheBarAndBackspaceBringsItBack() {
        val h = TypingHarness(EditorInfo.TYPE_CLASS_TEXT)
        shortcuts(h, "#ad" to "123 Main St\nParis 🇫🇷")
        h.type("#ad")
        assertEquals("123 Main St\nParis 🇫🇷", h.suggestions[1])
        h.type(" ")
        assertEquals("123 Main St\nParis 🇫🇷 ", h.text)
        h.type("\b")
        assertEquals("#ad", h.text)
        h.type(" ")
        assertEquals("kept as typed after going back", "#ad ", h.text)
        h.type("#ad ")
        assertEquals("the next one works again", "#ad 123 Main St\nParis 🇫🇷 ", h.text)
    }

    @Test fun plainShortcutsStillWork() {
        val h = TypingHarness()
        h.type("Omw ")
        assertEquals("On my way! ", h.text)
        h.type("\b"); assertEquals("Omw", h.text)
        h.type(" "); assertEquals("Omw ", h.text)
        val off = TypingHarness(EditorInfo.TYPE_CLASS_TEXT) { autocorrectEnabled = false }
        off.type("omw.")
        assertEquals("also with autocorrect off", "On my way!.", off.text)
        val secret = TypingHarness(EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_PASSWORD)
        shortcuts(secret, "#ad" to "123 Main St")
        secret.type("#ad omw ")
        assertEquals("never in passwords", "#ad omw ", secret.text)
    }

    @Test fun ourOwnShortcutFieldKeepsWhatIsTyped() {
        val h = TypingHarness(EditorInfo.TYPE_CLASS_TEXT, privateOptions = org.iosclone.keyboard.service.IOSInputMethodService.AS_TYPED)
        shortcuts(h, "#ad" to "123 Main St")
        h.type("#ad omw helo ")
        assertEquals("#ad omw helo ", h.text)
    }

    @Test fun savedAndReadBack() {
        val h = TypingHarness()
        val m = TextReplacementManager(h.service)
        m.addAll(listOf("#ad" to "a, \"b\"\nc", ";x" to "😀"))
        assertEquals(m.getAllShortcuts(), TextReplacementManager.parse(m.export().toByteArray()).toMap())
        assertEquals(listOf("#ad" to "1 Main St, Paris", "q" to "say \"hi\"\nbye"),
            TextReplacementManager.parse("Shortcut,Phrase\n#ad,1 Main St, Paris\r\nq,\"say \"\"hi\"\"\nbye\"\n".toByteArray()))
        assertEquals(listOf("brb" to "be right back"), TextReplacementManager.parse("brb\tbe right back".toByteArray()))
        assertTrue(TextReplacementManager.parse("{oops".toByteArray()).isEmpty())
        assertEquals("spaces can't be typed as one shortcut", 0, m.addAll(listOf("a b" to "c", " " to "x", "k" to " ")))
    }

    // ------------------------------------------------ Arabic marks

    @Test fun arabicMarksKey() {
        fun bottom(l: LanguageLayout, kind: Int = KeyboardLayoutFactory.FIELD_TEXT) = KeyboardLayoutFactory.createLayout(l, KeyboardMode.LOWERCASE, fieldKind = kind).rows.last()
        val row = bottom(LanguageLayout.ARABIC)
        val k = row.first { it.slotId == ButtonSpots.MARKS }
        assertEquals(KeyType.RETURN, row[row.indexOf(k) + 1].keyType)
        assertEquals("◌\u064B", KeyboardLayoutFactory.shown(k.label))
        assertTrue(k.accents.containsAll(listOf("\u0640", "\u0651", "\u0652", "\u064E", "\u064F", "\u0650", "\u064B", "\u064C", "\u064D")))
        assertTrue(bottom(LanguageLayout.PERSIAN).none { it.slotId == ButtonSpots.MARKS })
        assertTrue(bottom(LanguageLayout.QWERTY).none { it.slotId == ButtonSpots.MARKS })
        assertTrue(bottom(LanguageLayout.ARABIC, KeyboardLayoutFactory.FIELD_URL).none { it.slotId == ButtonSpots.MARKS })
        assertEquals("a", KeyboardLayoutFactory.shown("a"))
    }

    @Test fun wordsWithMarksStayAsTyped() {
        val h = TypingHarness { enabledLanguages = listOf(LanguageLayout.ARABIC); activeLanguage = LanguageLayout.ARABIC }
        h.type("كِتَابٌ ")
        assertEquals("كِتَابٌ ", h.text)
        h.type("شكرًا")
        assertEquals("the word goes on after a mark", "شكرًا", h.suggestions[0])
        h.type(" "); assertEquals("كِتَابٌ شكرًا ", h.text)
        val k = h.keyboard.layout!!.rows.flatten().first { it.slotId == ButtonSpots.MARKS }
        h.tapKey(k)
        assertTrue("only the mark is typed, not the circle", h.text.endsWith(" \u064B"))
    }

    // ------------------------------------------------ Kazakh

    @Test fun kazakhLetterRow() {
        val l = KeyboardLayoutFactory.createLayout(LanguageLayout.KAZAKH, KeyboardMode.LOWERCASE)
        assertEquals("әіңғүұқөһ", l.rows[0].joinToString("") { it.label })
        assertEquals(5, l.rows.size)
        val c = KeyboardLayoutFactory.KAZAKH_COMPACT
        assertTrue(KeyboardLayoutFactory.isValidArrangement(LanguageLayout.KAZAKH, c))
        assertFalse(KeyboardLayoutFactory.isValidArrangement(LanguageLayout.CYRILLIC, c))
        val small = KeyboardLayoutFactory.createLayout(LanguageLayout.KAZAKH, KeyboardMode.LOWERCASE, customRows = c, showNumberRow = true)
        assertEquals(5, small.rows.size)
        val held = small.rows.flatten().flatMap { it.accents }.toSet()
        for (x in "әіңғүұқөһ") assertTrue("$x on hold", x.toString() in held)
        small.measure(1179f, 900f, 3f, 60f)
        assertEquals(small.keyMatrix['а'], small.keyMatrix['ә'])
    }

    @Test fun kazakhTyping() {
        val h = TypingHarness { enabledLanguages = listOf(LanguageLayout.KAZAKH, LanguageLayout.CYRILLIC); activeLanguage = LanguageLayout.KAZAKH }
        h.type("сәлем рахмет ")
        assertEquals("Сәлем рахмет ", h.text)
        h.type("жаксы ")
        assertEquals("Russian к typed for қ", "Сәлем рахмет жақсы ", h.text)
        for ((typed, want) in listOf("қазак " to "қазақ ", "кайда " to "қайда ", "болган " to "болған ", "керек " to "керек ")) {
            h.type(typed); assertTrue("$typed: ${h.text}", h.text.endsWith(" $want"))
        }
        val t = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < t && LanguageLayout.CYRILLIC !in h.service.dictionaryForTest().secondaryLanguagesForTest()) { Thread.sleep(50); h.idle() }
        h.type("спасибо ")
        assertTrue("a Russian word stays", h.text.endsWith("спасибо "))
    }
}
