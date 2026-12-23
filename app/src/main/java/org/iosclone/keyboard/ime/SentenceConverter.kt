package org.iosclone.keyboard.ime

import java.io.InputStream
import java.util.PriorityQueue
import java.util.zip.InflaterInputStream

/**
 * Whole-sentence conversion for Japanese (kana → kanji) and Chinese (pinyin → hanzi): of all the
 * ways to cut the reading into words, the likeliest one, judged by how common each word is and how
 * well it goes with the word before it. Japanese uses the word costs and grammar table of Mozc,
 * Chinese the words of rime-ice with counted word pairs (see tools/build_cjk.py for the file).
 */
class SentenceConverter private constructor(
    val japanese: Boolean,
    private val keyBytes: ByteArray, private val keyAt: IntArray,
    /** First entry of each key; one more at the end. */
    private val entryAt: IntArray,
    private val cost: CharArray, private val left: CharArray, private val right: CharArray,
    private val textBytes: ByteArray, private val textAt: IntArray, private val textKind: ByteArray,
    private val table: ByteArray, private val tableSize: Int,
    private val pairAt: IntArray, private val pairWord: IntArray, private val pairGain: ByteArray
) {
    /** [consumes]: how many characters of the reading it converts. [parts]: its words, (reading, text). */
    class Candidate(val text: String, val consumes: Int, val parts: List<Pair<String, String>> = emptyList(), val score: Int = 0) {
        override fun toString() = "$text/$consumes"
    }

    private val keyCount get() = keyAt.size - 1

    private class Node(val entry: Int, val from: Int, val to: Int, val cost: Int, val left: Int, val right: Int, val text: String?) {
        var best = 0
        var prev: Node? = null
    }

    // ---------------------------------------------------------------- the word list

    private fun encode(reading: String) = ByteArray(reading.length) {
        val c = reading[it].code
        (if (japanese) (if (c in 0x3041..0x30FF) c - 0x3040 else 0) else if (c in 1..127) c else 0).toByte()
    }

    /** The first key in [lo, hi) whose byte at [depth] is not below [b] (all share the bytes before it). */
    private fun lower(lo0: Int, hi0: Int, depth: Int, b: Int): Int {
        var lo = lo0; var hi = hi0
        while (lo < hi) {
            val m = (lo + hi) ushr 1
            val at = keyAt[m] + depth
            val v = if (at < keyAt[m + 1]) keyBytes[at].toInt() and 0xFF else -1
            if (v < b) lo = m + 1 else hi = m
        }
        return lo
    }

    private fun keyLength(k: Int) = keyAt[k + 1] - keyAt[k]

    private fun keyText(k: Int): String = buildString {
        for (i in keyAt[k] until keyAt[k + 1]) { val b = keyBytes[i].toInt() and 0xFF; append(if (japanese) (b + 0x3040).toChar() else b.toChar()) }
    }

    private fun text(entry: Int, key: String): String = when (textKind[entry].toInt() and 0xFF) {
        0 -> key
        255 -> KanaConverter.toKatakana(key)
        else -> String(textBytes, textAt[entry], textAt[entry + 1] - textAt[entry], Charsets.UTF_8)
    }

    // ---------------------------------------------------------------- the likeliest path

    private fun link(a: Node, b: Node): Int =
        if (japanese) (table[a.right * tableSize + b.left].toInt() and 0xFF) * 64
        else -gain(a.entry, b.entry)

    private fun gain(before: Int, word: Int): Int {
        if (word < 0 || before < 0) return 0
        var lo = pairAt[before]; var hi = pairAt[before + 1] - 1
        while (lo <= hi) {
            val m = (lo + hi) ushr 1
            when { pairWord[m] < word -> lo = m + 1; pairWord[m] > word -> hi = m - 1; else -> return (pairGain[m].toInt() and 0xFF) * 25 }
        }
        return 0
    }

    private class Lattice(val ends: Array<ArrayList<Node>>, val end: Node)

    /** [breaks]: places where the user put an apostrophe ("xi'an"): a word over one needs that many characters. */
    private fun lattice(r: String, breaks: IntArray, learned: ConversionHistory?): Lattice {
        val n = r.length
        val b = encode(r)
        val start = Node(if (japanese) -1 else cost.size, 0, 0, 0, 0, 0, "")
        val ends = Array(n + 1) { ArrayList<Node>() }
        ends[0] += start
        val row = IntArray(tableSize.coerceAtLeast(1))
        for (i in 0 until n) {
            if (ends[i].isEmpty()) continue
            // The words that can start here.
            val here = ArrayList<Node>()
            var lo = 0; var hi = keyCount
            var j = i
            while (j < n && lo < hi) {
                val c = b[j].toInt() and 0xFF
                if (c == 0) break
                val nlo = lower(lo, hi, j - i, c)
                hi = lower(nlo, hi, j - i, c + 1)
                lo = nlo
                j++
                if (lo >= hi) break
                val inside = breaks.count { it in (i + 1) until j }
                if (keyLength(lo) == j - i) {
                    val sub = r.substring(i, j)
                    var e = entryAt[lo]
                    val stop = minOf(entryAt[lo + 1], e + MOST_WORDS)
                    while (e < stop) {
                        if (inside == 0 || text(e, sub).length > inside)
                            here += Node(e, i, j, cost[e].code, left[e].code, right[e].code, null)
                        e++
                    }
                }
                // A last word that isn't finished yet ("woxiangq", "nih").
                if (j == n && !japanese && j - i >= 2 && inside == 0) for ((k, extra) in completions(lo, hi, j - i, 4))
                    here += entryAt[k].let { Node(it, i, n, cost[it].code + extra, left[it].code, right[it].code, text(it, keyText(k))) }
            }
            learned?.let { l ->
                for (to in i + 1..minOf(n, i + l.longest)) l.forReading(r.substring(i, to))?.let { known ->
                    known.forEachIndexed { nth, w ->
                        val bonus = 400 + 400 * minOf(w.count, 4) + if (nth == 0) 200 else 0
                        val same = here.firstOrNull { it.to == to && it.entry >= 0 && (it.text ?: text(it.entry, r.substring(i, to))) == w.text }
                        here += if (same != null) Node(same.entry, i, to, (same.cost - bonus).coerceAtLeast(0), same.left, same.right, w.text)
                        else Node(-1, i, to, (4500 + 400 * w.text.length - bonus).coerceAtLeast(0), NOUN, NOUN, w.text)
                    }
                }
            }
            // Letters nothing starts with stay as they are.
            if (japanese || here.none { it.to == i + 1 }) here += Node(-1, i, i + 1, 14_000, NOUN, NOUN, r.substring(i, i + 1))
            // The best way to get to each of them.
            val before = ends[i]
            if (japanese) {
                val bestRight = HashMap<Int, Node>()
                for (p in before) { val o = bestRight[p.right]; if (o == null || p.best < o.best) bestRight[p.right] = p }
                val from = bestRight.values.toTypedArray()
                val done = HashMap<Int, Node>()
                for (w in here) {
                    val p = done.getOrPut(w.left) {
                        var best = from[0]; var bc = Int.MAX_VALUE
                        for (p in from) { val c = p.best + (table[p.right * tableSize + w.left].toInt() and 0xFF) * 64; if (c < bc) { bc = c; best = p } }
                        row[w.left] = bc
                        best
                    }
                    w.prev = p; w.best = row[w.left] + w.cost
                    ends[w.to] += w
                }
            } else {
                if (before.size > 24) { before.sortBy { it.best }; before.subList(24, before.size).clear() }
                for (w in here) {
                    var bc = Int.MAX_VALUE
                    for (p in before) { val c = p.best - gain(p.entry, w.entry); if (c < bc) { bc = c; w.prev = p } }
                    w.best = bc + w.cost
                    ends[w.to] += w
                }
            }
        }
        val end = Node(-1, n, n, 0, 0, 0, "")
        end.best = Int.MAX_VALUE
        for (p in ends[n]) { val c = p.best + link(p, end); if (c < end.best) { end.best = c; end.prev = p } }
        return Lattice(ends, end)
    }

    /** The commonest words whose reading only starts with these [typed] letters (keys lo until hi), with what they cost extra. */
    private fun completions(lo: Int, hi: Int, typed: Int, most: Int): List<Pair<Int, Int>> {
        if (hi - lo > 20_000) return emptyList()
        val top = PriorityQueue<Pair<Int, Int>>(compareByDescending { cost[entryAt[it.first]].code + it.second })
        for (k in lo until hi) {
            val missing = keyLength(k) - typed
            if (missing <= 0) continue
            val extra = 2500 + 150 * missing
            if (top.size >= most && cost[entryAt[k]].code + extra >= top.peek()!!.let { cost[entryAt[it.first]].code + it.second }) continue
            top += k to extra
            if (top.size > most) top.poll()
        }
        return top.sortedBy { cost[entryAt[it.first]].code + it.second }
    }

    private class Step(val node: Node, val after: Step?, val rest: Int)

    /** The [most] likeliest different conversions of the whole reading, best first. */
    private fun paths(l: Lattice, r: String, most: Int): List<Candidate> {
        if (l.end.prev == null) return emptyList()
        val out = ArrayList<Candidate>()
        val seen = HashSet<String>()
        val queue = PriorityQueue<Step>(compareBy { it.node.best + it.rest })
        queue += Step(l.end, null, 0)
        var tries = 0
        while (queue.isNotEmpty() && out.size < most && tries++ < 1500) {
            val s = queue.poll()!!
            if (s.node.from == 0 && s.node !== l.end) {
                val parts = ArrayList<Pair<String, String>>()
                var x: Step? = s
                while (x != null && x.node !== l.end) {
                    val w = x.node; val sub = r.substring(w.from, w.to)
                    parts += sub to (w.text ?: text(w.entry, sub)); x = x.after
                }
                val t = parts.joinToString("") { it.second }
                if (seen.add(t)) out += Candidate(t, r.length, parts, s.node.best + s.rest)
                continue
            }
            val own = if (s.node === l.end) 0 else s.node.cost
            for (p in l.ends[s.node.from]) if (p.to > 0) queue += Step(p, s, s.rest + own + link(p, s.node))
        }
        return out
    }

    // ---------------------------------------------------------------- what to offer

    /** What the reading can become: whole conversions first, then its first word on its own. */
    fun candidates(reading: String, learned: ConversionHistory? = null, limit: Int = 60): List<Candidate> {
        if (reading.isEmpty() || reading.length > MOST_LETTERS) return emptyList()
        // "xi'an": the letters without the apostrophes, and where those were.
        val r = if (japanese) reading else spell(reading.replace("'", ""))
        if (r.isEmpty()) return emptyList()
        val place = IntArray(r.length + 1); val breaks = ArrayList<Int>()
        var at = 0
        for ((i, c) in reading.withIndex()) if (c == '\'' && !japanese) { breaks += at; place[at] = i + 1 } else place[++at] = i + 1
        val whole = reading.length
        val out = ArrayList<Candidate>(); val seen = HashSet<String>()
        fun add(c: Candidate) { if (c.text.isNotEmpty() && out.size < limit && seen.add(c.text)) out += Candidate(c.text, if (c.consumes == r.length) whole else place[c.consumes], c.parts, c.score) }

        val l = lattice(r, breaks.toIntArray(), learned)
        val best = paths(l, r, 5)
        // What was chosen for exactly this before.
        learned?.forReading(r)?.take(2)?.forEach { add(Candidate(it.text, r.length, listOf(r to it.text))) }
        best.firstOrNull()?.let { add(it) }
        if (!japanese && breaks.isEmpty()) slip(r, best.firstOrNull())?.let { add(it) }
        // Words that start like this (おは → おはよう).
        val longer = ArrayList<Candidate>()
        if (japanese && r.length >= 2) range(r).let { (lo, hi) ->
            for ((k, extra) in completions(lo, hi, r.length, 3)) {
                val e = entryAt[k]
                if (cost[e].code < 6500) keyText(k).let { key -> longer += Candidate(text(e, key), r.length, listOf(key to text(e, key)), cost[e].code + extra) }
            }
        }
        // A word with exactly this reading comes before all but the likeliest longer one (かんじ: 感じ, 感じる, 漢字 …).
        val whole1 = exact(r)
        if (whole1 < 0) longer.forEach { add(it) } else {
            longer.firstOrNull()?.let { add(it) }
            (entryAt[whole1] until entryAt[whole1 + 1]).sortedBy { cost[it].code }.distinctBy { text(it, r) }.filter { text(it, r) != r }.take(3)
                .forEach { e -> text(e, r).let { add(Candidate(it, r.length, listOf(r to it), cost[e].code)) } }
            longer.forEach { add(it) }
        }
        best.drop(1).forEach { add(it) }
        fun words(to: Int) {
            val sub = r.substring(0, to)
            learned?.forReading(sub)?.forEach { add(Candidate(it.text, to, listOf(sub to it.text))) }
            val k = exact(sub); if (k < 0) return
            for (e in entryAt[k] until entryAt[k + 1]) text(e, sub).let { add(Candidate(it, to, listOf(sub to it), cost[e].code)) }
        }
        words(r.length)
        val first = best.firstOrNull()?.parts?.firstOrNull()?.first?.length ?: r.length
        if (first < r.length) words(first)
        for (to in r.length - 1 downTo 1) if (to != first) words(to)
        return out
    }

    private fun range(r: String): Pair<Int, Int> {
        val b = encode(r); var lo = 0; var hi = keyCount
        for (d in b.indices) { val c = b[d].toInt() and 0xFF; val nlo = lower(lo, hi, d, c); hi = lower(nlo, hi, d, c + 1); lo = nlo; if (lo >= hi) break }
        return lo to hi
    }

    private fun exact(r: String): Int = range(r).let { (lo, hi) -> if (lo < hi && keyLength(lo) == r.length) lo else -1 }

    /** "lue" and "nue" are typed for lüe and nüe; the list has them with a v. */
    private fun spell(s: String) = s.replace("lue", "lve").replace("nue", "nve")

    /** Pinyin that makes no sense as typed ("nihoa"): the best reading with two letters swapped or one next-door key. */
    private fun slip(r: String, asTyped: Candidate?): Candidate? {
        if (r.length !in 4..16) return null
        val typed = asTyped?.score ?: Int.MAX_VALUE
        // Common enough as it is (about 9 a letter-pair of pinyin): nothing to fix.
        if (typed < 1900 * r.length) return null
        var best: Candidate? = null
        fun look(s: String) {
            val c = paths(lattice(s, IntArray(0), null), s, 1).firstOrNull() ?: return
            if (c.score < (best?.score ?: Int.MAX_VALUE)) best = c
        }
        for (i in 0 until r.length - 1) if (r[i] != r[i + 1]) look(r.substring(0, i) + r[i + 1] + r[i] + r.substring(i + 2))
        for (i in r.indices) for (c in NEAR[r[i]].orEmpty()) look(r.substring(0, i) + c + r.substring(i + 1))
        return best?.takeIf { it.score + 5000 < typed }
    }

    companion object {
        /** Mozc's id for ordinary nouns. */
        private const val NOUN = 1851
        private const val MOST_WORDS = 60
        const val MOST_LETTERS = 80
        private val NEAR: Map<Char, String> = buildMap {
            val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
            for (row in rows) for ((i, c) in row.withIndex()) put(c, listOfNotNull(row.getOrNull(i - 1), row.getOrNull(i + 1)).joinToString(""))
        }

        fun load(input: InputStream): SentenceConverter {
            val magic = ByteArray(4); var got = 0
            while (got < 4) { val n = input.read(magic, got, 4 - got); require(n > 0); got += n }
            require(String(magic, Charsets.US_ASCII) == "KBS1") { "not a sentence file" }
            val s = Reader(InflaterInputStream(input, java.util.zip.Inflater(), 1 shl 16))
            val kind = s.int(); val keys = s.int(); val entries = s.int(); val size = s.int(); val pairs = s.int()
            val keyAt = IntArray(keys + 1)
            var bytes = ByteArray(keys * 9); var end = 0
            for (k in 0 until keys) {
                val shared = s.byte(); val more = s.byte()
                if (end + shared + more > bytes.size) bytes = bytes.copyOf(bytes.size * 3 / 2 + 256)
                if (shared > 0) System.arraycopy(bytes, keyAt[k - 1], bytes, end, shared)
                s.fill(bytes, end + shared, more)
                keyAt[k] = end; end += shared + more
            }
            keyAt[keys] = end
            val entryAt = IntArray(keys + 1)
            for (k in 0 until keys) entryAt[k + 1] = entryAt[k] + s.byte()
            val cost = s.chars(entries)
            val left = if (kind == 1) s.chars(entries) else CharArray(entries)
            val right = if (kind == 1) s.chars(entries) else CharArray(entries)
            val textSize = s.int()
            val kinds = s.bytes(entries)
            val textAt = IntArray(entries + 1)
            for (e in 0 until entries) { val n = kinds[e].toInt() and 0xFF; textAt[e + 1] = textAt[e] + if (n == 255) 0 else n }
            val texts = s.bytes(textSize)
            val table = s.bytes(size * size)
            val pairAt = IntArray(if (kind == 2) entries + 2 else 0)
            if (kind == 2) s.chars(entries + 1).forEachIndexed { i, c -> pairAt[i + 1] = pairAt[i] + c.code }
            val words = IntArray(pairs) { s.int() }
            val gains = s.bytes(pairs)
            return SentenceConverter(kind == 1, bytes.copyOf(end), keyAt, entryAt, cost, left, right, texts, textAt, kinds, table, size, pairAt, words, gains)
        }

        private class Reader(private val input: InputStream) {
            private val buf = ByteArray(1 shl 16); private var at = 0; private var end = 0
            fun byte(): Int { if (at == end) { end = input.read(buf); require(end > 0) { "short file" }; at = 0 }; return buf[at++].toInt() and 0xFF }
            fun int() = byte() or (byte() shl 8) or (byte() shl 16) or (byte() shl 24)
            fun chars(n: Int) = CharArray(n) { (byte() or (byte() shl 8)).toChar() }
            fun fill(to: ByteArray, from: Int, n: Int) { for (i in from until from + n) to[i] = byte().toByte() }
            fun bytes(n: Int) = ByteArray(n).also { fill(it, 0, n) }
        }
    }
}
