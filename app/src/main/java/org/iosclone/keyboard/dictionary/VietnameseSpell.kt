package org.iosclone.keyboard.dictionary

import org.iosclone.keyboard.ime.VietnameseInput
import kotlin.math.hypot
import kotlin.math.ln

/**
 * Vietnamese fixes on the keys typed (Telex or VNI): "khoobg" is "khoong" with a neighbouring key,
 * so không, not whatever is closest to the letters shown. A word is only changed when it isn't a
 * Vietnamese syllable that is really used; tones and marks left out are only offered in the bar.
 */
class VietnameseSpell(words: Array<String>, private val counts: LongArray) {
    private val ranks = HashMap<String, Int>()
    private val byPlain = HashMap<String, Int>()

    init {
        for (i in 0 until minOf(words.size, COMMON)) if (VietnameseInput.isValidSyllable(words[i])) {
            ranks.putIfAbsent(words[i], i)
            byPlain.putIfAbsent(VietnameseInput.bare(words[i]), i)
        }
    }
    private val list = words

    /** A syllable people use. */
    fun isWord(w: String) = w.lowercase() in ranks

    /** The commonest word with these letters once its marks are added ("khong" → "không"), or null. */
    fun withMarks(word: String): String? {
        val w = word.lowercase()
        if (VietnameseInput.bare(w) != w) return null
        val r = byPlain[w] ?: return null
        return list[r].takeIf { it != w && counts[r] > 2 * (ranks[w]?.let { i -> counts[i] } ?: 0) }
    }

    /** The word meant by the keys [raw], best first, with whether the first one clearly wins. [follows] = chance after the word before. */
    fun fixes(raw: String, shown: String, method: VietnameseInput.Method, style: VietnameseInput.ToneStyle, keys: Map<Char, KeyCenter>?, kw: Float, follows: (String) -> Double): Pair<List<String>, Boolean> {
        val s = raw.lowercase()
        if (s.length < 3 || s.length > 9 || isShorthand(shown.lowercase())) return emptyList<String>() to false
        val best = HashMap<Int, Double>()
        fun add(t: String, cost: Double) {
            if (!t[0].isLetter()) return
            val r = ranks[VietnameseInput.compose(t, method, style)] ?: return
            if ((best[r] ?: Double.MAX_VALUE) > cost) best[r] = cost
        }
        val all = if (method == VietnameseInput.Method.VNI) "abcdeghiklmnopqrstuvxy123456789" else "abcdefghijklmnopqrstuvwxy"
        for (i in s.indices) {
            add(s.removeRange(i, i + 1), if (i > 0 && s[i] == s[i - 1]) 2.0 else 3.0)
            if (i + 1 < s.length && s[i] != s[i + 1]) add(s.substring(0, i) + s[i + 1] + s[i] + s.substring(i + 2), 2.5)
            for (c in all) if (c != s[i] && near(c, s[i], keys, kw)) add(s.substring(0, i) + c + s.substring(i + 1), 1.5)
        }
        for (i in 1..s.length) for (c in all) add(s.substring(0, i) + c + s.substring(i), 3.5)
        val top = best.entries.map { (r, c) -> r to ln(counts[r].toDouble() + 1) - c + ln(0.002 + follows(list[r])) }.sortedByDescending { it.second }
        val sure = top.isNotEmpty() && (top.size == 1 || top[0].second - top[1].second >= MARGIN) && top[0].first < SURE
        return top.take(3).map { list[it.first] } to sure
    }

    /** Written that way on purpose: "vđề", "đc", "ntn", "điiii", "thik". */
    private fun isShorthand(w: String): Boolean =
        w in SHORTHAND || w.none { VietnameseInput.bare(it.toString())[0] in "aeiouy" } || w.indexOf('đ', 1) > 0 ||
            (2 until w.length).any { w[it] == w[it - 1] && w[it] == w[it - 2] } || w.length > 2 && w.last() == w[w.length - 2] && w.last() in "aiuyáàảãạíìỉĩịúùủũụýỳỷỹỵ"

    private fun near(a: Char, b: Char, keys: Map<Char, KeyCenter>?, kw: Float): Boolean {
        val x = keys?.get(a); val y = keys?.get(b)
        if (x != null && y != null && kw > 0f) return hypot(x.x - y.x, x.y - y.y) < kw * 1.3f
        val p = POS[a] ?: return false; val q = POS[b] ?: return false
        return hypot(p.first - q.first, p.second - q.second) < 1.3f
    }

    private companion object {
        const val COMMON = 12_000
        const val SURE = 3_000
        const val MARGIN = 0.9
        val SHORTHAND = ("thik thui bik bit bít mik mìk ntn trc nma nhma nhưg nhug hok hong hông khum hem dzui dzậy zui zậy zô zề iu iuu rùi ròi gòi " +
            "nhoa nhoé nha nhaa ah uhm ừm ờm oke okie okla haha hihi hehe hic huhu hazz haizz ib rep add ace ad admin pm sdt lun luon wá wa wen wên " +
            "bùn đou j z zị vk ck cx lm bn kg kh chs bt bth uki hoy thoy tí xíu gìa zời trùi").split(' ').toHashSet()
        val POS = HashMap<Char, Pair<Float, Float>>().apply {
            listOf("1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm").forEachIndexed { r, row -> row.forEachIndexed { i, c -> put(c, (i + floatArrayOf(0f, 0f, 0.5f, 1.5f)[r]) to r.toFloat()) } }
        }
    }
}
