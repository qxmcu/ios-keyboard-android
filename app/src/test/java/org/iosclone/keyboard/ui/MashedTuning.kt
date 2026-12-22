package org.iosclone.keyboard.ui

import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Tuning aid for the shape rescue (run with -Dac.tune=true): margins of right vs wrong top words. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MashedTuning {
    @Test fun tune() {
        Assume.assumeTrue(System.getProperty("ac.tune") == "true")
        val e = AutocorrectReport.engine()
        val l = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE).apply { measure(1179f, 900f, 3f, 60f) }
        val sb = StringBuilder()
        fun rows(name: String, set: List<Pair<String, String?>>, touches: List<List<org.iosclone.keyboard.dictionary.TouchPoint>?>) {
            val kw = l.rows[0][0].bounds.width()
            data class R(val ok: Boolean, val m: Double, val slip: Double)
            val rs = ArrayList<R>()
            for ((i, p) in set.withIndex()) {
                val s = e.shapeScoresForTest(p.first, touches[i], l.keyMatrix)
                for (slipMax in listOf(9.0)) {}
                val first = s.firstOrNull() ?: continue
                val m = if (s.size >= 2) s[0].second - s[1].second else 99.0
                rs += R(p.second != null && first.first == p.second, m, e.slipCost(p.first, first.first, l.keyMatrix, kw))
            }
            sb.append("$name n=${set.size} top1=${rs.count { it.ok }}\n")
            for (sl in listOf(1.0, 1.3, 1.6, 2.0, 99.0)) for (t in listOf(0.0, 1.0, 2.0, 3.0))
                sb.append("  slip<=$sl margin>$t right=${rs.count { it.ok && it.slip <= sl && it.m > t }} wrong=${rs.count { !it.ok && it.slip <= sl && it.m > t }}\n")
        }
        val mashed = MashedWordTest.mashed(7, 200)
        rows("mashed", mashed.map { it.typed to it.intended }, mashed.map { it.touches })
        val typos = AutocorrectReport.typos(21, 600).filter { it.typed.length >= 5 }
        rows("typos5+", typos.map { it.typed to it.intended }, typos.map { it.touches })
        val slang = TypoBenchmark.validUnknown.filter { it.length >= 5 }
        rows("slang", slang.map { it to null }, slang.map { null })
        val kw0 = l.rows[0][0].bounds.width()
        for (w in slang) { val r = e.getSuggestions(w); val s0 = e.shapeScoresForTest(w, null, l.keyMatrix).take(2)
            sb.append("$w known=${r.isExactMatch} -> ${s0.map { it.first + ":%.1f".format(it.second) }} slip=${s0.firstOrNull()?.let { "%.2f".format(e.slipCost(w, it.first, l.keyMatrix, kw0)) }}\n") }
        val ty = AutocorrectReport.typos(21, 600); val sp = AutocorrectReport.splitTypos(5, 150)
        for ((m, ms) in listOf(1.0 to -3.0, 1.5 to -3.0, 2.0 to -3.0, 2.5 to -3.0)) { val sl = 1.6
            org.iosclone.keyboard.dictionary.DictionaryEngine.RESCUE_MIN_SCORE = ms
            org.iosclone.keyboard.dictionary.DictionaryEngine.RESCUE_MARGIN = m
            org.iosclone.keyboard.dictionary.DictionaryEngine.RESCUE_MAX_SLIP = sl
            if (m == 2.0) sb.append("SPLITMISS " + AutocorrectReport.score(e, sp, true).misses.filter { !it.contains("(kept)") } + "\n")
            sb.append("margin=$m min=$ms mashed ${AutocorrectReport.score(e, mashed, true)} | typos ${AutocorrectReport.score(e, ty, true)} | split ${AutocorrectReport.score(e, sp, true)}\n")
        }
        org.iosclone.keyboard.dictionary.DictionaryEngine.RESCUE_MARGIN = 2.0
        org.iosclone.keyboard.dictionary.DictionaryEngine.RESCUE_MAX_SLIP = 1.6
        org.iosclone.keyboard.dictionary.DictionaryEngine.RESCUE_MIN_SCORE = -3.0
        // Two tiers: margin 2 for any slip pattern, a lower margin for clean ones.
        for (lm in listOf(0.5, 1.0, 1.5)) for (ls in listOf(0.5, 0.8, 1.0, 1.2)) {
            org.iosclone.keyboard.dictionary.DictionaryEngine.RESCUE_LOW_MARGIN = lm
            org.iosclone.keyboard.dictionary.DictionaryEngine.RESCUE_LOW_SLIP = ls
            sb.append("low margin=$lm slip<=$ls mashed ${AutocorrectReport.score(e, mashed, true)} | typos ${AutocorrectReport.score(e, ty, true)} | split ${AutocorrectReport.score(e, sp, true)}\n")
        }
        org.iosclone.keyboard.dictionary.DictionaryEngine.RESCUE_LOW_MARGIN = 2.0
        org.iosclone.keyboard.dictionary.DictionaryEngine.RESCUE_LOW_SLIP = 0.0
        val words = TypoBenchmark.sampleWords(java.util.Random(3), 800, 2) + TypoBenchmark.validUnknown + listOf("covid", "zelensky", "brexit", "ozempic")
        sb.append("SLANG@default " + words.filter { w -> e.getSuggestions(w, emptyList(), true, null, l.keyMatrix).let { it.isAutocorrectCandidate && !it.centerCandidate.equals(w, true) } } + "\n")
        File("build/mashed-tuning.txt").writeText(sb.toString())
    }

    /** Sweep for the tap scoring (-Dac.tune=tap): app/build/mashed-tap.txt. Tuned on seed 11, checked on seed 7. */
    @Test fun tap() {
        Assume.assumeTrue(System.getProperty("ac.tune") == "tap")
        val e = AutocorrectReport.engine()
        val D = org.iosclone.keyboard.dictionary.DictionaryEngine
        val tune = MashedWordTest.mashed(11, 300); val check = MashedWordTest.mashed(7, 200)
        val typos = AutocorrectReport.typos(21, 600)
        val sb = StringBuilder()
        sb.append("off: tune ${AutocorrectReport.score(e, tune, true)} check ${AutocorrectReport.score(e, check, true)}\n")
        for (pool in listOf(12)) for (lam in listOf(1.0, 1.5, 2.0)) for (sig in listOf(0.55, 0.7, 0.85)) for (dbl in listOf(0.8)) {
            D.RESCUE_POOL = pool; D.TAP_LAMBDA = lam; D.TAP_SIGMA = sig; D.TAP_DOUBLE = dbl
            for (mg in listOf(2.0, 3.0, 4.0)) {
                D.TAP_MARGIN = mg
                sb.append("pool=$pool lam=$lam sig=$sig dbl=$dbl margin=$mg tune ${AutocorrectReport.score(e, tune, true)} check ${AutocorrectReport.score(e, check, true)}\n")
            }
        }
        File("build/mashed-tap.txt").writeText(sb.toString())
    }
}
