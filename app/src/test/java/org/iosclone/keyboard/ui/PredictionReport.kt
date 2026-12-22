package org.iosclone.keyboard.ui

import org.iosclone.keyboard.dictionary.DictionaryEngine
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Prediction quality on held-out everyday messages (src/test/resources/messages_en.txt):
 * how often the next word is in the bar, and the share of keystrokes the bar saves.
 * Run with -Dpred.report=true (build/prediction-report.txt).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PredictionReport {
    @Test fun report() {
        Assume.assumeTrue(System.getProperty("pred.report") == "true")
        val e = AutocorrectReport.engine()
        val sb = StringBuilder()
        if (System.getProperty("pred.tune") == "true") {
            // Tune on the Tatoeba hold-out (never counted), report on the messages.
            var best = e.predictionTuning; var bestV = -1.0
            for (l3 in listOf(0.9)) for (pp in listOf(3.0, 6.0, 10.0, 20.0, 40.0, 150.0)) {
                e.predictionTuning = best.copy(trigramWeight = l3, personalPrior2 = pp)
                val r = measure(e, holdout, learn = true)
                val v = r.nextRate + r.ksr
                sb.append("  l3=$l3 prior=$pp → $r\n")
                if (v > bestV) { bestV = v; best = e.predictionTuning }
            }
            e.predictionTuning = best
            sb.append("tuned=$best\n")
        }
        if (System.getProperty("pred.tune") == "picked") {
            for (pp in listOf(20.0, 30.0, 40.0, 60.0)) for (pw in listOf(1, 2)) {
                DictionaryEngine.PICKED_WEIGHT = pw
                val t = DictionaryEngine.PredictionTuning(personalPrior2 = pp)
                fun eng() = AutocorrectReport.engine().also { it.predictionTuning = t }
                val m = measure(eng(), sentences, learn = true); val h = measure(eng(), holdout, learn = true)
                val ue = eng(); measure(ue, sentences + holdout, learn = true)
                val r2 = measure(ue, sentences + holdout, learn = true, reset = false)
                sb.append("sweep prior2=$pp picked=$pw | messages learn ${m.nextRate}/${m.ksr} | holdout learn ${h.nextRate}/${h.ksr} | replay ${r2.nextRate}/${r2.ksr}\n")
            }
            DictionaryEngine.PICKED_WEIGHT = 2
        }
        sb.append("Tatoeba hold-out: ${measure(e, holdout)}\n")
        sb.append("Tatoeba hold-out, learning as you type: ${measure(AutocorrectReport.engine(), holdout, learn = true)}\n")
        val r = measure(e)
        sb.append("messages: $r\n")
        sb.append("messages, keyboard learning as you type: ${measure(AutocorrectReport.engine(), sentences, learn = true)}\n")
        // A simulated user (change 3): the messages and the hold-out typed twice; the second pass is measured.
        val replay = sentences + holdout
        for (w in listOf(1, 2)) {
            DictionaryEngine.PICKED_WEIGHT = w
            val ue = AutocorrectReport.engine()
            measure(ue, replay, learn = true)
            sb.append("second pass, bar picks count ${w}×: ${measure(ue, replay, learn = true, reset = false)}\n")
        }
        DictionaryEngine.PICKED_WEIGHT = 2
        sb.append("next-word misses: ${r.misses.take(60)}")
        File("build/prediction-report.txt").writeText(sb.toString())
    }

    class Result(val nextHit: Int, val nextN: Int, val saved: Int, val total: Int, val firstHit: Int, val misses: List<String>) {
        val nextRate get() = nextHit * 1000 / nextN / 10.0
        val ksr get() = saved * 1000 / total / 10.0
        override fun toString() = "next word in bar: $nextRate% (n=$nextN)  middle slot right: ${firstHit * 1000 / nextN / 10.0}%  keystrokes saved: $ksr%"
    }

    companion object {
        val sentences: List<List<String>> by lazy {
            File("src/test/resources/messages_en.txt").readLines().filter { it.isNotBlank() }.map { it.trim().split(' ') }
        }

        /** 300 Tatoeba sentences the build left out (id % 50 == 0). */
        val holdout: List<List<String>> by lazy {
            val f = File("/tmp/tatoeba-holdout.txt")
            if (!f.exists()) emptyList() else f.readLines().filter { it.isNotBlank() }.map { it.trim().split(' ') }
        }

        /** [reset] false keeps what earlier passes learned; a word tapped in the bar is learned as picked. */
        fun measure(e: DictionaryEngine, set: List<List<String>> = sentences, learn: Boolean = false, reset: Boolean = true): Result {
            if (reset) e.resetPersonalForTest()
            var hit = 0; var n = 0; var saved = 0; var total = 0; var first = 0
            val miss = ArrayList<String>()
            for (s in set) for (i in s.indices) {
                val w = s[i]; val prev = s.subList(0, i)
                val next = e.getSuggestions("", prev)
                val slots = listOf(next.leftCandidate, next.centerCandidate, next.rightCandidate).map { it.lowercase() }
                n++
                if (w in slots) hit++ else if (miss.size < 200) miss += "${prev.lastOrNull() ?: "^"}→$w ${slots}"
                if (next.centerCandidate.equals(w, true)) first++
                // Keystrokes: type letters until the word shows up in the bar, then tap it (adds the space).
                total += w.length + 1
                var fromBar = false
                for (k in 0..w.length) {
                    val r = if (k == 0) next else e.getSuggestions(w.substring(0, k), prev)
                    val sl = (if (k == 0) slots else listOf(r.centerCandidate, r.rightCandidate).map { it.lowercase() } +
                        (if (r.isAutocorrectCandidate) emptyList() else listOf(r.leftCandidate.lowercase())))
                    if (k < w.length && w in sl) { saved += w.length + 1 - (k + 1); fromBar = true; break }
                }
                // The keyboard learns each word as it's committed (as on the phone).
                if (learn) e.onWordCommitted(w, previousWords = prev, picked = fromBar)
            }
            return Result(hit, n, saved, total, first, miss)
        }
    }
}
