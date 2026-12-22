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
        "iêu", "yêu", "oai", "oay", "oeo", "uây", "uôi", "uya", "uyê", "uyu", "ươi", "ươu",
    )
    private val NEEDS_ENDING = setOf("iê", "yê", "uô", "ươ", "uyê")
    private val ENDINGS = listOf("ch", "ng", "nh", "c", "m", "n", "p", "t", "")
    private val STOP_ENDINGS = setOf("c", "ch", "p", "t")

    private class Letter(var base: Char, val upper: Boolean)

    /** Raw keys of one word → the Vietnamese word (or the raw keys if they can't be one). */
    fun compose(raw: String, method: Method, style: ToneStyle = ToneStyle.MODERN): String = compose(raw, method, style, partial = false)

    /**
     * [partial]: the word is still being typed, so a beginning of a valid syllable is enough
     * ("viê" on the way to "việt"). Off when the word is finished.
     */
    fun compose(raw: String, method: Method, style: ToneStyle, partial: Boolean): String {
        if (raw.isEmpty()) return raw
        val letters = ArrayList<Letter>()
        var tone = 0
        var cancelled = false
        // What the previous key changed, so the same key right after can undo it.
        var lastKey: Char? = null
        var snapshot: List<Pair<Char, Boolean>> = emptyList()
        var snapshotTone = 0

        fun hasVowel() = letters.any { it.base in VOWELS }
        fun append(c: Char) { letters.add(Letter(c.lowercaseChar(), c.isUpperCase())) }
        fun lastIndex(pred: (Char) -> Boolean): Int = letters.indexOfLast { pred(it.base) }
        fun horn(): Boolean {
            // uo / uơ / ưo → ươ
            for (i in letters.size - 2 downTo 0) {
                val a = letters[i].base; val b = letters[i + 1].base
                if ((a == 'u' || a == 'ư') && (b == 'o' || b == 'ơ') && !(a == 'ư' && b == 'ơ')) {
                    letters[i].base = 'ư'; letters[i + 1].base = 'ơ'; return true
                }
            }
            return false
        }

        for (key in raw) {
            val k = key.lowercaseChar()
            val before = letters.map { it.base to it.upper }
            val toneBefore = tone
            // Same key again right after the change it made: undo it and type the key.
            if (lastKey == k) {
                letters.clear(); snapshot.forEach { (b, u) -> letters.add(Letter(b, u)) }
                tone = snapshotTone
                append(key)
                cancelled = true
                lastKey = null
                continue
            }
            var changed = false
            if (method == Method.TELEX) when (k) {
                'a', 'e', 'o' -> {
                    val i = lastIndex { it == k }
                    if (i >= 0) { letters[i].base = when (k) { 'a' -> 'â'; 'e' -> 'ê'; else -> 'ô' }; changed = true }
                }
                'w' -> {
                    if (horn()) changed = true
                    else {
                        val i = lastIndex { it == 'a' || it == 'o' || it == 'u' }
                        if (i >= 0) { letters[i].base = when (letters[i].base) { 'a' -> 'ă'; 'o' -> 'ơ'; else -> 'ư' }; changed = true }
                        else if (!hasVowel()) { letters.add(Letter('ư', key.isUpperCase())); changed = true }
                    }
                }
                'd' -> if (letters.size >= 1 && letters[0].base == 'd') { letters[0].base = 'đ'; changed = true }
                's', 'f', 'r', 'x', 'j' -> if (hasVowel()) { tone = "sfrxj".indexOf(k) + 1; changed = true }
                'z' -> if (tone != 0) { tone = 0; changed = true }
            } else if (letters.isNotEmpty()) when (k) {
                '1', '2', '3', '4', '5' -> if (hasVowel()) { tone = k - '0'; changed = true }
                '0' -> if (tone != 0) { tone = 0; changed = true }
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
                '8' -> { val i = lastIndex { it == 'a' }; if (i >= 0) { letters[i].base = 'ă'; changed = true } }
                '9' -> if (letters[0].base == 'd') { letters[0].base = 'đ'; changed = true }
            }
            if (changed) { lastKey = k; snapshot = before; snapshotTone = toneBefore }
            else { append(key); lastKey = null }
        }

        val word = build(letters, tone, style)
        if (cancelled) return word
        val ok = if (partial) isValidPrefix(word) else isValidSyllable(word)
        return if (ok) word else raw
    }

    private fun build(letters: List<Letter>, tone: Int, style: ToneStyle): String {
        val bases = letters.map { it.base }
        val at = if (tone == 0) -1 else tonePosition(bases, style)
        val sb = StringBuilder()
        letters.forEachIndexed { i, l ->
            val c = if (i == at) TONES[l.base]?.get(tone) ?: l.base else l.base
            sb.append(if (l.upper) c.uppercaseChar() else c)
        }
        return Normalizer.normalize(sb, Normalizer.Form.NFC)
    }

    /** Index of the letter that carries the tone mark, or -1 if there is no vowel. */
    private fun tonePosition(b: List<Char>, style: ToneStyle): Int {
        var start = -1
        for (i in b.indices) {
            if (b[i] !in VOWELS) continue
            // The u of "qu" and the i of "gi" before another vowel belong to the consonant.
            if (i == 1 && b[i] == 'u' && b[0] == 'q') continue
            if (i == 1 && b[i] == 'i' && b[0] == 'g' && b.getOrNull(2)?.let { it in VOWELS } == true) continue
            start = i; break
        }
        if (start < 0) return -1
        var end = start
        while (end + 1 < b.size && b[end + 1] in VOWELS) end++
        val group = (start..end).toList()
        val marked = group.lastOrNull { b[it] in MARKED }
        if (marked != null) return marked
        if (end + 1 < b.size) return end
        return when (group.size) {
            1 -> start
            2 -> {
                val pair = "${b[start]}${b[end]}"
                if (style == ToneStyle.MODERN && pair in setOf("oa", "oe", "uy")) end else start
            }
            else -> start + 1
        }
    }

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
                if (e.isEmpty()) { if (GROUPS.any { it.startsWith(v) }) return true }
                else if (v in GROUPS && ENDINGS.any { it.startsWith(e) }) return true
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
