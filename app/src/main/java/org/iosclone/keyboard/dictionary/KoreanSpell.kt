package org.iosclone.keyboard.dictionary

import org.iosclone.keyboard.ime.HangulComposer
import kotlin.math.hypot
import kotlin.math.ln

/**
 * Korean spelling fixes on the keys typed (2-beolsik jamo), not on syllables: 한 is ㅎㅏㄴ, so a
 * slip onto a neighbouring key is one edit. One edit away (a neighbouring key, a key typed twice
 * or missed, two keys swapped), or two neighbouring keys in a long word, ranked by word count,
 * like a noisy-channel speller.
 *
 * Korean words take particles and endings (학교 + 에서), so most real words aren't in any list. A
 * word is left alone when it splits into a known stem and a common ending, learned from the list.
 */
class KoreanSpell(words: Array<String>, private val counts: LongArray) {
    private val byKeys = HashMap<String, Int>(words.size * 2)
    private val endings: Set<String>
    private val stems: Set<String>

    init {
        for (i in words.indices) { val k = keysOf(words[i]) ?: continue; byKeys.putIfAbsent(k, i) }
        val known = HashSet<String>(words.size * 2).apply { addAll(words) }
        val tails = HashMap<String, Int>()
        for (w in words) for (n in 1..3) if (w.length > n && w.substring(0, w.length - n) in known) tails.merge(w.substring(w.length - n), 1, Int::plus)
        endings = tails.entries.filter { it.value >= 5 }.sortedByDescending { it.value }.take(1000).map { it.key }.toHashSet()
        stems = HashSet<String>(known).apply {
            for (w in words) for (n in 1..3) if (w.length > n && w.substring(w.length - n) in endings) add(w.substring(0, w.length - n))
        }
    }

    private val wordsArr = words

    /** True when [word] is in the list or is a known stem with a common ending. */
    fun looksReal(word: String): Boolean {
        if (keysOf(word)?.let { it in byKeys } == true) return true
        for (n in 1..3) if (word.length > n && word.substring(word.length - n) in endings && word.substring(0, word.length - n) in stems) return true
        return false
    }

    /** Words one edit away on the keys, best first, with scores (ln count − edit cost). */
    fun candidates(word: String, keys: Map<Char, KeyCenter>?, kw: Float): List<Pair<String, Double>> {
        val s = keysOf(word) ?: return emptyList()
        val best = HashMap<Int, Double>()
        fun add(t: String, cost: Double) { val r = byKeys[t] ?: return; if ((best[r] ?: Double.MAX_VALUE) > cost) best[r] = cost }
        val all = keys?.keys?.filter { it in JAMO_KEYS }?.plus(SHIFTED.values)?.distinct() ?: JAMO_KEYS.toList()
        for (i in s.indices) {
            for (b in neighbours(s[i], keys, kw, all)) add(s.substring(0, i) + b + s.substring(i + 1), SUB)
            add(s.removeRange(i, i + 1), EDIT)
            if (i + 1 < s.length) add(s.substring(0, i) + s[i + 1] + s[i] + s.substring(i + 2), EDIT)
        }
        for (i in 0..s.length) for (b in all) add(s.substring(0, i) + b + s.substring(i), EDIT)
        return best.entries.map { (r, c) -> wordsArr[r] to ln(counts[r].toDouble() + 1) - c }.sortedByDescending { it.second }
    }

