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
    private fun telex(raw: String, style: VietnameseInput.ToneStyle = MODERN) = VietnameseInput.compose(raw, TELEX, style, partial = false, english = { it in english })
    private val english = setOf("phone", "with", "hello", "tasks", "google", "windows", "add")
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
        assertEquals("viee", VietnameseInput.compose("viee", TELEX, MODERN, partial = false, english = { true }))
        assertEquals("phone", VietnameseInput.compose("phone", TELEX, MODERN, partial = true))
    }

    // ---- issue #31

    @Test fun aSlipKeepsTheWord() {
        val cases = listOf("dduowcj" to "được", "dduwocj" to "được", "dduocwj" to "được", "duocwjd" to "được", "dduocj" to "đuọc", "vddeef" to "vđề", "chaofg" to "chàog",
            "chaogf" to "chàog", "tieengsk" to "tiếngk", "vieetjh" to "việth", "xinchaof" to "xinchào", "chaofban" to "chàoban",
            "ddawsk" to "đắk", "thuowr" to "thuở", "thuowng" to "thương", "quowr" to "quở", "muaw" to "mưa", "huuw" to "hưu", "ruouwj" to "rượu",
            "chaofz" to "chao", "google" to "google", "add" to "add", "windows" to "windows", "xooong" to "xoong", "ngoeof" to "ngoèo")
        for ((raw, want) in cases) assertEquals("telex $raw", want, telex(raw))
        assertEquals("chàog", vni("chao2g")); assertEquals("win10", vni("win10")); assertEquals("iphone15", vni("iphone15"))
        // On the way there it never jumps back to the raw keys.
        val typed = "dduowcj"
        assertEquals(listOf("d", "đ", "đu", "đuo", "đươ", "đươc", "được"), (1..typed.length).map { VietnameseInput.compose(typed.take(it), TELEX, MODERN, partial = true) })
    }

    @Test fun backspaceTakesTheLastLetter() {
        fun back(raw: String) = VietnameseInput.backspace(raw, TELEX, MODERN)?.let { VietnameseInput.compose(it, TELEX, MODERN, partial = true) }
        for ((raw, want) in listOf("chaofg" to "chào", "chaof" to "chà", "vieetj" to "việ", "dduowcj" to "đượ", "dd" to "", "a" to "", "bossx" to "bos", "VIEETJ" to "VIỆ", "nguowif" to "ngườ"))
            assertEquals(raw, want, back(raw))
    }

    /** Every word of the Vietnamese list, typed in the usual key orders, and taken up again. */
    @Test fun everyVietnameseWord() {
        val words = java.io.File(System.getProperty("packs.dir"), "dictionaries/vi_words.txt").readLines().map { it.substringBefore('\t').lowercase() }
            .flatMap { it.split(' ', '-') }.distinct().filter { VietnameseInput.isValidSyllable(it) }
            .filter { w -> !Regex("u[ơớờởỡợ].").containsMatchIn(w) || w.startsWith("qu") } // "đuợc": misspelled được
        assertTrue("${words.size} syllables", words.size > 3000)
        // The keys by hand: marks after their letter (or w at the end), then the tone.
        fun keys(w: String, lateW: Boolean): Pair<String, String> {
            val out = StringBuilder(); var tone = ""; var late = false
            for (c in java.text.Normalizer.normalize(w, java.text.Normalizer.Form.NFD)) when (c) {
                '\u0301' -> tone = "s"; '\u0300' -> tone = "f"; '\u0309' -> tone = "r"; '\u0303' -> tone = "x"; '\u0323' -> tone = "j"
                '\u0302' -> out.append(out.last()); '\u0306', '\u031B' -> if (lateW) late = true else out.append('w')
                'đ' -> out.append("dd"); 'o' -> out.append(if (out.endsWith("o") && !out.endsWith("oo")) "oo" else "o"); else -> out.append(c)
            }
            return out.toString() + (if (late) "w" else "") to tone
        }
        /** Letters and tone, wherever the tone stands (the list has some misspellings: "qúa"). */
        fun loose(w: String) = keys(w, false)
        val bad = ArrayList<String>(); var exact = 0
        for (w in words) {
            for (late in listOf(false, true)) {
                val (k, tone) = keys(w, late)
                if (late && ("aa" in k || "ee" in k || "oo" in k)) continue
                val got = VietnameseInput.compose(k + tone, TELEX, MODERN)
                if (loose(got) != loose(w)) bad += "$w: $k$tone gives $got"
                if (!late && (got == w || VietnameseInput.compose(k + tone, TELEX, CLASSIC) == w)) {
                    exact++
                    // The word can be taken up again, in both methods.
                    for (m in VietnameseInput.Method.entries) if (VietnameseInput.ToneStyle.entries.none { VietnameseInput.rawFor(w, m, it) != null }) bad += "$w: not taken up in $m"
                }
            }
        }
        assertEquals("${bad.size}: ${bad.take(30)}", 0, bad.size)
        assertTrue("$exact of ${words.size} exact", exact > words.size * 0.88)
    }

    @Test fun sentence() {
        val words = "Xin chaof tooi laf Nam".split(" ").map { telex(it) }
        assertEquals("Xin chào tôi là Nam", words.joinToString(" "))
    }
}
