package org.iosclone.keyboard.ui

import org.iosclone.keyboard.dictionary.inWord
import org.iosclone.keyboard.layout.*
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
abstract class TypoDiag(private vararg val codes: String) {
    @Test fun report() {
        Assume.assumeTrue(System.getProperty("ml.report") == "true")
        val all = ImportedLayouts.specs.map { it.key to it.value.code } + MultiLanguageReport.LANGS.toList() + listOf(LanguageLayout.HINDI to "hi", LanguageLayout.PERSIAN to "fa")
        for ((lang, code) in all.filter { it.second in codes }.distinctBy { it.second }) {
            val e = MultiLanguageReport.engine(lang)
            val words = e.lexiconWordsForTest()
            val rank = HashMap<String, Int>(); words.forEachIndexed { i, w -> rank[w] = i }
            val f = File(System.getProperty("packs.dir"), "dictionaries/${code}_words.txt").takeIf { it.isFile } ?: File("src/main/assets/dictionaries/${code}_words.txt")
            val list = f.readLines().map { it.substringBefore('\t').lowercase() }
            val real = list.take(150_000).toHashSet()
            val l = KeyboardLayoutFactory.createLayout(lang, KeyboardMode.LOWERCASE).apply { measure(1179f, 900f, 3f, 60f) }
            val kw = l.rows[0][0].bounds.width(); val rnd = Random(41)
            val pool = list.subList(100, minOf(20_000, list.size)).filter { it.length >= 4 && it.all { c -> c.inWord() } }
            val typos = ArrayList<TypoBenchmark.Typo>(); var g = 0
            while (typos.size < 600 && g++ < 30000) TypoBenchmark.makeTypo(pool[rnd.nextInt(pool.size)], l.keyMatrix, kw, rnd, real = real)?.let { typos += it }
            e.debugScores = true
            var ok = 0; val why = java.util.TreeMap<String, Int>(); val ex = HashMap<String, MutableList<String>>()
            for (t in typos) {
                e.lastDebug = ""
                val r = e.getSuggestions(t.typed, emptyList(), true, t.touches, l.keyMatrix)
                val c = r.centerCandidate
                val y = when {
                    r.isAutocorrectCandidate && c.equals(t.intended, true) -> { ok++; continue }
                    e.isKnownWord(t.typed) -> "known"
                    r.isAutocorrectCandidate -> "wrong"
                    c.equals(t.intended, true) || r.rightCandidate.equals(t.intended, true) -> "unsure"
                    else -> "missed"
                } + ":" + t.kind
                why.merge(y, 1, Int::plus)
                ex.getOrPut(y.substringBefore(':')) { ArrayList() }.let { if (it.size < 14) it += "${t.typed}→${t.intended}(got $c; typed#${rank[t.typed]} want#${rank[t.intended]}) ${e.lastDebug}" }
            }
            var ch = 0; var tot = 0; val chx = ArrayList<String>(); var unk = 0
            for (s in MultiLanguageReport.heldOut(code).take(300)) for (i in s.indices) {
                val w = s[i]; if (w.length < 2) continue; tot++
                val known = e.isKnownWord(w); if (!known) unk++
                val r = e.getSuggestions(w, s.take(i), true)
                if (r.isAutocorrectCandidate && !r.centerCandidate.equals(w, true)) { ch++; if (chx.size < 12) chx += "$w→${r.centerCandidate}" }
            }
            var rare = 0; var rareCh = 0; val rx = ArrayList<String>()
            val rp = list.subList(minOf(20_000, list.size / 2), minOf(100_000, list.size)).filter { it.length >= 4 && it.all { c -> c.inWord() } }
            for (w in rp.shuffled(Random(5)).take(500)) {
                e.hiddenForTest = w; rare++
                val r = e.getSuggestions(w, emptyList(), true)
                if (r.isAutocorrectCandidate && !r.centerCandidate.equals(w, true)) { rareCh++; if (rx.size < 10) rx += "$w→${r.centerCandidate}" }
            }
            e.hiddenForTest = null
            println("DIAG $code rareunknown changed ${"%.1f".format(rareCh * 100.0 / rare)}% $rx")
            println("DIAG $code size ${words.size}/${list.size} fixed ${"%.1f".format(ok * 100.0 / typos.size)}% of ${typos.size}; held words changed $ch of $tot, unknown $unk $chx\nDIAG $code $why")
            for ((k, v) in ex) for (x in v) println("DIAG $code $k $x")
        }
    }
}
class TypoDiag1 : TypoDiag("si", "ur", "hi", "el", "he")
class TypoDiag2 : TypoDiag("ar", "ka", "bn", "sk", "lv")
class TypoDiag3 : TypoDiag("kk", "it", "ro", "cs", "id")
class TypoDiag4 : TypoDiag("tl", "no", "pt", "fa", "de")

