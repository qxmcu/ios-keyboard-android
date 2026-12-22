package org.iosclone.keyboard.dictionary

import android.content.Context
import org.iosclone.keyboard.layout.LanguageLayout
import java.io.File

/**
 * Your own word lists (Settings › Word Lists › Import), one per keyboard language. Their
 * words are never "corrected", show up as completions and can be swiped. Keyboards
 * without a built-in dictionary (Hindi, Thai) use the list as their whole dictionary.
 *
 * Accepts plain lists (one word per line), "word count" / "word<TAB>count" lines and
 * Android's dictionary text format (" word=hello,f=120"). Lines starting with # are skipped.
 */
object ImportedDictionaries {
    const val MAX_WORDS = 200_000

    /** Languages a list can be added to (Chinese, Japanese and Korean build words differently). */
    fun canImport(language: LanguageLayout) = language !in setOf(LanguageLayout.CHINESE_PINYIN, LanguageLayout.JAPANESE, LanguageLayout.KOREAN)

    private fun dir(context: Context) = File(context.filesDir, "imported_dicts")
    fun file(context: Context, language: LanguageLayout) = File(dir(context), language.name + ".txt")
    fun has(context: Context, language: LanguageLayout) = file(context, language).let { it.isFile && it.length() > 0 }

    /** Languages that have a list, with how many words each holds. */
    fun list(context: Context): List<Pair<LanguageLayout, Int>> = LanguageLayout.entries.filter { has(context, it) }
        .map { it to try { file(context, it).useLines { l -> l.count() } } catch (_: Exception) { 0 } }

    fun delete(context: Context, language: LanguageLayout): Boolean = file(context, language).delete()

