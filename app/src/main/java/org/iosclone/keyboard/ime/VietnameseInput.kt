package org.iosclone.keyboard.ime

import java.text.Normalizer

/**
 * Vietnamese typing (Telex and VNI). The raw keys of the word being typed (for example
 * `vieetj`) are kept, and the Vietnamese word is rebuilt from scratch on every key by
 * [compose]. That keeps double-press cancel, backspace and English words simple.
 * Pure Kotlin, no Android.
 */
object VietnameseInput {
    enum class Method { TELEX, VNI }
    enum class ToneStyle { MODERN, CLASSIC }

    private const val VOWELS = "aăâeêioôơuưy"
    private const val MARKED = "ăâêôơư"

    /** Each vowel with no tone, sắc, huyền, hỏi, ngã, nặng. */
    private val TONES = mapOf(
        'a' to "aáàảãạ", 'ă' to "ăắằẳẵặ", 'â' to "âấầẩẫậ",
        'e' to "eéèẻẽẹ", 'ê' to "êếềểễệ", 'i' to "iíìỉĩị",
        'o' to "oóòỏõọ", 'ô' to "ôốồổỗộ", 'ơ' to "ơớờởỡợ",
        'u' to "uúùủũụ", 'ư' to "ưứừửữự", 'y' to "yýỳỷỹỵ",
    )
    /** Toned vowel → (base vowel, tone). */
    private val UNTONE: Map<Char, Pair<Char, Int>> = buildMap {
        for ((base, forms) in TONES) forms.forEachIndexed { t, c -> put(c, base to t) }
    }

    private val ONSETS = listOf("ngh", "ng", "nh", "gh", "gi", "kh", "ph", "qu", "th", "tr", "ch",
        "b", "c", "d", "đ", "g", "h", "k", "l", "m", "n", "p", "r", "s", "t", "v", "x", "")
    private val GROUPS = setOf(
        "a", "ă", "â", "e", "ê", "i", "o", "ô", "ơ", "u", "ư", "y",
        "ai", "ao", "au", "ay", "âu", "ây", "eo", "êu", "ia", "iê", "iu", "oa", "oă", "oe", "oi", "ôi", "ơi", "oo",
        "ua", "uâ", "uê", "ui", "uô", "uy", "ưa", "ưi", "ưu", "ươ", "yê",
        "iêu", "yêu", "oai", "oao", "oay", "oeo", "uây", "uêu", "uôi", "uơ", "uya", "uyê", "uyu", "ươi", "ươu",
    )
    /** The same groups with plain letters: "uo" on the way to "uô" or "ươ". */
    private val PLAIN_GROUPS = GROUPS.map(::plain).toSet()
    /** Two vowels that never take a final consonant: their tone stays put when one is added by mistake ("chàog"). */
    private val NO_ENDING = setOf("ai", "ao", "au", "ay", "eo", "ia", "iu", "oi", "ua", "ui")
    private val NEEDS_ENDING = setOf("iê", "yê", "uô", "ươ", "uyê")
    private val ENDINGS = listOf("ch", "ng", "nh", "c", "m", "n", "p", "t", "")
    private val STOP_ENDINGS = setOf("c", "ch", "p", "t")

    private class Letter(var base: Char, val upper: Boolean)

    private fun plain(w: String) = String(CharArray(w.length) { i -> when (w[i]) { 'ă', 'â' -> 'a'; 'ê' -> 'e'; 'ô', 'ơ' -> 'o'; 'ư' -> 'u'; else -> w[i] } })

    /** Raw keys of one word → the Vietnamese word (or the raw keys if they can't be one). */
    fun compose(raw: String, method: Method, style: ToneStyle = ToneStyle.MODERN): String = compose(raw, method, style, partial = false)