    /** The fix to make, or null: the word isn't real-looking and one candidate clearly wins. */
    fun fix(word: String, keys: Map<Char, KeyCenter>?, kw: Float): Pair<String?, List<String>> {
        fun count(w: String) = byKeys[keysOf(w)]?.let { counts[it] } ?: 0L
        if (looksReal(word)) {
            // Rare, but a very common word is one key away (절말 → 정말): only when the difference is huge.
            val now = ln(maxOf(count(word), UNSEEN) + 1.0)
            if (now > ln(RARE)) return null to emptyList()
            val c = candidates(word, keys, kw).filter { it.first != word }
            val top = c.firstOrNull() ?: return null to emptyList()
            val sure = top.second - now >= REAL_LEAD && (c.size == 1 || top.second - c[1].second >= MARGIN)
            return (if (sure) top.first else null) to c.take(3).map { it.first }
        }
        // A loose letter can't be meant, so a smaller lead is enough there.
        val broken = word.any { it.code < 0xAC00 }
        val margin = if (broken) 0.3 else MARGIN; val common = if (broken) 2L else MIN_COUNT
        val c = candidates(word, keys, kw)
        val top = c.firstOrNull()
        // Only common words are fixed into (a rare one is likelier a real word we don't know).
        if (top != null) {
            val sure = count(top.first) >= common && (c.size == 1 || top.second - c[1].second >= margin)
            return (if (sure) top.first else null) to c.take(3).map { it.first }
        }
        // 1.7.1: the slip is in the word before a particle or ending (핮교에서 → 학교에서).
        val twoSlips = twoSlips(word, keys, kw)
        if (twoSlips.isNotEmpty() && counts[twoSlips[0]] >= MIN_COUNT * 25 && (twoSlips.size == 1 || counts[twoSlips[0]] > counts[twoSlips[1]] * 4))
            return wordsArr[twoSlips[0]] to twoSlips.take(3).map { wordsArr[it] }
        val withEnding = ArrayList<Pair<String, Double>>()
        for (n in 1..3) if (word.length > n + 1) {
            val end = word.substring(word.length - n); if (end !in endings) continue
            for ((w, s) in candidates(word.substring(0, word.length - n), keys, kw).take(3)) if (w.length > 1 && w in stems) withEnding += (w + end) to s
        }
        val e = withEnding.sortedByDescending { it.second }.distinctBy { it.first }
        if (e.isNotEmpty()) {
            val stem = candidatesCount(e[0].first)
            val sure = stem >= common * 5 && (e.size == 1 || e[0].second - e[1].second >= margin)
            return (if (sure) e[0].first else null) to e.take(3).map { it.first }
        }
        return null to twoSlips.take(3).map { wordsArr[it] }
    }

    /** Words two neighbouring keys away, commonest first; only for words long enough to still be told apart. */
    private fun twoSlips(word: String, keys: Map<Char, KeyCenter>?, kw: Float): List<Int> {
        val s = keysOf(word) ?: return emptyList()
        if (s.length !in 8..18) return emptyList()
        val all = keys?.keys?.filter { it in JAMO_KEYS }?.plus(SHIFTED.values)?.distinct() ?: JAMO_KEYS.toList()
        val near = s.map { neighbours(it, keys, kw, all) }
        val two = HashSet<Int>(); val b = StringBuilder(s)
        for (i in s.indices) {
            for (x in near[i]) {
                b.setCharAt(i, x)
                for (j in i + 1 until s.length) { for (y in near[j]) { b.setCharAt(j, y); byKeys[b.toString()]?.let { two += it } }; b.setCharAt(j, s[j]) }
            }
            b.setCharAt(i, s[i])
        }
        return two.sortedByDescending { counts[it] }
    }

    /** How common the word is that [word] is made of (without its ending). */
    private fun candidatesCount(word: String): Long =
        (1..3).filter { word.length > it }.maxOf { n -> byKeys[keysOf(word.substring(0, word.length - n))]?.let { counts[it] } ?: 0L }

    private fun neighbours(c: Char, keys: Map<Char, KeyCenter>?, kw: Float, all: List<Char>): List<Char> {
        val base = UNSHIFT[c] ?: c
        val out = ArrayList<Char>()
        SHIFTED[base]?.let { if (it != c) out += it }
        if (base != c) out += base
        val k = keys?.get(base)
        if (k != null && kw > 0f) {
            for (b in all) { val bb = UNSHIFT[b] ?: b; if (bb == base) continue
                val kb = keys[bb] ?: continue
                if (hypot(k.x - kb.x, k.y - kb.y) < kw * 1.3f) out += b }
        } else POS[base]?.let { (x, y) -> for ((b, p) in POS) if (b != base && hypot(p.first - x, p.second - y) < 1.3f) { out += b; SHIFTED[b]?.let { out += it } } }
        return out
    }

