package org.iosclone.keyboard.ui

import org.iosclone.keyboard.dictionary.KeyCenter
import org.iosclone.keyboard.dictionary.TouchPoint
import org.iosclone.keyboard.dictionary.inWord
import org.iosclone.keyboard.layout.KeyboardLayout
import java.io.File
import java.util.Random
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln

/**
 * Synthetic but realistic typing errors for benchmarking autocorrect: a fat-finger
 * slip onto a neighbouring key (touch lands near the key border), a missed letter,
 * an extra neighbouring letter, swapped letters, a missed/doubled double letter, or
 * a space typed as a neighbouring letter ("ofvthe") / missed ("ofthe").
 */
object TypoBenchmark {
    /** Real words in frequency order (the curated glide list). */
    val realWords: List<String> by lazy {
        File("src/main/assets/dictionaries/en_glide.txt").readLines().map { it.substringBefore('\t') }
    }
    private val realSet by lazy { realWords.toHashSet() }

    /** Words sampled evenly in log-rank between 1 and 40k (most typed words are common). */
    fun sampleWords(rnd: Random, n: Int, minLen: Int = 3): List<String> {
        val out = ArrayList<String>()
        while (out.size < n) {
            val r = exp(rnd.nextDouble() * ln(40_000.0)).toInt().coerceIn(0, realWords.size - 1)
            val w = realWords[r]
            if (w.length >= minLen && w.all { it in 'a'..'z' }) out += w
        }
        return out
    }

    private fun neighbours(c: Char, keys: Map<Char, KeyCenter>, kw: Float): List<Char> {
        val k = keys[c] ?: return emptyList()
        return keys.filter { (ch, v) -> ch != c && ch.isLetter() && hypot(v.x - k.x, v.y - k.y) < kw * 1.25f }.keys.toList()
    }

    class Typo(val intended: String, val typed: String, val touches: List<TouchPoint>, val kind: String)

    fun makeTypo(word: String, keys: Map<Char, KeyCenter>, kw: Float, rnd: Random, allowSplit: Boolean = false, second: String? = null, real: Set<String>? = null): Typo? {
        if (word.any { it !in keys }) return null
        val chars = word.toMutableList()
        // Touch points: intended key centre + noise; slips land near the border with the wrong key.
        val tx = ArrayList<Float>(); val ty = ArrayList<Float>()
        fun touch(c: Char, slipFrom: Char? = null) {
            val k = keys[c]!!
            if (slipFrom != null) {
                val s = keys[slipFrom]!!
                tx += k.x + (s.x - k.x) * 0.38f + (rnd.nextGaussian() * kw * 0.08).toFloat()
                ty += k.y + (s.y - k.y) * 0.38f + (rnd.nextGaussian() * kw * 0.08).toFloat()
            } else {
                tx += k.x + (rnd.nextGaussian() * kw * 0.18).toFloat(); ty += k.y + (rnd.nextGaussian() * kw * 0.22).toFloat()
            }
        }
        val p = rnd.nextDouble()
        val typed = StringBuilder()
        var kind: String
        val pos = rnd.nextInt(chars.size)
        when {
            allowSplit && second != null -> {
                kind = if (rnd.nextBoolean()) "missed-space" else "space-slip"
                val full = word + (if (kind == "space-slip") listOf('c', 'v', 'b', 'n')[rnd.nextInt(4)] else "") + second
                for (c in full) typed.append(c)
                for ((i, c) in full.withIndex()) if (kind == "space-slip" && i == word.length) { tx += keys[c]!!.x; ty += keys[c]!!.y + kw * 0.45f } else touch(c)
                return Typo("$word $second", typed.toString(), typed.indices.map { TouchPoint(typed[it], tx[it], ty[it]) }, kind)
            }
            p < 0.42 -> {
                kind = "neighbour"
                val nb = neighbours(chars[pos], keys, kw).takeIf { it.isNotEmpty() } ?: return null
                for ((i, c) in chars.withIndex()) {
                    if (i == pos) { val w = nb[rnd.nextInt(nb.size)]; typed.append(w); touch(w, c) } else { typed.append(c); touch(c) }
                }
            }
            p < 0.62 -> {
                kind = "missed-letter"
                if (chars.size < 4) return null
                for ((i, c) in chars.withIndex()) if (i != pos) { typed.append(c); touch(c) }
            }
            p < 0.76 -> {
                kind = "extra-letter"
                for ((i, c) in chars.withIndex()) {
                    typed.append(c); touch(c)
                    if (i == pos) { val nb = neighbours(c, keys, kw); if (nb.isEmpty()) return null; val x = nb[rnd.nextInt(nb.size)]; typed.append(x); touch(x, c) }
                }
            }
            p < 0.90 -> {
                kind = "swapped"
                if (pos >= chars.size - 1 || chars[pos] == chars[pos + 1]) return null
                val t = chars[pos]; chars[pos] = chars[pos + 1]; chars[pos + 1] = t
                for (c in chars) { typed.append(c); touch(c) }
            }
            else -> {
                kind = "double-letter"
                val dbl = (0 until chars.size - 1).firstOrNull { chars[it] == chars[it + 1] }
                if (dbl != null) chars.removeAt(dbl) else chars.add(pos, chars[pos])
                for (c in chars) { typed.append(c); touch(c) }
            }
        }
        val t = typed.toString()
        if (t == word || t in (real ?: realSet)) return null // a real word: no spell checker can know
        return Typo(word, t, t.indices.map { TouchPoint(t[it], tx[it], ty[it]) }, kind)
    }

