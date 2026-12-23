package org.iosclone.keyboard.service

import android.content.Context

/**
 * The 20,000 most common English words (from the built-in English list), so Vietnamese
 * Telex can leave English words as typed ("pass", "test", "boss").
 */
internal object VietnameseWords {
    private const val ENGLISH_TOP = 20_000
    @Volatile private var english: Set<String>? = null
    @Volatile private var sorted: Array<String> = emptyArray()
    private val lock = Any()

    /** Loads the list in the background (called when the Vietnamese keyboard opens). */
    fun preload(context: Context) {
        if (english != null) return
        val app = context.applicationContext
        Thread({ load(app) }, "vi-english-words").apply { isDaemon = true }.start()
    }

    fun isEnglish(context: Context, word: String): Boolean = word in load(context.applicationContext)

    /** An English word or the start of one. While typing: false until the list is loaded, never waits for it. */
    fun startsEnglish(part: String): Boolean {
        val list = sorted
        val i = list.binarySearch(part)
        return i >= 0 || list.getOrNull(-i - 1)?.startsWith(part) == true
    }

    private fun load(context: Context): Set<String> {
        english?.let { return it }
        synchronized(lock) {
            english?.let { return it }
            val set = HashSet<String>(ENGLISH_TOP * 2)
            try {
                context.assets.open("dictionaries/en_words.txt").bufferedReader().useLines { lines ->
                    for (line in lines) {
                        if (set.size >= ENGLISH_TOP) break
                        val w = line.substringBefore('\t').trim().lowercase()
                        if (w.isNotEmpty()) set.add(w)
                    }
                }
            } catch (_: Exception) {}
            sorted = set.toTypedArray().also { it.sort() }
            english = set
            return set
        }
    }
}
