package org.iosclone.keyboard.ui

import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Random

/** 1.7.0: words mashed beyond two edits are read as a swipe of their taps. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MashedWordTest {
    companion object {
        fun mashed(seed: Long, n: Int): List<TypoBenchmark.Typo> {
            val l = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE).apply { measure(1179f, 900f, 3f, 60f) }
            val kw = l.rows[0][0].bounds.width()
            val rnd = Random(seed)
            val out = ArrayList<TypoBenchmark.Typo>()
            for (w in TypoBenchmark.sampleWords(rnd, n * 4, minLen = 5)) {
                TypoBenchmark.makeMashed(w, l.keyMatrix, kw, rnd)?.let { out += it }
                if (out.size >= n) break
            }
            return out
        }
    }

    @Test fun mashedWordsAreFixed() {
        val e = AutocorrectReport.engine()
        val s = AutocorrectReport.score(e, mashed(7, 200), touches = true)
        println("mashed: $s\n" + s.misses.joinToString("\n"))
        assertTrue("mashed fixed $s", s.fixed >= s.n * 0.80)
        assertTrue("mashed in the bar $s", s.inBar >= s.n * 0.86)
        assertTrue("mashed wrong fixes $s", s.wrong <= s.n * 0.07)
    }

    @Test fun realWordsAndSlangStayWithTheKeyboardLayout() {
        // The keyboard always passes key positions, which is what turns the rescue on.
        val e = AutocorrectReport.engine()
        val l = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE).apply { measure(1179f, 900f, 3f, 60f) }
        val words = TypoBenchmark.sampleWords(Random(3), 800, 2) + (TypoBenchmark.validUnknown - "omw") + listOf("covid", "zelensky", "brexit", "ozempic")
        val changed = words.filter { w -> e.getSuggestions(w, emptyList(), true, null, l.keyMatrix).let { it.isAutocorrectCandidate && !it.centerCandidate.equals(w, true) } }
        assertTrue("changed: ${changed.map { w -> w + "→" + e.getSuggestions(w, emptyList(), true, null, l.keyMatrix).centerCandidate + " shape=" + e.shapeScoresForTest(w, null, l.keyMatrix).take(3) }}", changed.isEmpty())
    }

    @Test fun aMashedExample() {
        val e = AutocorrectReport.engine()
        val l = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE).apply { measure(1179f, 900f, 3f, 60f) }
        // "beautiful" with two neighbour slips and a doubled tap.
        val r = e.getSuggestions("bwautiifyl", emptyList(), true, null, l.keyMatrix)
        assertTrue("bwautiifyl → ${r.centerCandidate} (${r.isAutocorrectCandidate}) ${e.shapeScoresForTest("bwautiifyl", null, l.keyMatrix).take(4)}", r.centerCandidate == "beautiful")
    }
}
