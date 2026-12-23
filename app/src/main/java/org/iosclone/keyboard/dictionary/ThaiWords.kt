package org.iosclone.keyboard.dictionary

import kotlin.math.hypot
import kotlin.math.ln

/**
 * Thai is written without spaces between words, so the words are found first: the split of the
 * text whose words are the most common ones together (the usual maximal-likelihood way, as in
 * PyThaiNLP's newmm and ICU). The bar then completes the last word or offers the next one, and a
 * slip is fixed where one key changed turns letters that make no word into common words.
 */
class ThaiWords(private val lexicon: SymSpellLexicon, private val nextWords: NextWordModel) {
    /** Offered in the bar: [text] takes the place of the last [replaces] characters. */
    data class Pick(val text: String, val replaces: Int)

    private val total = ln(lexicon.counts.sumOf { it.toDouble() }.coerceAtLeast(1.0))
    private val costs = HashMap<String, Float>(lexicon.size * 2).apply {
        for (i in 0 until lexicon.size) if (lexicon.words[i].length > 1 || lexicon.words[i] == "ณ") put(lexicon.words[i], (total - ln(lexicon.counts[i].toDouble() + 1)).toFloat())
    }

    private class Split(val cost: DoubleArray, val from: IntArray, val clean: BooleanArray)

    private fun split(s: String): Split {
        val n = s.length
        val cost = DoubleArray(n + 1) { Double.MAX_VALUE }; val from = IntArray(n + 1); val clean = BooleanArray(n + 1)
        cost[0] = 0.0; clean[0] = true
        for (i in 0 until n) {
            if (cost[i] == Double.MAX_VALUE) continue
            for (j in i + 1..minOf(n, i + LONGEST)) {
                val c = costs[s.substring(i, j)]?.toDouble() ?: if (j == i + 1) UNKNOWN else continue
                if (cost[i] + c < cost[j]) { cost[j] = cost[i] + c; from[j] = i; clean[j] = clean[i] && c < UNKNOWN }
            }
        }
        return Split(cost, from, clean)
    }

    /** The words of [s]. */
    fun words(s: String): List<String> {
        val sp = split(s); val out = ArrayList<String>(); var j = s.length
        while (j > 0) { out += s.substring(sp.from[j], j); j = sp.from[j] }
        return out.asReversed()
    }

    fun isWord(w: String) = w in costs

    /** Completions of the last word and likely next words, best first. */
    fun picks(run: String, before: List<String>, limit: Int = 3): List<Pick> {
        // Only the end matters, and it is cut at a word.
        val sp = split(run); val n = run.length
        val scores = HashMap<Pick, Double>()
        fun contextAt(i: Int): List<String> {
            val w = ArrayList<String>(); var j = i
            while (j > 0 && w.size < 2) { w += run.substring(sp.from[j], j); j = sp.from[j] }
            return (before.takeLast(2 - w.size) + w.asReversed())
        }
        fun cost(ctx: List<String>, w: String): Double {
            val uni = kotlin.math.exp(-(costs[w] ?: UNKNOWN.toFloat()).toDouble())
            val two = if (ctx.isEmpty()) nextWords.prob("<s>", w) else nextWords.prob(ctx.last(), w)
            val three = if (ctx.size > 1) nextWords.prob(ctx.joinToString(" "), w) else 0.0
            return -ln(0.4 * three + 0.4 * two + 0.2 * uni)
        }
        for (i in maxOf(0, n - LONGEST) until n) {
            if (sp.cost[i] == Double.MAX_VALUE || !sp.clean[i]) continue
            val part = run.substring(i)
            val ctx = contextAt(i)
            // One letter could be the start of anything: only right after a finished word.
            for (c in lexicon.completions(part, if (part.length == 1) 4 else 6)) scores[Pick(c.term, part.length)] = sp.cost[i] + cost(ctx, c.term)
        }
        if (sp.clean[n]) {
            val ctx = contextAt(n)
            for (k in ctx.indices + ctx.size) for (w in nextWords.next(ctx.drop(k).joinToString(" ").ifEmpty { "<s>" }, 6))
                if (isWord(w) && (k < ctx.size || ctx.isEmpty())) scores[Pick(w, 0)] = sp.cost[n] + cost(ctx, w)
        } else fix(run, null, 0f)?.let { f ->
            // The end of the text that the fix changes.
            val same = run.commonPrefixWith(f).length
            val s2 = split(f); var j = f.length; while (s2.from[j] > 0 && s2.from[j] > same) j = s2.from[j]
            val at = if (j == f.length) s2.from[j] else minOf(s2.from[j], same)
            if (at <= n) scores[Pick(f.substring(at), n - at)] = 0.0
        }
        return scores.entries.sortedWith(compareBy({ it.value }, { it.key.text })).map { it.key }.distinctBy { it.text }.take(limit)
    }