    /**
     * [partial]: the word is still being typed, so a beginning of a valid syllable is enough
     * ("viê" on the way to "việt"). Off when the word is finished.
     *
     * A slip doesn't undo the word: "chaofg" is "chàog", so one backspace fixes it. The raw
     * keys come back only for words that aren't Vietnamese: [english] knows them (or their
     * beginning while typing), and so does the shape (more syllables than Vietnamese words have).
     */
    fun compose(raw: String, method: Method, style: ToneStyle, partial: Boolean, english: (String) -> Boolean = { false }): String {
        if (raw.isEmpty()) return raw
        val letters = ArrayList<Letter>()
        // The tone of each syllable (normally one; two when a space was missed: "xinchào").
        var tones = HashMap<Int, Int>()
        var toneOff = false            // a tone key was pressed twice ("ass" → "as"): the rest is plain
        var markOff: Char? = null
        var cancelled = false
        // What the previous key changed, so the same key right after can undo it.
        var lastKey: Char? = null
        var lastWasTone = false
        var snapshot: List<Pair<Char, Boolean>> = emptyList()
        var snapshotTones = HashMap<Int, Int>()

        fun hasVowel() = letters.any { it.base in VOWELS }
        fun append(c: Char) { letters.add(Letter(c.lowercaseChar(), c.isUpperCase())) }
        /** Consonants after the last vowel can still end a syllable, so a mark may go back to that vowel. */
        fun open(): Boolean {
            val e = letters.takeLastWhile { it.base !in VOWELS }.map { it.base }.joinToString("")
            return e == "k" || ENDINGS.any { it.startsWith(e) }
        }
        fun lastIndex(pred: (Char) -> Boolean): Int = if (open()) letters.indexOfLast { pred(it.base) } else -1
        fun horn(): Boolean {
            if (!open()) return false
            // uo / uơ / ưo → ươ; ua → ưa; uu → ưu (never the u of "qu")
            for (i in letters.size - 2 downTo 0) {
                val a = letters[i].base; val b = letters[i + 1].base
                if (i > 0 && letters[i - 1].base == 'q') continue
                if ((a == 'u' || a == 'ư') && (b == 'o' || b == 'ơ') && !(a == 'ư' && b == 'ơ')) {
                    letters[i].base = 'ư'; letters[i + 1].base = 'ơ'; return true
                }
                if (a == 'u' && (b == 'a' || b == 'u') && i + 2 == letters.size) { letters[i].base = 'ư'; return true }
            }
            return false
        }
        fun mark(from: Char, to: Char): Boolean { val i = lastIndex { it == from }; if (i >= 0) letters[i].base = to; return i >= 0 }
        fun setTone(t: Int): Boolean {
            if (toneOff || !hasVowel()) return false
            val c = clusters(letters.map { it.base }).size - 1
            if (t == 0) return (tones[c] ?: 0) != 0 && tones.remove(c) != null
            tones[c] = t; return true
        }
        fun stroke(): Boolean {
            val i = when {
                letters.isEmpty() -> -1
                letters.last().base == 'd' -> letters.size - 1
                letters[0].base == 'd' && open() -> 0
                else -> -1
            }
            if (i >= 0) letters[i].base = 'đ'
            return i >= 0
        }

        for (key in raw) {
            val k = key.lowercaseChar()
            val before = letters.map { it.base to it.upper }
            val tonesBefore = HashMap(tones)
            // Same key again right after the change it made: undo it and type the key.
            if (lastKey == k) {
                letters.clear(); snapshot.forEach { (b, u) -> letters.add(Letter(b, u)) }
                tones = HashMap(snapshotTones)
                append(key)
                cancelled = true
                if (lastWasTone) toneOff = true else markOff = k
                lastKey = null
                continue
            }
            var changed = false
            var tone = false
            if (k == markOff) { append(key); continue }
            if (method == Method.TELEX) when (k) {
                'a' -> changed = mark('a', 'â')
                'e' -> changed = mark('e', 'ê')
                // Not in "oeo" and "oao" (ngoèo, ngoao).
                'o' -> changed = letters.lastOrNull()?.base.let { it != 'a' && it != 'e' } && mark('o', 'ô')
                'w' -> {
                    if (horn()) changed = true
                    else {
                        val i = lastIndex { it == 'a' || it == 'o' || it == 'u' }
                        if (i >= 0) { letters[i].base = when (letters[i].base) { 'a' -> 'ă'; 'o' -> 'ơ'; else -> 'ư' }; changed = true }
                        else if (!hasVowel()) { letters.add(Letter('ư', key.isUpperCase())); changed = true }
                    }
                }
                'd' -> changed = stroke()
                's', 'f', 'r', 'x', 'j' -> { changed = setTone("sfrxj".indexOf(k) + 1); tone = changed }
                'z' -> { changed = setTone(0); tone = changed }
            } else if (letters.isNotEmpty()) when (k) {
                '0', '1', '2', '3', '4', '5' -> { changed = setTone(k - '0'); tone = changed }
                '6' -> {
                    val i = lastIndex { it == 'a' || it == 'e' || it == 'o' }
                    if (i >= 0) { letters[i].base = when (letters[i].base) { 'a' -> 'â'; 'e' -> 'ê'; else -> 'ô' }; changed = true }
                }
                '7' -> {
                    if (horn()) changed = true
                    else {
                        val i = lastIndex { it == 'o' || it == 'u' }
                        if (i >= 0) { letters[i].base = if (letters[i].base == 'o') 'ơ' else 'ư'; changed = true }
                    }
                }
                '8' -> changed = mark('a', 'ă')
                '9' -> changed = stroke()
            }
            if (changed) { lastKey = k; lastWasTone = tone; snapshot = before; snapshotTones = tonesBefore }
            else { append(key); lastKey = null }
        }

        // "ưo" and "uơ" + a letter are always "ươ" ("dduwocj" → "được"); "uơ" ends "thuở" and "huơ".
        for (i in 0 until letters.size - 1) {
            val a = letters[i].base; val b = letters[i + 1].base
            if (i > 0 && letters[i - 1].base == 'q') continue
            val last = i + 2 == letters.size
            if (a == 'ư' && b == 'o') letters[i + 1].base = 'ơ'
            else if (a == 'u' && b == 'ơ' && !last) letters[i].base = 'ư'
            if (last && letters[i].base == 'ư' && letters[i + 1].base == 'ơ' &&
                letters.subList(0, i).map { it.base }.joinToString("") in setOf("h", "th", "kh")) letters[i].base = 'u'
        }

        val word = build(letters, tones, style)
        if (cancelled || word == raw) return word
        if (if (partial) isValidPrefix(word) else isValidSyllable(word)) return word
        return if (!english(raw) && nearlyVietnamese(word, partial)) word else raw
    }