    companion object {
        const val SUB = 1.5
        const val EDIT = 2.5
        private const val MARGIN = 1.0
        /** A word that splits into a stem and an ending counts as typed this often. */
        private const val UNSEEN = 3L
        private const val RARE = 60.0
        private const val REAL_LEAD = 4.5

        /**
         * Whole syllables, or whole syllables with a loose letter in between: a slip leaves one
         * (어ㄹㅕㅂ다). Laughing and crying (네ㅋㅋ, 아ㅠㅠ) and letters alone (ㅇㅇ) are meant.
         */
        fun canFix(word: String): Boolean {
            val full = word.count { it.code in 0xAC00 until 0xAC00 + 11172 }
            if (full == word.length) return true
            if (full == 0 || !word.all { it.code in 0xAC00 until 0xAC00 + 11172 || it in JAMO_KEYS || it in SPLIT }) return false
            return word.length - full <= 4 && word.last() !in "ㅋㅎㅠㅜ" && word.zipWithNext().none { (a, b) -> a == b && a.code < 0xAC00 }
        }
        const val MIN_COUNT = 20L
        private const val CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
        private const val JUNG = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
        private const val JONG = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"
        private val SPLIT = mapOf('ㅘ' to "ㅗㅏ", 'ㅙ' to "ㅗㅐ", 'ㅚ' to "ㅗㅣ", 'ㅝ' to "ㅜㅓ", 'ㅞ' to "ㅜㅔ", 'ㅟ' to "ㅜㅣ", 'ㅢ' to "ㅡㅣ",
            'ㄳ' to "ㄱㅅ", 'ㄵ' to "ㄴㅈ", 'ㄶ' to "ㄴㅎ", 'ㄺ' to "ㄹㄱ", 'ㄻ' to "ㄹㅁ", 'ㄼ' to "ㄹㅂ", 'ㄽ' to "ㄹㅅ",
            'ㄾ' to "ㄹㅌ", 'ㄿ' to "ㄹㅍ", 'ㅀ' to "ㄹㅎ", 'ㅄ' to "ㅂㅅ")
        private val ROWS = listOf("ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ")
        private val POS: Map<Char, Pair<Float, Float>> = HashMap<Char, Pair<Float, Float>>().apply {
            val off = floatArrayOf(0f, 0.5f, 1.5f)
            ROWS.forEachIndexed { r, row -> row.forEachIndexed { i, c -> put(c, (i + off[r]) to r.toFloat()) } }
        }
        private val SHIFTED = mapOf('ㅂ' to 'ㅃ', 'ㅈ' to 'ㅉ', 'ㄷ' to 'ㄸ', 'ㄱ' to 'ㄲ', 'ㅅ' to 'ㅆ', 'ㅐ' to 'ㅒ', 'ㅔ' to 'ㅖ')
        private val UNSHIFT = SHIFTED.entries.associate { it.value to it.key }
        private val JAMO_KEYS: Set<Char> = (ROWS.joinToString("") + SHIFTED.values.joinToString("")).toSet()

        /** The keys typed for [word] (한국 → ㅎㅏㄴㄱㅜㄱ), or null if it isn't all Hangul syllables. */
        fun keysOf(word: String): String? {
            val sb = StringBuilder(word.length * 3)
            for (ch in word) {
                if (ch in JAMO_KEYS) { sb.append(ch); continue }
                val two = SPLIT[ch]; if (two != null) { sb.append(two); continue }
                val c = ch.code - 0xAC00
                if (c !in 0 until 11172) return null
                sb.append(CHO[c / 588])
                val v = JUNG[(c % 588) / 28]; sb.append(SPLIT[v] ?: v.toString())
                val t = JONG[c % 28]; if (t != ' ') sb.append(SPLIT[t] ?: t.toString())
            }
            return sb.toString()
        }

        /** Keys back to syllables, by the keyboard's own rules. */
        fun compose(keys: String): String {
            val h = HangulComposer(); val sb = StringBuilder()
            for (c in keys) sb.append(h.input(c))
            return sb.append(h.flush()).toString()
        }
    }
}