    /** [run] with one slip put right, or null: only where some letters make no word and one fix clearly wins. */
    fun fix(run: String, keys: Map<Char, KeyCenter>?, kw: Float): String? {
        if (run.length < 3) return null
        val sp = split(run)
        if (sp.clean[run.length]) return null
        // The stretch that makes no word, with the two words on each side.
        val ends = ArrayList<Int>(); var j = run.length
        while (j > 0) { ends += j; j = sp.from[j] }
        ends += 0; ends.reverse()
        fun known(k: Int) = run.substring(ends[k], ends[k + 1]) in costs
        val bad = (0 until ends.size - 1).filter { !known(it) }
        val a = ends[maxOf(0, bad.first() - 2)]; val b = ends[minOf(ends.size - 1, bad.last() + 3)]
        val part = run.substring(a, b)
        if (part.length > 24) return null
        val now = split(part).cost[part.length]
        var best = Double.MAX_VALUE; var second = Double.MAX_VALUE; var found: String? = null
        fun tryIt(t: String, edit: Double) {
            val s = split(t); if (!s.clean[t.length]) return
            val c = s.cost[t.length] + edit
            if (t == found) { best = minOf(best, c); return }
            if (c < best) { second = best; best = c; found = t } else if (c < second) second = c
        }
        val lo = maxOf(0, ends[bad.first()] - a - 2); val hi = minOf(part.length - 1, ends[bad.last() + 1] - a + 1)
        for (i in lo..hi) {
            tryIt(part.removeRange(i, i + 1), 5.0)
            if (i + 1 < part.length) tryIt(part.substring(0, i) + part[i + 1] + part[i] + part.substring(i + 2), 4.0)
            for (c in LETTERS) {
                if (c != part[i]) tryIt(part.substring(0, i) + c + part.substring(i + 1), if (near(c, part[i], keys, kw)) 3.0 else 9.0)
                tryIt(part.substring(0, i) + c + part.substring(i), 6.0)
            }
        }
        val f = found ?: return null
        return if (best + MARGIN < now && best + CLEAR < second) run.substring(0, a) + f + run.substring(b) else null
    }

    private fun near(a: Char, b: Char, keys: Map<Char, KeyCenter>?, kw: Float): Boolean {
        val x = keys?.get(a); val y = keys?.get(b)
        if (x != null && y != null && kw > 0f) return hypot(x.x - y.x, x.y - y.y) < kw * 1.5f
        val p = POS[a] ?: return false; val q = POS[b] ?: return false
        return hypot(p.first - q.first, p.second - q.second) < 1.5f
    }

    companion object {
        private const val LONGEST = 16
        private const val UNKNOWN = 22.0
        private const val MARGIN = 12.0
        private const val CLEAR = 1.5
        private val LETTERS = ('ก'..'ฮ') + ('ะ'..'ู') + ('เ'..'์')
        private val POS = HashMap<Char, Pair<Float, Float>>().apply {
            val f = org.iosclone.keyboard.layout.KeyboardLayoutFactory; val th = org.iosclone.keyboard.layout.LanguageLayout.THAI
            for (rows in listOf(f.baseLetterRows(th), f.shiftedLetterRows(th))) rows.forEachIndexed { r, row -> row.forEachIndexed { i, c -> put(c, (i + if (r == 3) 1f else 0f) to r.toFloat()) } }
        }
    }
}