    /** Not a real syllable, but close: one syllable with a slip in it, or two with a missed space. */
    private fun nearlyVietnamese(word: String, partial: Boolean): Boolean {
        val (w, _) = untone(word)
        if (w.any { it in "fjwz" || it.isDigit() && w[0] !in FIRST_LETTERS }) return false
        if (clusters(w.toList()).size <= 1) return true
        return (1 until word.length).any { i ->
            val rest = word.substring(i)
            isValidSyllable(word.substring(0, i)) && (isValidSyllable(rest) || partial && isValidPrefix(rest))
        }
    }
    private val FIRST_LETTERS = (ONSETS.filter { it.isNotEmpty() }.map { it[0] } + VOWELS.toList()).toSet()

    /** Runs of vowels: a Vietnamese syllable has one. */
    private fun clusters(b: List<Char>): List<IntRange> {
        val out = ArrayList<IntRange>()
        var i = 0
        while (i < b.size) {
            if (b[i] !in VOWELS) { i++; continue }
            val start = i
            while (i < b.size && b[i] in VOWELS) i++
            out += start until i
        }
        return out
    }

    /**
     * The raw keys that type [word], so typing can go on in a word that is already there
     * (another tone, a forgotten mark). Null when no keys give exactly this word.
     */
    fun rawFor(word: String, method: Method, style: ToneStyle, english: (String) -> Boolean = { false }): String? {
        if (word.isEmpty() || word.any { !it.isLetter() }) return null
        val sb = StringBuilder()
        var tone = 0
        var lastBase = ' '
        val telex = method == Method.TELEX
        for (ch in Normalizer.normalize(word, Normalizer.Form.NFC)) {
            val (base, t) = UNTONE[ch.lowercaseChar()] ?: (ch.lowercaseChar() to 0)
            if (t != 0) tone = t
            val letter = if (base == 'đ') 'd' else plain(base.toString())[0]
            if (telex && base == 'o' && lastBase == 'o') sb.append('o') // "xoong" is typed xooong
            lastBase = base
            sb.append(if (ch.isUpperCase()) letter.uppercaseChar() else letter)
            when (base) {
                'â', 'ê', 'ô' -> sb.append(if (telex) letter else '6')
                'ơ', 'ư' -> sb.append(if (telex) 'w' else '7')
                'ă' -> sb.append(if (telex) 'w' else '8')
                'đ' -> sb.append(if (telex) 'd' else '9')
            }
        }
        if (tone != 0) sb.append(if (telex) "sfrxj"[tone - 1] else '0' + tone)
        val raw = sb.toString()
        return raw.takeIf { compose(it, method, style, partial = true, english = english) == Normalizer.normalize(word, Normalizer.Form.NFC) }
    }

    /**
     * Backspace: takes away the last letter you see, never just its tone (z does that). Returns
     * the raw keys of what is left ("" for nothing), or null when no keys give it.
     */
    fun backspace(raw: String, method: Method, style: ToneStyle, english: (String) -> Boolean = { false }): String? {
        val target = compose(raw, method, style, partial = true, english = english).dropLast(1)
        if (target.isEmpty()) return ""
        for (n in raw.length - 1 downTo 1) {
            val r = raw.substring(0, n)
            if (compose(r, method, style, partial = true, english = english) == target) return r
        }
        return rawFor(target, method, style, english)
    }

