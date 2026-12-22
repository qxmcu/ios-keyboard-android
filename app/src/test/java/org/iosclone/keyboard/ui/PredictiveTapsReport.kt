package org.iosclone.keyboard.ui

import org.iosclone.keyboard.dictionary.DictionaryEngine
import org.iosclone.keyboard.dictionary.PredictiveHitResolver
import org.iosclone.keyboard.dictionary.TouchPoint
import org.iosclone.keyboard.layout.KeyboardLayout
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Random

/**
 * Predictive Key Taps (#16), measured: fingers land around each key's centre with a normal
 * spread, on messages and on words the dictionary doesn't know. "letters" = right letter
 * typed, "words" = right word after autocorrect.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PredictiveTapsReport {
    private class Score(val letters: Double, val words: Double)

    private fun run(e: DictionaryEngine, l: KeyboardLayout, sentences: List<List<String>>, spread: Double, weight: Double?, floor: Double = PredictiveHitResolver.FLOOR): Score {
        val rnd = Random(11)
        val kw = l.rows[0][0].bounds.width(); val kh = l.rows[0][0].bounds.height()
        var letters = 0; var right = 0; var words = 0; var good = 0
        for (s in sentences) {
            val before = ArrayList<String>()
            for (w in s) {
                val typed = StringBuilder(); val touches = ArrayList<TouchPoint>()
                for (c in w) {
                    val k = l.keyMatrix[c.lowercaseChar()] ?: continue
                    val x = k.x + (rnd.nextGaussian() * spread * kw).toFloat(); val y = k.y + (rnd.nextGaussian() * spread * 0.8 * kh).toFloat()
                    val key = if (weight == null) l.findKeyAt(x, y) else
                        PredictiveHitResolver.resolve(l, x, y, weight = weight, floor = floor) { e.nextCharProbabilities(typed.toString(), before) }
                    letters++
                    val ch = key?.label?.takeIf { it.length == 1 && it[0].isLetter() }?.get(0) ?: continue
                    if (ch == c.lowercaseChar()) right++
                    typed.append(ch); touches += TouchPoint(ch, x, y)
                }
                words++
                val r = if (typed.isEmpty()) null else e.getSuggestions(typed.toString(), before.takeLast(4), true, touches, l.keyMatrix)
                val out = if (r != null && r.isAutocorrectCandidate) r.centerCandidate else typed.toString()
                if (out.equals(w, true)) good++
                before += w.lowercase()
            }
        }
        return Score(right * 100.0 / letters, good * 100.0 / words)
    }

    private fun board(lang: LanguageLayout) = KeyboardLayoutFactory.createLayout(lang, KeyboardMode.LOWERCASE).apply { measure(1179f, 900f, 3f, 60f) }

    private val names = ("Zelenka Okonkwo Brannigan Tsiolkas Varoufakis Xanthe Quillon Jorvik Mbappe Szymon Thackeray Wojcik Ngozi Kvothe Hrothgar Ixchel " +
        "Drizzt Aelin Rhysand Pokhara Zanzibarian fjordling glorbo skibidi yeet rizzler bruh sksksk goated delulu kubectl nginx grafana qwen zod tmux").lowercase().split(' ').map { listOf(it) }

    @Test fun report() {
        if (System.getProperty("ml.report") != "true") return
        val sb = StringBuilder("language, spread | setting | letters | words | unknown words: letters, words\n")
        for ((lang, code) in listOf(LanguageLayout.QWERTY to "en", LanguageLayout.CYRILLIC to "ru")) {
            val e = MultiLanguageReport.engine(lang); val l = board(lang)
            val text = MultiLanguageReport.heldOut(code).take(70).map { s -> s.map { it.filter { c -> c.isLetter() } }.filter { it.isNotEmpty() } }
            for (spread in listOf(0.22, 0.3)) for ((w, f) in listOf<Pair<Double?, Double>>(null to 0.0, 0.3 to 0.01, 0.5 to 0.01, 0.5 to 0.001, 0.8 to 0.01, 1.0 to 0.0001)) {
                val a = run(e, l, text, spread, w, f); val b = if (code == "en") run(e, l, names, spread, w, f) else Score(0.0, 0.0)
                sb.append("%s %.2f | %s | %.1f | %.1f | %.1f, %.1f\n".format(code, spread, if (w == null) "off" else "$w/$f", a.letters, a.words, b.letters, b.words))
                File("build/predictive-taps.txt").writeText(sb.toString())
            }
        }
    }

    /** Always runs: more right letters and words with it, and unknown words are not worse than a little. */
    @Test fun helpsWithoutForcingWords() {
        val e = MultiLanguageReport.engine(LanguageLayout.QWERTY); val l = board(LanguageLayout.QWERTY)
        val text = MultiLanguageReport.heldOut("en").take(25).map { s -> s.map { it.filter { c -> c.isLetter() } }.filter { it.isNotEmpty() } }
        val off = run(e, l, text, 0.28, null); val on = run(e, l, text, 0.28, PredictiveHitResolver.WEIGHT)
        assertTrue("letters ${off.letters} → ${on.letters}", on.letters > off.letters)
        assertTrue("words ${off.words} → ${on.words}", on.words >= off.words)
        val offN = run(e, l, names, 0.2, null); val onN = run(e, l, names, 0.2, PredictiveHitResolver.WEIGHT)
        assertTrue("unknown words ${offN.letters} → ${onN.letters}", onN.letters >= offN.letters - 2.0)
    }

    /** A finger on the middle of a key always types that key, whatever the word. */
    @Test fun theMiddleOfAKeyIsThatKey() {
        for (lang in listOf(LanguageLayout.QWERTY, LanguageLayout.CYRILLIC, LanguageLayout.KAZAKH)) {
            val l = board(lang)
            for (k in l.rows.flatten()) for (dx in listOf(-0.25f, 0f, 0.25f)) {
                val x = k.bounds.centerX() + dx * k.bounds.width()
                val hit = PredictiveHitResolver.resolve(l, x, k.bounds.centerY()) { l.keyMatrix.keys.associateWith { c -> if (c == k.label[0].lowercaseChar()) 0.0 else 1.0 / 25 } }
                assertTrue("${k.label} $dx", hit === k)
            }
        }
    }
}