    /** The words of a line, with a 1..255 frequency, or null to skip it. */
    fun parseLine(raw: String): Pair<String, Int>? {
        val line = raw.trim().removePrefix("﻿")
        if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) return null
        // Android dictionary text: " word=hello,f=120,flags=,originalFreq=120"
        if (line.startsWith("word=")) {
            val parts = line.split(',').associate { p -> p.substringBefore('=').trim() to p.substringAfter('=', "").trim() }
            val w = parts["word"].orEmpty()
            if (parts.containsKey("not_a_word") && parts["not_a_word"] == "true") return null
            return clean(w)?.let { it to (parts["f"]?.toIntOrNull() ?: 128).coerceIn(1, 255) }
        }
        if (line.startsWith("dictionary=") || line.startsWith("shortcut=") || line.startsWith("bigram=")) return null
        val cut = line.indexOfFirst { it == '\t' || it == ' ' || it == ',' || it == ';' }
        val word = if (cut < 0) line else line.substring(0, cut)
        val rest = if (cut < 0) "" else line.substring(cut + 1).trim()
        val count = rest.takeWhile { it.isDigit() }.toLongOrNull()
        val freq = when {
            count == null -> 128
            count <= 255 -> count.toInt().coerceAtLeast(1)
            else -> (kotlin.math.ln(count.toDouble()) * 10).toInt().coerceIn(1, 255)
        }
        return clean(word)?.let { it to freq }
    }

    private fun clean(w: String): String? {
        val t = w.trim().lowercase()
        if (t.length < 1 || t.length > 48) return null
        if (!t.any { it.isLetter() }) return null
        if (!t.all { it.isLetter() || it == '\'' || it == '’' || it == '-' || Character.getType(it) == Character.NON_SPACING_MARK.toInt() || Character.getType(it) == Character.COMBINING_SPACING_MARK.toInt() }) return null
        return t
    }

    /** Reads [text] and saves it as [language]'s list (replacing an older one). Returns the number of words. */
    fun import(context: Context, language: LanguageLayout, lines: Sequence<String>): Int {
        val best = LinkedHashMap<String, Int>()
        for (l in lines) {
            val (w, f) = parseLine(l) ?: continue
            if (best.size >= MAX_WORDS && w !in best) continue
            best[w] = maxOf(best[w] ?: 0, f)
        }
        if (best.isEmpty()) return 0
        dir(context).mkdirs()
        val tmp = File(dir(context), language.name + ".tmp")
        tmp.bufferedWriter().use { out ->
            for ((w, f) in best.entries.sortedByDescending { it.value }) { out.write(w); out.write("\t"); out.write(countFor(f).toString()); out.write("\n") }
        }
        val dest = file(context, language)
        dest.delete()
        if (!tmp.renameTo(dest)) { tmp.copyTo(dest, overwrite = true); tmp.delete() }
        return best.size
    }

    /** What a file holds, before anything is saved (the preview sheet). */
    data class Parsed(
        val words: LinkedHashMap<String, Int>,
        /** Lines left out, by reason: "empty", "comment", "too long", "not letters". */
        val skipped: Map<String, Int>,
        /** Gboard shortcuts (shortcut → word), for Text Replacement. */
        val shortcuts: List<Pair<String, String>>,
        /** "text", "csv", "gboard" or "json". */
        val format: String,
    )

    /** Why a line can't be used, or null when it holds a word. */
    private fun skipReason(raw: String): String {
        val line = raw.trim().removePrefix("\uFEFF")
        if (line.isEmpty()) return "empty"
        if (line.startsWith("#") || line.startsWith("//") || line.startsWith("dictionary=") || line.startsWith("shortcut=") ||
            line.startsWith("bigram=")) return "comment"
        val word = if (line.startsWith("word=")) line.substringAfter("word=").substringBefore(',')
            else line.substringBefore('\t').substringBefore(' ').substringBefore(',').substringBefore(';')
        return if (word.trim().length > 48) "too long" else "not letters"
    }

    /**
     * Reads a picked file: a plain or counted list, CSV ("word,count", header skipped),
     * Gboard's personal dictionary export (a ZIP with dictionary.txt) or this keyboard's own
     * learned-words JSON.
     */
    fun parse(bytes: ByteArray): Parsed {
        val words = LinkedHashMap<String, Int>()
        val skipped = LinkedHashMap<String, Int>()
        val shortcuts = ArrayList<Pair<String, String>>()
        fun put(w: String, f: Int) { if (words.size < MAX_WORDS || w in words) words[w] = maxOf(words[w] ?: 0, f) }
        fun skip(reason: String) { skipped[reason] = (skipped[reason] ?: 0) + 1 }
        // Gboard: a ZIP holding dictionary.txt ("word<TAB>shortcut<TAB>locale").
        if (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            var text: String? = null
            try {
                java.util.zip.ZipInputStream(bytes.inputStream()).use { z ->
                    while (true) {
                        val e = z.nextEntry ?: break
                        if (!e.isDirectory && e.name.substringAfterLast('/').endsWith(".txt")) { text = z.readBytes().toString(Charsets.UTF_8); break }
                    }
                }
            } catch (_: Exception) {}
            for (l in text.orEmpty().lines()) {
                val t = l.trim()
                if (t.isEmpty()) { skip("empty"); continue }
                if (t.startsWith("#")) { skip("comment"); continue }
                val cols = l.split('\t')
                // A shortcut's phrase can be anything ("On my way!"), not only a word.
                val sc = cols.getOrNull(1)?.trim().orEmpty()
                if (sc.isNotEmpty()) shortcuts += sc to cols[0].trim()
                val w = clean(cols[0])
                if (w == null) { if (sc.isEmpty()) skip(skipReason(cols[0])); continue }
                put(w, 128)
            }
            return Parsed(words, skipped, shortcuts, "gboard")
        }
        val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        // This keyboard's learned-words export: {"user_words":[{"word":…,"freq":…}]}.
        if (text.trimStart().startsWith("{")) {
            try {
                val arr = org.json.JSONObject(text).optJSONArray("user_words")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val w = clean(o.optString("word"))
                        if (w == null) skip("not letters") else put(w, o.optInt("freq", 128).coerceIn(1, 255))
                    }
                    return Parsed(words, skipped, shortcuts, "json")
                }
            } catch (_: Exception) {}
        }
        val lines = text.lines()
        val first = lines.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        val csv = first.count { it == ',' } >= 1 && !first.startsWith("word=")
        lines.forEachIndexed { i, l ->
            // CSV header ("word,count", "Word,Frequency"…): its second field isn't a number.
            if (csv && l.trim() == first && i == lines.indexOfFirst { it.isNotBlank() } &&
                first.substringAfter(',').trim().takeWhile { it != ',' }.toLongOrNull() == null &&
                first.substringAfter(',').isNotBlank()) { skip("comment"); return@forEachIndexed }
            if (i == lines.lastIndex && l.isEmpty()) return@forEachIndexed
            val parsed = parseLine(l)
            if (parsed == null) skip(skipReason(l)) else put(parsed.first, parsed.second)
        }
        return Parsed(words, skipped, shortcuts, if (csv) "csv" else "text")
    }

    /** Saves [words] as [language]'s list: added to the list there (keeping the higher count) or replacing it. */
    fun save(context: Context, language: LanguageLayout, words: Map<String, Int>, merge: Boolean): Int {
        val counts = LinkedHashMap<String, Long>()
        if (merge) counts.putAll(words(context, language))
        for ((w, f) in words) counts[w] = maxOf(counts[w] ?: 0L, countFor(f))
        return writeCounts(context, language, counts)
    }

    private fun writeCounts(context: Context, language: LanguageLayout, counts: Map<String, Long>): Int {
        if (counts.isEmpty()) { delete(context, language); return 0 }
        dir(context).mkdirs()
        val tmp = File(dir(context), language.name + ".tmp")
        tmp.bufferedWriter().use { out ->
            for ((w, c) in counts.entries.sortedByDescending { it.value }.take(MAX_WORDS)) { out.write(w); out.write("\t"); out.write(c.toString()); out.write("\n") }
        }
        val dest = file(context, language)
        dest.delete()
        if (!tmp.renameTo(dest)) { tmp.copyTo(dest, overwrite = true); tmp.delete() }
        return minOf(counts.size, MAX_WORDS)
    }

    /** The list's words, most common first (the Word List editor). */
    fun wordList(context: Context, language: LanguageLayout): List<String> {
        val f = file(context, language)
        if (!f.isFile) return emptyList()
        return try { f.useLines { l -> l.mapNotNull { it.substringBefore('\t').takeIf { w -> w.isNotEmpty() } }.toList() } } catch (_: Exception) { emptyList() }
    }

    /** Adds one word (false when it isn't a word). */
    fun addWord(context: Context, language: LanguageLayout, word: String): Boolean {
        val w = clean(word) ?: return false
        val counts = LinkedHashMap(words(context, language))
        counts[w] = maxOf(counts[w] ?: 0L, countFor(128))
        writeCounts(context, language, counts)
        return true
    }

    fun removeWord(context: Context, language: LanguageLayout, word: String) {
        val counts = LinkedHashMap(words(context, language))
        if (counts.remove(word) != null) writeCounts(context, language, counts)
    }

    /** One word per line, for sharing. */
    fun exportText(context: Context, language: LanguageLayout): String = wordList(context, language).joinToString("\n", postfix = "\n")

    /** Frequency 1..255 → a corpus-like count (a list word ranks like a fairly common word). */
    fun countFor(freq: Int): Long = 20_000L + freq.coerceIn(1, 255) * 1_500L

    /** The list as "word<TAB>count" lines for the lexicon, or null. */
    fun stream(context: Context, language: LanguageLayout): java.io.InputStream? =
        file(context, language).takeIf { it.isFile && it.length() > 0 }?.inputStream()

    /** word → count, for merging into a built-in dictionary. */
    fun words(context: Context, language: LanguageLayout): Map<String, Long> {
        val f = file(context, language)
        if (!f.isFile) return emptyMap()
        val out = HashMap<String, Long>()
        try {
            f.useLines { lines -> for (l in lines) { val t = l.indexOf('\t'); if (t > 0) out[l.substring(0, t)] = l.substring(t + 1).toLongOrNull() ?: countFor(128) } }
        } catch (_: Exception) {}
        return out
    }
}