/** Which weights fix the most, per language: slips in the odd held-out sentences (the even ones are the score). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
abstract class TypoGrid(private vararg val codes: String) {
    @Test fun grid() {
        Assume.assumeTrue(System.getProperty("ml.report") == "true")
        val b = org.iosclone.keyboard.dictionary.DictionaryEngine.AutocorrectTuning(); val c = b.channel
        val sets = linkedMapOf("base" to b, "lm.4" to b.copy(lmWeight = .4), "ru.05" to b.copy(runnerUpMargin = .05), "sub.8" to b.copy(channel = c.copy(subBase = 0.8)),
            "dd1" to b.copy(channel = c.copy(deleteDouble = 1.0)), "dd1.5" to b.copy(channel = c.copy(deleteDouble = 1.5)),
            "lm.4sub.8" to b.copy(lmWeight = .4, channel = c.copy(subBase = 0.8)), "lm.4sub.8dd1.5" to b.copy(lmWeight = .4, channel = c.copy(subBase = 0.8, deleteDouble = 1.5)),
            "…ru.05" to b.copy(runnerUpMargin = .05, lmWeight = .4, channel = c.copy(subBase = 0.8, deleteDouble = 1.5)), "…ru.05lm.45" to b.copy(runnerUpMargin = .05, lmWeight = .45, channel = c.copy(subBase = 0.8, deleteDouble = 1.5)),
            "lm.35…" to b.copy(runnerUpMargin = .05, lmWeight = .35, channel = c.copy(subBase = 0.8, deleteDouble = 1.5)))
        val all = ImportedLayouts.specs.map { it.key to it.value.code } + MultiLanguageReport.LANGS.toList() + listOf(LanguageLayout.HINDI to "hi", LanguageLayout.PERSIAN to "fa")
        for ((lang, code) in all.filter { it.second in codes }.distinctBy { it.second }) {
            val e = MultiLanguageReport.engine(lang)
            val f = File(System.getProperty("packs.dir"), "dictionaries/${code}_words.txt").takeIf { it.isFile } ?: File("src/main/assets/dictionaries/${code}_words.txt")
            val real = f.useLines { x -> x.take(150_000).map { it.substringBefore('\t').lowercase() }.toHashSet() }
            val l = KeyboardLayoutFactory.createLayout(lang, KeyboardMode.LOWERCASE).apply { measure(1179f, 900f, 3f, 60f) }
            val odd = MultiLanguageReport.heldOut(code).filterIndexed { i, _ -> i % 2 == 1 }
            val typos = sentenceTypos(odd, l, 800, 97, real)
            val out = StringBuilder("GRID $code ${typos.size}")
            for ((n, tu) in sets) {
                e.autocorrectTuning = tu
                var ok = 0; var wrong = 0
                for (t in typos) { val r = e.getSuggestions(t.t.typed, t.before, true, t.t.touches, l.keyMatrix)
                    if (r.isAutocorrectCandidate) if (r.centerCandidate.equals(t.t.intended, true)) ok++ else wrong++ }
                out.append(" $n=%.1f/%.1f".format(ok * 100.0 / typos.size, wrong * 100.0 / typos.size))
            }
            e.autocorrectTuning = b; e.debugScores = true; var shown = 0
            for (t in typos) { val r = e.getSuggestions(t.t.typed, t.before, true, t.t.touches, l.keyMatrix)
                if (!(r.isAutocorrectCandidate && r.centerCandidate.equals(t.t.intended, true)) && shown++ < 40)
                    println("MISS $code ${t.t.kind} ${t.before.takeLast(2)} ${t.t.typed}→${t.t.intended} known=${e.isKnownWord(t.t.typed)}/${e.isKnownWord(t.t.intended)} got ${r.centerCandidate} ${r.isAutocorrectCandidate} ${e.lastDebug}") }
            println(out)
        }
    }
}
class TypoGrid1 : TypoGrid("om", "tg")
class TypoGrid2 : TypoGrid("am")
class TypoGrid3 : TypoGrid("ti")
class TypoGrid4 : TypoGrid("sq", "tt", "bs")

/** Thai (slips in whole runs without spaces) and Korean (slips on the jamo keys). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThaiKoreanReport {
    @Test fun thai() = spaceless(LanguageLayout.THAI, "th")
    @Test fun lao() = spaceless(LanguageLayout.LAO, "lo")
    @Test fun khmer() = spaceless(LanguageLayout.KHMER, "km")
    @Test fun burmese() = spaceless(LanguageLayout.BURMESE, "my")
    private fun spaceless(lang: LanguageLayout, code: String) {
        Assume.assumeTrue(System.getProperty("ml.report") == "true")
        val e = MultiLanguageReport.engine(lang)
        val all = MultiLanguageReport.heldOut(code).map { it.joinToString("") }.filter { it.length in 6..40 }
        val rows = KeyboardLayoutFactory.baseLetterRows(lang) + KeyboardLayoutFactory.shiftedLetterRows(lang)
        for ((name, runs) in listOf("odd" to all.filterIndexed { i, _ -> i % 2 == 1 }, "even" to all.filterIndexed { i, _ -> i % 2 == 0 })) {
            val rnd = Random(11)
            class S(val good: String, val bad: String, val kind: String)
            val slips = ArrayList<S>()
            while (slips.size < 300) {
                val r = runs[rnd.nextInt(runs.size)]; val i = rnd.nextInt(r.length); val p = rnd.nextDouble()
                val (t, k) = when {
                    p < .55 -> { val row = rows.firstOrNull { r[i] in it } ?: continue; val c = row.getOrNull(row.indexOf(r[i]) + if (rnd.nextBoolean()) 1 else -1) ?: continue; r.replaceRange(i, i + 1, c.toString()) to "near" }
                    p < .7 -> r.removeRange(i, i + 1) to "missed"
                    p < .85 -> { if (i + 1 >= r.length || r[i] == r[i + 1]) continue; r.substring(0, i) + r[i + 1] + r[i] + r.substring(i + 2) to "swapped" }
                    else -> r.substring(0, i) + r[i] + r.substring(i) to "double"
                }
                slips += S(r, t, k)
            }
            run {
                var shownMiss = 0; var ok = 0; var wrong = 0; val t0 = System.nanoTime(); val by = java.util.TreeMap<String, Int>()
                for (s in slips) { val f = e.thaiFix(s.bad, null); if (f == s.good) { ok++; by.merge(s.kind, 1, Int::plus) } else if (f != null) wrong++
                    if (f != s.good && shownMiss++ < 25) println("MISS $code ${s.kind} ${s.bad} → ${s.good} got $f [${e.thaiWords(s.bad).joinToString("|")}] [${e.thaiWords(s.good).joinToString("|")}]") }
                val changed = runs.count { e.thaiFix(it, null) != null }
                println("GRID $code $name ok=%.1f wrong=%.1f changed=$changed/${runs.size} %.0fms $by".format(ok / 3.0, wrong / 3.0, (System.nanoTime() - t0) / 1e6 / 360))
            }
        }
    }
    @Test fun korean() {
        Assume.assumeTrue(System.getProperty("ml.report") == "true")
        val e = MultiLanguageReport.engine(LanguageLayout.KOREAN)
        val l = KeyboardLayoutFactory.createLayout(LanguageLayout.KOREAN, KeyboardMode.LOWERCASE).apply { measure(1179f, 900f, 3f, 60f) }
        val kw = l.rows[0][0].bounds.width(); val K = org.iosclone.keyboard.dictionary.KoreanSpell
        val words = MultiLanguageReport.heldOut("ko").flatten().filter { it.length >= 2 && K.keysOf(it) != null }
        run {
        val rnd = Random(3); var n = 0; var ok = 0; var wrong = 0; var real = 0; var guard = 0; var shown = 0
        while (n < 600 && guard++ < 20000) {
            val w = words[rnd.nextInt(words.size)]
            val t = TypoBenchmark.makeTypo(K.keysOf(w)!!, l.keyMatrix, kw, rnd, real = emptySet()) ?: continue
            val typed = K.compose(t.typed); 
            n++
            val r = e.getSuggestions(typed, emptyList(), true, null, l.keyMatrix)
            if (r.isAutocorrectCandidate && r.centerCandidate == w) ok++ else {
                if (r.isAutocorrectCandidate) wrong++
                if (e.isKnownWord(typed) || e.koreanSpellForTest()?.looksReal(typed) == true) real++
                if (shown++ < 50) println("MISS ko ${t.kind} $typed→$w got ${r.centerCandidate}/${r.rightCandidate} ${r.isAutocorrectCandidate} real=${e.koreanSpellForTest()?.looksReal(typed)} known=${e.isKnownWord(w)}")
            }
        }
        val changed = words.count { val r = e.getSuggestions(it, emptyList(), true, null, l.keyMatrix); r.isAutocorrectCandidate && r.centerCandidate != it }
        val lw = e.lexiconWordsForTest(); val rare = lw.toList().subList(lw.size / 3, lw.size).filter { it.length >= 2 }.shuffled(Random(2)).take(1000)
        val rch = rare.count { val r = e.getSuggestions(it, emptyList(), true, null, l.keyMatrix); r.isAutocorrectCandidate && r.centerCandidate != it }
        println("GRID ko rarechanged ${rch / 10.0} fixed %.1f wrong %.1f looksreal %.1f of $n changed $changed/${words.size}".format(ok * 100.0 / n, wrong * 100.0 / n, real * 100.0 / n)) }
    }
}
