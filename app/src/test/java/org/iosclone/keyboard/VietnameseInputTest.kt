package org.iosclone.keyboard

import org.iosclone.keyboard.ime.VietnameseInput
import org.iosclone.keyboard.ime.VietnameseInput.Method.TELEX
import org.iosclone.keyboard.ime.VietnameseInput.Method.VNI
import org.iosclone.keyboard.ime.VietnameseInput.ToneStyle.CLASSIC
import org.iosclone.keyboard.ime.VietnameseInput.ToneStyle.MODERN
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VietnameseInputTest {
    private fun telex(raw: String, style: VietnameseInput.ToneStyle = MODERN) = VietnameseInput.compose(raw, TELEX, style)
    private fun vni(raw: String) = VietnameseInput.compose(raw, VNI, MODERN)

    @Test fun telexTable() {
        val cases = listOf(
            "aa" to "â", "as" to "á", "aw" to "ă", "af" to "à", "dd" to "đ", "ar" to "ả", "ee" to "ê", "ax" to "ã",
            "oo" to "ô", "aj" to "ạ", "ow" to "ơ", "asz" to "a", "uw" to "ư", "ass" to "as", "w" to "ư", "aaa" to "aa",
            "aww" to "aw", "ddd" to "dd", "vieetj" to "việt", "vietej" to "việt", "tieengs" to "tiếng", "nguowif" to "người",
            "dduwowngf" to "đường", "quas" to "quá", "gif" to "gì", "giaf" to "già", "muas" to "múa", "khuyur" to "khuỷu",
            "hoaf" to "hoà", "thuys" to "thuý", "Vieetj" to "Việt", "DDaf" to "Đà",
            "phone" to "phone", "with" to "with", "hello" to "hello", "tasks" to "tasks",
        )
        for ((raw, want) in cases) assertEquals("telex $raw", want, telex(raw))
    }

    @Test fun classicTonePlacement() {
        assertEquals("hòa", telex("hoaf", CLASSIC))
        assertEquals("thúy", telex("thuys", CLASSIC))
        assertEquals("múa", telex("muas", CLASSIC))
    }

    @Test fun capitals() {
        assertEquals("VIỆT", telex("VIEETJ"))
        assertEquals("Đường", telex("Dduwowngf"))
    }

    @Test fun vniTable() {
        val cases = listOf("a1" to "á", "a6" to "â", "a8" to "ă", "o7" to "ơ", "d9" to "đ", "viet65" to "việt",
            "nguoi72" to "người", "a11" to "a1", "a10" to "a")
        for ((raw, want) in cases) assertEquals("vni $raw", want, vni(raw))
        assertFalse(VietnameseInput.isComposingKey('1', VNI, wordStarted = false))
        assertTrue(VietnameseInput.isComposingKey('1', VNI, wordStarted = true))
        assertFalse(VietnameseInput.isComposingKey('1', TELEX, wordStarted = true))
        assertTrue(VietnameseInput.isComposingKey('a', VNI, wordStarted = false))
    }

    @Test fun precomposedOutput() {
        val s = telex("vieetj")
        assertEquals(4, s.length)
        assertEquals('\u1EC7', s[2])
    }

    @Test fun syllables() {
        for (w in listOf("việt", "nam", "người", "tiếng", "đường", "khuỷu", "gì", "quá", "xin", "chào")) assertTrue(w, VietnameseInput.isValidSyllable(w))
        for (w in listOf("phone", "hello", "tasks", "cat", "tiê", "with")) assertFalse(w, VietnameseInput.isValidSyllable(w))
    }

    @Test fun partialWordsShowWhileTyping() {
        assertEquals("viê", VietnameseInput.compose("viee", TELEX, MODERN, partial = true))
        assertEquals("viee", VietnameseInput.compose("viee", TELEX, MODERN, partial = false))
        assertEquals("phone", VietnameseInput.compose("phone", TELEX, MODERN, partial = true))
    }

    @Test fun sentence() {
        val words = "Xin chaof tooi laf Nam".split(" ").map { telex(it) }
        assertEquals("Xin chào tôi là Nam", words.joinToString(" "))
    }
}
