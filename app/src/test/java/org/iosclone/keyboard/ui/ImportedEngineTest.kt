package org.iosclone.keyboard.ui

import org.iosclone.keyboard.layout.ImportedLayouts
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Every keyboard added in 1.7.0 has words: it completes words, keeps real words and predicts the next one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImportedEngineTest {
    @Test fun everyNewLanguageCompletesAndPredicts() {
        val misses = ArrayList<String>()
        for ((lang, spec) in ImportedLayouts.specs) {
            val f = File(System.getProperty("packs.dir"), "dictionaries/${spec.code}_words.txt")
            if (!f.isFile) { misses += "${spec.code}: no word list"; continue }
            val words = f.readLines().map { it.substringBefore('\t') }
            val e = MultiLanguageReport.engine(lang)
            assertTrue("${spec.code} ready", e.isReady)
            // A real common word stays as typed.
            val w = words.take(300).filter { it.length in 4..9 }.first()
            val keep = e.getSuggestions(w, emptyList(), true)
            if (keep.isAutocorrectCandidate && !keep.centerCandidate.equals(w, true)) misses += "${spec.code}: '$w' changed to '${keep.centerCandidate}'"
            // Typing the start of a longer common word offers that word.
            val long = words.take(500).firstOrNull { it.length >= 7 } ?: continue
            val part = e.getSuggestions(long.take(long.length - 2), emptyList(), true)
            val bar = listOf(part.leftCandidate, part.centerCandidate, part.rightCandidate)
            if (bar.none { it.equals(long, true) } && !(long.dropLast(2) + (part.inlinePrediction ?: "")).equals(long, true))
                misses += "${spec.code}: '${long.dropLast(2)}' does not offer '$long' ($bar)"
            // After a word, the bar shows a next word.
            val top = words.take(200).toSet()
            val first = File("src/test/resources/pred/${spec.code}.txt").takeIf { it.isFile }?.readLines()
                ?.map { it.trim().split(' ').first() }?.firstOrNull { it.lowercase() in top } ?: words[0]
            val next = e.getSuggestions("", listOf(first))
            if (listOf(next.leftCandidate, next.centerCandidate, next.rightCandidate).all { it.isBlank() }) misses += "${spec.code}: nothing after '$first'"
        }
        assertTrue(misses.joinToString("\n"), misses.isEmpty())
    }
}
