package org.iosclone.keyboard.ui

import android.view.inputmethod.EditorInfo
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.7.0 (#8, #11): Vietnamese Telex and VNI typed through the real keyboard. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class VietnameseTypingTest {
    private fun harness(inputType: Int = EditorInfo.TYPE_CLASS_TEXT, configure: org.iosclone.keyboard.settings.KeyboardPreferences.() -> Unit = {}) =
        TypingHarness(inputType) {
            enabledLanguages = listOf(LanguageLayout.VIETNAMESE); activeLanguage = LanguageLayout.VIETNAMESE
            autoCapitalizationEnabled = false
            configure()
        }.also { it.forceCase = true; it.settle() }

    @Test fun telexWords() {
        val h = harness()
        h.type(" vieetj nam  ")
        assertTrue("got '${h.text}'", h.text.startsWith(" việt nam"))
    }

    @Test fun sentenceWithPunctuation() {
        val h = harness()
        h.type("Xin chaof, tooi laf Nam")
        h.type(" ")
        assertEquals("Xin chào, tôi là Nam ", h.text)
    }

    @Test fun englishWordStaysAsTyped() {
        val h = harness()
        h.type(" pass ")
        assertEquals(" pass ", h.text)
        h.type("test ")
        assertEquals(" pass test ", h.text)
    }

    @Test fun englishPassthroughOff() {
        val h = harness { viEnglishPassthrough = false }
        h.type("pass ")
        assertEquals("pas ", h.text)
    }

    @Test fun backspaceUndoesTheChangeOnce() {
        val h = harness()
        h.type("vieetj ")
        assertEquals("việt ", h.text)
        h.type("\b")
        assertEquals("vieetj", h.text)
        h.type("\b")
        assertEquals("vieet", h.text)
    }

    @Test fun backspaceWhileComposing() {
        val h = harness()
        h.type("vieetj")
        assertEquals("việt", h.text)
        h.type("\b")
        assertEquals("việt".let { "viêt" }, h.text)
        assertEquals("vieet", h.service.vietRawForTest())
    }

    @Test fun barOffersTheRawKeys() {
        val h = harness()
        h.type("vieetj")
        assertTrue("raw keys in the bar: ${h.suggestions}", h.suggestions.any { it.contains("vieetj") })
        h.tap("vieetj")
        assertEquals("vieetj ", h.text)
        assertEquals("", h.service.vietRawForTest())
    }

    @Test fun urlFieldTypesPlainLetters() {
        val h = harness(EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_URI)
        h.type("vieetj")
        assertEquals("vieetj", h.text)
    }

    @Test fun passwordFieldTypesPlainLetters() {
        val h = harness(EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_PASSWORD)
        h.type("aa")
        assertEquals("aa", h.text)
    }

    @Test fun vniUsesTheNumberRow() {
        val h = harness { viMethod = "vni" }
        assertTrue("number row shown", h.keyboard.layout!!.rows[0].all { it.label.length == 1 && it.label[0].isDigit() })
        h.type("viet65 ")
        assertEquals("việt ", h.text)
        h.type("2026 ")
        assertEquals("việt 2026 ", h.text)
    }

    @Test fun classicTones() {
        val h = harness { viToneStyle = "classic" }
        h.type("hoaf ")
        assertEquals("hòa ", h.text)
    }

    @Test fun layoutAndLongPress() {
        val l = KeyboardLayoutFactory.createLayout(LanguageLayout.VIETNAMESE, KeyboardMode.LOWERCASE)
        val a = l.rows.flatten().first { it.label == "a" }
        assertTrue(a.accents.containsAll(listOf("à", "á", "ả", "ã", "ạ", "ă", "â")))
        assertTrue(l.rows.flatten().first { it.label == "d" }.accents.contains("đ"))
        assertTrue(l.rows.flatten().any { it.keyType == KeyType.SHIFT })
    }
}
