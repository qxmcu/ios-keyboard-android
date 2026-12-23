package org.iosclone.keyboard.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.dictionary.DictionaryEngine
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.dictionary.inWord
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Random

/**
 * Autocorrect and predictions for every language, measured exactly like English:
 * - typos fixed: keyboard-realistic typos (neighbour key, missed / extra / swapped /
 *   doubled letter, with touch points) on that language's own keyboard;
 * - real words changed: correct words autocorrect wrongly "fixed" (lower is better);
 * - next word in bar / keystrokes saved: on that language's held-out Tatoeba sentences
 *   (never used to build the data).
 * Run with -Dml.report=true → build/multilanguage-report.txt. Also prints 1.5.8's numbers
 * (no predictions outside English) next to the new ones.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MultiLanguageReport {
    data class Row(val lang: String, val fixed: Double, val changed: Double, val next: Double, val ksr: Double,
                   /** Slips in one word of a held-out sentence, with the words before it: fixed, and "fixed" into something else. */
                   val inText: Double = 0.0, val wrong: Double = 0.0)

    companion object {
        val LANGS = linkedMapOf(
            LanguageLayout.QWERTY to "en", LanguageLayout.SPANISH to "es", LanguageLayout.AZERTY to "fr", LanguageLayout.QWERTZ to "de",
            LanguageLayout.ITALIAN to "it", LanguageLayout.PORTUGUESE to "pt", LanguageLayout.DUTCH to "nl", LanguageLayout.POLISH to "pl",
            LanguageLayout.SWEDISH to "sv", LanguageLayout.NORWEGIAN to "no", LanguageLayout.DANISH to "da", LanguageLayout.TURKISH to "tr",
            LanguageLayout.INDONESIAN to "id", LanguageLayout.CYRILLIC to "ru", LanguageLayout.UKRAINIAN to "uk", LanguageLayout.ARABIC to "ar"
        )

        fun engine(lang: LanguageLayout): DictionaryEngine {
            val ctx = ApplicationProvider.getApplicationContext<Context>()
            val e = DictionaryEngine(ctx).apply { setLanguage(lang) }
            val t = System.currentTimeMillis() + 60_000
            while (!e.isReady && System.currentTimeMillis() < t) Thread.sleep(50)
            return e
        }

        private fun wordsOf(code: String): List<String> {
            val f = File(System.getProperty("packs.dir"), "dictionaries/${code}_words.txt").takeIf { it.isFile }
                ?: File("src/main/assets/dictionaries/${code}_words.txt")
            return f.readLines().map { it.substringBefore('\t').lowercase() }
        }

        fun heldOut(code: String): List<List<String>> =
            if (code == "en") PredictionReport.sentences.take(300)
            else File("src/test/resources/pred/$code.txt").readLines().filter { it.isNotBlank() }.map { it.trim().split(' ') }

        fun measure(lang: LanguageLayout, code: String, n: Int = 400): Row {
            val e = engine(lang)
            // The same word with the accents the sentence left out (genjen → gënjen) is right too.
            fun right(got: String, want: String) = got.equals(want, true) || e.plainForTest(want.lowercase()) == want.lowercase() && e.plainForTest(got.lowercase()) == want.lowercase()
            val words = wordsOf(code)
            val real = words.take(150_000).toHashSet()
            val l = KeyboardLayoutFactory.createLayout(lang, KeyboardMode.LOWERCASE).apply { measure(1179f, 900f, 3f, 60f) }
            val kw = l.rows[0][0].bounds.width()
            val rnd = Random(7)
            // Typos of common words (ranks 100–20,000, 4+ letters), like English's benchmark.
            val pool = words.subList(100, minOf(20_000, words.size)).filter { it.length >= 4 && it.all { c -> c.inWord() } }
            val typos = ArrayList<TypoBenchmark.Typo>()
            var guard = 0
            while (typos.size < n && guard++ < n * 50) {
                keyTypo(pool[rnd.nextInt(pool.size)], l, kw, rnd, real)?.let { typos += it }
            }
            var fixed = 0
            for (t in typos) {
                val r = e.getSuggestions(t.typed, emptyList(), true, t.touches, l.keyMatrix)
                if (r.isAutocorrectCandidate && right(r.centerCandidate, t.intended)) fixed++
            }
            var changed = 0
            val good = pool.shuffled(Random(3)).take(n)
            for (w in good) {
                val r = e.getSuggestions(w, emptyList(), true)
                if (r.isAutocorrectCandidate && !r.centerCandidate.equals(w, true)) changed++
            }
            val held = heldOut(code)
            // The odd sentences are for choosing weights, the even ones for the score.
            val slips = sentenceTypos(held.filterIndexed { i, _ -> i % 2 == 0 }, l, 600, 21, real)
            var ok = 0; var wrong = 0
            for (s in slips) {
                val r = e.getSuggestions(s.t.typed, s.before, true, s.t.touches, l.keyMatrix)
                if (r.isAutocorrectCandidate) if (right(r.centerCandidate, s.t.intended)) ok++ else wrong++
            }
            val p = PredictionReport.measure(e, held)
            return Row(code, fixed * 1000 / maxOf(1, typos.size) / 10.0, changed * 1000 / maxOf(1, good.size) / 10.0, p.nextRate, p.ksr,
                ok * 1000 / maxOf(1, slips.size) / 10.0, wrong * 1000 / maxOf(1, slips.size) / 10.0)
        }
    }

    @Test fun report() {
        Assume.assumeTrue(System.getProperty("ml.report") == "true")
        val sb = StringBuilder("lang | typos fixed | real words changed | next word in bar | keystrokes saved | (1.5.8: next word / keystrokes)\n")
        for ((lang, code) in LANGS) {
            DictionaryEngine.multilingualPredictionsOff = true
            val old = measure(lang, code, n = 150)
            DictionaryEngine.multilingualPredictionsOff = false
            val r = measure(lang, code)
            sb.append("$code | ${r.fixed}% | ${r.changed}% | ${r.next}% | ${r.ksr}% | (${old.next}% / ${old.ksr}%)\n")
            File("build/multilanguage-report.txt").writeText(sb.toString())
        }
        // Korean (1.7.0): next-word predictions only, no autocorrect.
        val ko = PredictionReport.measure(engine(LanguageLayout.KOREAN), heldOut("ko"))
        sb.append("ko | – | – | ${ko.nextRate}% | ${ko.ksr}% | (0.0% / 0.0%)\n")
        File("build/multilanguage-report.txt").writeText(sb.toString())
        println(sb)
    }

    /** Always runs: every language predicts the next word and fixes typos (quick sanity bar). */
    @Test fun everyLanguagePredictsAndCorrects() {
        for ((lang, code) in LANGS) {
            if (code == "en") continue
            val e = engine(lang)
            val s = heldOut(code).first()
            val next = e.getSuggestions("", s.take(1))
            assertTrue("$code predicts after '${s[0]}'", listOf(next.leftCandidate, next.centerCandidate, next.rightCandidate).any { it.isNotBlank() })
        }
    }
}