    private fun build(letters: List<Letter>, tones: Map<Int, Int>, style: ToneStyle): String {
        val bases = letters.map { it.base }
        val groups = if (tones.isEmpty()) emptyList() else clusters(bases)
        val at = tones.entries.associate { (c, tone) -> tonePosition(bases, groups[c], style) to tone }
        val sb = StringBuilder()
        letters.forEachIndexed { i, l ->
            val c = at[i]?.let { TONES[l.base]?.get(it) } ?: l.base
            sb.append(if (l.upper) c.uppercaseChar() else c)
        }
        return Normalizer.normalize(sb, Normalizer.Form.NFC)
    }

    /** Index of the letter in the vowel run [run] that carries the tone mark. */
    private fun tonePosition(b: List<Char>, run: IntRange, style: ToneStyle): Int {
        var start = run.first
        val end = run.last
        // The u of "qu" and the i of "gi" before another vowel belong to the consonant.
        if (start > 0 && end > start && (b[start] == 'u' && b[start - 1] == 'q' || b[start] == 'i' && start == 1 && b[0] == 'g')) start++
        val group = (start..end).toList()
        val marked = group.lastOrNull { b[it] in MARKED }
        if (marked != null) return marked
        val vowels = group.joinToString("") { b[it].toString() }
        if (end + 1 < b.size && (group.size == 1 || group.size == 2 && vowels !in NO_ENDING || vowels == "uye")) return end
        return when (group.size) {
            1 -> start
            2 -> {
                if (style == ToneStyle.MODERN && vowels in setOf("oa", "oe", "uy")) end else start
            }
            else -> start + 1
        }
    }

    /** Lower-cased, without tone and marks: "được" → "duoc". */
    fun bare(word: String): String = plain(untone(word).first).replace('đ', 'd')

    /** Lower-cased, tone removed, plus the tone (0–5). */
    private fun untone(word: String): Pair<String, Int> {
        var tone = 0
        val sb = StringBuilder()
        for (ch in Normalizer.normalize(word.lowercase(), Normalizer.Form.NFC)) {
            val u = UNTONE[ch]
            if (u != null) { sb.append(u.first); if (u.second != 0) tone = u.second } else sb.append(ch)
        }
        return sb.toString() to tone
    }

    /** True if [word] (any case, with or without a tone mark) is one Vietnamese syllable. */
    fun isValidSyllable(word: String): Boolean {
        if (word.isEmpty()) return false
        val (w, tone) = untone(word)
        if (w == "đ") return true
        for (onset in ONSETS) {
            if (!w.startsWith(onset)) continue
            val rest = w.substring(onset.length)
            for (ending in ENDINGS) {
                if (!rest.endsWith(ending) || rest.length == ending.length) continue
                val group = rest.substring(0, rest.length - ending.length)
                if (group !in GROUPS) continue
                if (ending.isEmpty() && group in NEEDS_ENDING) continue
                if (ending in STOP_ENDINGS && tone != 1 && tone != 5) continue
                // "qu" needs a vowel after it that isn't another u; "gi" + i is just "gi".
                if (onset == "qu" && group.startsWith("u")) continue
                return true
            }
        }
        return false
    }

    /** True if [word] is the start of some Vietnamese syllable (used while it's being typed). */
    fun isValidPrefix(word: String): Boolean {
        if (word.isEmpty()) return true
        val (w, _) = untone(word)
        if (ONSETS.any { it.startsWith(w) && it.isNotEmpty() }) return true
        for (onset in ONSETS) {
            if (!w.startsWith(onset)) continue
            val rest = w.substring(onset.length)
            if (rest.isEmpty()) return true
            for (split in 1..rest.length) {
                val v = rest.substring(0, split)
                val e = rest.substring(split)
                // Marks may still come ("uo" → "ươ"), so plain letters are compared.
                if (e.isEmpty()) { if (PLAIN_GROUPS.any { it.startsWith(plain(v)) }) return true }
                else if (plain(v) in PLAIN_GROUPS && ENDINGS.any { it.startsWith(e) }) return true
            }
        }
        return false
    }

    /** True if [c] means something in [method] once a word has started (letters always do). */
    fun isComposingKey(c: Char, method: Method, wordStarted: Boolean): Boolean {
        if (c in 'a'..'z' || c in 'A'..'Z') return true
        return method == Method.VNI && wordStarted && c in '0'..'9'
    }
}
