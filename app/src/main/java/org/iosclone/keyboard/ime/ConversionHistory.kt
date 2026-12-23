package org.iosclone.keyboard.ime

import java.io.File

/**
 * What the user chose for a Japanese or Chinese reading, so it comes first next time. Kept on the
 * phone only; the oldest choices go once there are [most].
 */
class ConversionHistory(private val file: File?, private val most: Int = 4000) {
    class Choice(val text: String, val count: Int)

    /** reading → text → times; in both, the latest choice last. */
    private val map = LinkedHashMap<String, LinkedHashMap<String, Int>>()
    private var size = 0
    /** The longest reading in here. */
    var longest = 0; private set
    @Volatile var changed = false; private set

    init {
        try {
            file?.takeIf { it.isFile }?.forEachLine { line ->
                val p = line.split('\t')
                if (p.size == 3) p[2].toIntOrNull()?.let { put(p[0], p[1], it) }
            }
        } catch (_: Exception) {}
        changed = false
    }

    private fun put(reading: String, text: String, count: Int) {
        val words = map.remove(reading) ?: LinkedHashMap()
        if (words.remove(text) == null) size++
        words[text] = count
        map[reading] = words
        longest = maxOf(longest, reading.length)
        while (size > most) {
            val old = map.entries.first()
            old.value.remove(old.value.keys.first()); size--
            if (old.value.isEmpty()) map.remove(old.key)
        }
    }

    @Synchronized fun learn(reading: String, text: String) {
        if (reading.isEmpty() || text.isEmpty() || reading.length > LONGEST || '\t' in text || '\n' in text) return
        put(reading, text, (map[reading]?.get(text) ?: 0) + 1)
        changed = true
    }

    /** The latest choice first. */
    @Synchronized fun forReading(reading: String): List<Choice>? =
        map[reading]?.entries?.map { Choice(it.key, it.value) }?.asReversed()

    @Synchronized fun clear() { map.clear(); size = 0; longest = 0; changed = false; file?.delete() }

    /** Not on the main thread. */
    fun save() {
        val f = file ?: return
        val text = synchronized(this) {
            if (!changed) return
            changed = false
            buildString { for ((r, ws) in map) for ((t, n) in ws) append(r).append('\t').append(t).append('\t').append(n).append('\n') }
        }
        try {
            val tmp = File(f.parentFile, f.name + ".part")
            tmp.writeText(text)
            if (!tmp.renameTo(f)) tmp.delete()
        } catch (_: Exception) {}
    }

    companion object { const val LONGEST = 24 }
}

/** The remembered choices of the whole app, one list for each language. */
object ConversionChoices {
    @Volatile private var ja: ConversionHistory? = null
    @Volatile private var zh: ConversionHistory? = null

    /** Reads the file the first time: not on the main thread. */
    fun of(context: android.content.Context, japanese: Boolean): ConversionHistory = synchronized(this) {
        (if (japanese) ja else zh) ?: ConversionHistory(File(context.applicationContext.filesDir, if (japanese) "choices_ja.tsv" else "choices_zh.tsv"))
            .also { if (japanese) ja = it else zh = it }
    }

    fun save() { ja?.save(); zh?.save() }

    /** Reset Keyboard Dictionary. */
    fun clear(context: android.content.Context) { of(context, true).clear(); of(context, false).clear() }

    /** Tests: as if the app had just started. */
    fun forgetForTest() { ja = null; zh = null }
}
