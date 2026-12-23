package org.iosclone.keyboard.ui

import org.iosclone.keyboard.dictionary.KoreanSpell
import org.iosclone.keyboard.ime.VietnameseInput
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Random

/** 1.7.1: fixes and suggestions in Hindi, Thai, Vietnamese and Korean. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class NewLanguageFixesTest {
    private fun harness(lang: LanguageLayout): TypingHarness {
        val h = TypingHarness { enabledLanguages = listOf(lang); activeLanguage = lang; autoCapitalizationEnabled = false }
        val e = org.iosclone.keyboard.dictionary.DictionaryEngine.shared(h.service)
        val t = System.currentTimeMillis() + 30_000
        while (!(e.isReady && e.currentLanguage == lang && e.lexiconWordsForTest().size > 1000) && System.currentTimeMillis() < t) { Thread.sleep(30); h.idle(10) }
        return h
    }
    private fun bar(h: TypingHarness) = h.strip.visibleSuggestionsForTest()

    @Test fun hindiFixesAndPredicts() {
        val e = MultiLanguageReport.engine(LanguageLayout.HINDI)
        val r = e.getSuggestions("नमस्तै", emptyList(), true)
        assertEquals(r.toString(), "नमस्ते", r.centerCandidate); assertTrue(r.isAutocorrectCandidate)
        for (w in listOf("मैं", "नहीं", "क्या", "धन्यवाद")) assertTrue(w, !e.getSuggestions(w, emptyList(), true).isAutocorrectCandidate)
        assertTrue(e.getSuggestions("", listOf("आप")).centerCandidate.isNotEmpty())
        val h = harness(LanguageLayout.HINDI)
        h.type("नमस्तै "); h.settle()
        assertEquals("नमस्ते ", h.text)
        h.type("\b"); assertEquals("नमस्तै", h.text)
    }

    @Test fun thaiCompletesFixesAndPredicts() {
        val h = harness(LanguageLayout.THAI)
        h.type("ผมไม่รู้จ"); h.settle()
        assertTrue(bar(h).toString(), bar(h).any { it == "รู้จัก" || it == "จัก" })
        h.tap(bar(h).first { it == "รู้จัก" || it == "จัก" }); h.settle()
        assertEquals("ผมไม่รู้จัก", h.text)
        assertTrue("next words", bar(h).any { it.isNotBlank() })
        org.iosclone.keyboard.dictionary.DictionaryEngine.shared(h.service).let { e ->
            assertEquals(listOf("ฉัน", "ไม่", "เข้าใจ"), e.thaiWords("ฉันไม่เข้าใจ"))
            assertEquals("ขอบคุณ", e.thaiFix("ขอยคุณ", null))
            assertEquals(null, e.thaiFix("ขอบคุณมาก", null))
        }
        h.type(" ขอยคุณ "); h.settle()
        assertEquals("ผมไม่รู้จัก ขอบคุณ ", h.text)
        h.type("\b"); assertEquals("ผมไม่รู้จัก ขอยคุณ", h.text)
    }

    @Test fun thaiFixBenchmark() {
        val e = MultiLanguageReport.engine(LanguageLayout.THAI)
        val runs = MultiLanguageReport.heldOut("th").map { it.joinToString("") }.filter { it.length in 6..40 }
        val rows = org.iosclone.keyboard.layout.KeyboardLayoutFactory.baseLetterRows(LanguageLayout.THAI)
        val rnd = Random(5); var ok = 0; var wrong = 0; var changed = 0; var n = 0; val t0 = System.nanoTime()
        for (r in runs) {
            if (e.thaiFix(r, null) != null) changed++
            val i = rnd.nextInt(r.length); val row = rows.firstOrNull { r[i] in it } ?: continue
            val c = row.getOrNull(row.indexOf(r[i]) + 1) ?: continue
            n++
            val f = e.thaiFix(r.replaceRange(i, i + 1, c.toString()), null)
            if (f == r) ok++ else if (f != null) wrong++
        }
        println("thai: fixed ${ok * 100 / n}% wrong ${wrong * 100 / n}% changed $changed/${runs.size} in ${(System.nanoTime() - t0) / 1e6 / (n + runs.size)} ms each")
        assertTrue("fixed $ok/$n", ok >= n * 0.4); assertTrue("wrong $wrong/$n", wrong <= n * 0.1); assertTrue("changed $changed", changed <= runs.size * 0.02)
    }

    @Test fun vietnameseFixesASlip() {
        val h = harness(LanguageLayout.VIETNAMESE)
        h.type("tooi khoobg "); h.settle()
        assertEquals("tôi không ", h.text)
        h.type("\b"); assertEquals("tôi khôbg", h.text)
        h.type(" tooi "); assertEquals("tôi khôbg tôi ", h.text)
        // Real words, English and names stay.
        for (w in listOf("chaof", "nghieeng", "facebook", "iphone", "email", "ok", "thik", "ntn")) {
            val before = h.text; h.type("$w "); h.settle()
            assertEquals(before + (if (w == "chaof") "chào" else if (w == "nghieeng") "nghiêng" else w) + " ", h.text)
        }
        h.type("khong"); h.settle()
        assertTrue(bar(h).toString(), "không" in bar(h))
        h.type(" "); assertTrue("not changed by itself", h.text.endsWith("khong "))
    }

    @Test fun vietnameseFixBenchmark() {
        val e = MultiLanguageReport.engine(LanguageLayout.VIETNAMESE)
        val telex = VietnameseInput.Method.TELEX; val style = VietnameseInput.ToneStyle.MODERN
        val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        val rnd = Random(5); var ok = 0; var wrong = 0; var changed = 0; var n = 0; var words = 0; val t0 = System.nanoTime()
        for (s in MultiLanguageReport.heldOut("vi")) for ((k, w) in s.withIndex()) {
            val raw = VietnameseInput.rawFor(w, telex, style) ?: continue
            words++
            val prev = s.take(k)
            if (e.vietnameseFixes(raw, w, telex, style, prev, null).second) changed++
            if (raw.length < 4) continue
            val i = rnd.nextInt(raw.length); val row = rows.first { raw[i] in it }
            val typed = raw.replaceRange(i, i + 1, (row.getOrNull(row.indexOf(raw[i]) + 1) ?: continue).toString())
            val shown = VietnameseInput.compose(typed, telex, style)
            if (VietnameseInput.isValidSyllable(shown)) continue
            n++
            val (f, sure) = e.vietnameseFixes(typed, shown, telex, style, prev, null)
            if (sure && f[0] == w) ok++ else if (sure) wrong++
        }
        println("vietnamese: fixed ${ok * 100 / n}% wrong ${wrong * 100 / n}% of $n, changed $changed/$words, ${(System.nanoTime() - t0) / 1e6 / (n + words)} ms each")
        assertTrue("fixed $ok/$n", ok >= n * 0.5); assertTrue("wrong $wrong/$n", wrong <= n * 0.15); assertTrue("changed $changed", changed <= words * 0.01)
    }

    /** Letters the first version of these keyboards could not type, and vowel signs typed in two parts. */
    @Test fun bengaliAndSinhalaLetters() {
        val bn = MultiLanguageReport.engine(LanguageLayout.BENGALI)
        for (w in listOf("যদি", "যে", "হ\u09DF", "সময\u09BC")) assertTrue(w, bn.isKnownWord(w) && !bn.getSuggestions(w, emptyList(), true).isAutocorrectCandidate)
        val si = MultiLanguageReport.engine(LanguageLayout.SINHALA)
        assertTrue(si.isKnownWord("පොත") && si.isKnownWord("ප\u0DD9\u0DCFත"))
    }

    @Test fun koreanFixesBeforeEndingsAndTwoSlips() {
        val ks = MultiLanguageReport.engine(LanguageLayout.KOREAN).koreanSpellForTest()!!
        fun slip(w: String, vararg at: Pair<Int, Char>): String { val k = StringBuilder(KoreanSpell.keysOf(w)!!); for ((i, c) in at) k.setCharAt(i, c); return KoreanSpell.compose(k.toString()) }
        assertEquals("감사합니다", ks.fix(slip("감사합니다", 1 to 'ㅓ', 3 to 'ㅎ'), null, 0f).first)
        assertEquals("선생님에게서", ks.fix(slip("선생님에게서", 1 to 'ㅏ'), null, 0f).let { it.first ?: it.second.firstOrNull() })
    }
}