    /** Valid words a dictionary may lack: autocorrect must leave them alone once the user has them. */
    val validUnknown = listOf(
        "github", "kotlin", "tiktok", "pfp", "asap", "ikr", "smth", "skibidi", "ohio", "rizzler", "gyatt",
        "fanum", "mewing", "aura", "brainrot", "yeet", "stan", "simp", "sus", "bussin", "slay", "periodt",
        "goated", "mid", "ratio", "npc", "copium", "ong", "deadass", "finna", "tryna", "gonna", "wanna",
        "gotta", "lemme", "gimme", "kinda", "sorta", "dunno", "y'all", "ain't", "imma", "lol", "lmao",
        "nvm", "idc", "wyd", "hbu", "ttyl", "fyi", "omw", "brb", "gtg", "irl", "dm", "dms", "insta",
        "snapchat", "whatsapp", "spotify", "netflix", "youtube", "iphone", "android", "samsung", "xiaomi",
        "pixel", "chatgpt", "gemini", "claude", "openai", "reddit", "discord", "twitch", "minecraft",
        "fortnite", "roblox", "valorant", "covid", "emoji", "emojis", "selfie", "hashtag", "vlog", "podcast"
    )

    /**
     * A badly mashed word: 2–4 taps land on a neighbouring key and 1–2 letters are doubled
     * ("nothing" → "nosjjssjtsj"-like). The touch points sit on the key that was hit, pulled a
     * little toward the intended one, as fast sloppy typing does.
     */
    fun makeMashed(word: String, keys: Map<Char, KeyCenter>, kw: Float, rnd: Random): Typo? {
        if (word.length < 5 || word.any { it !in keys }) return null
        val chars = word.toCharArray()
        val hit = chars.copyOf()
        val slips = 2 + rnd.nextInt(3)
        val positions = (1 until chars.size).shuffled(rnd).take(slips)
        for (p in positions) neighbours(chars[p], keys, kw).takeIf { it.isNotEmpty() }?.let { hit[p] = it[rnd.nextInt(it.size)] }
        val typed = StringBuilder(); val touches = ArrayList<TouchPoint>()
        val doubles = (0 until chars.size).shuffled(rnd).take(1 + rnd.nextInt(2)).toSet()
        for (i in chars.indices) {
            val k = keys[hit[i]]!!; val want = keys[chars[i]]!!
            val reps = if (i in doubles) 2 else 1
            repeat(reps) {
                typed.append(hit[i])
                touches += TouchPoint(hit[i], k.x + (want.x - k.x) * 0.2f + (rnd.nextGaussian() * kw * 0.12).toFloat(),
                    k.y + (want.y - k.y) * 0.2f + (rnd.nextGaussian() * kw * 0.12).toFloat())
            }
        }
        val t = typed.toString()
        if (t == word || t in realSet) return null
        return Typo(word, t, touches, "mashed")
    }
}

/** A slip as made on the keys: Amharic letters take two (the consonant, then its vowel). */
fun keyTypo(w: String, l: KeyboardLayout, kw: Float, rnd: Random, real: Set<String>): TypoBenchmark.Typo? {
    if (!l.language.isEthiopic) return TypoBenchmark.makeTypo(w, l.keyMatrix, kw, rnd, real = real)
    val e = org.iosclone.keyboard.ime.Ethiopic
    val t = TypoBenchmark.makeTypo(e.keysOf(w), l.keyMatrix, kw, rnd, real = emptySet()) ?: return null
    val typed = e.compose(t.typed)
    return if (typed == w || typed in real) null else TypoBenchmark.Typo(w, typed, emptyList(), t.kind)
}

/** A slip in one word of a real sentence, with the words before it. */
class SentenceTypo(val t: TypoBenchmark.Typo, val before: List<String>)

fun sentenceTypos(lines: List<List<String>>, l: KeyboardLayout, n: Int, seed: Long, real: Set<String>): List<SentenceTypo> {
    val kw = l.rows[0][0].bounds.width(); val rnd = Random(seed); val out = ArrayList<SentenceTypo>(); var g = 0
    while (out.size < n && g++ < n * 60) {
        val s = lines[rnd.nextInt(lines.size)]; val i = rnd.nextInt(s.size)
        val w = s[i].lowercase()
        if (w.length < 4 || !w.all { it.inWord() }) continue
        keyTypo(w, l, kw, rnd, real)?.let { out += SentenceTypo(it, s.take(i)) }
    }
    return out
}

