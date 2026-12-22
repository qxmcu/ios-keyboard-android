package org.iosclone.keyboard.dictionary

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Email addresses you type, learned so the bar can offer them (like iOS offers yours).
 * Kept in the learning file (out of cloud backup, cleared by Reset Keyboard Dictionary),
 * never in Share My Setup. An address is offered once typed twice, or added by hand.
 */
class EmailMemory(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("ios_keyboard_learning", Context.MODE_PRIVATE)

    data class Known(val address: String, val count: Int, val lastUsed: Long)

    private fun load(): MutableList<Known> = try {
        val a = JSONArray(prefs.getString(KEY, "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Known(o.getString("a"), o.optInt("c", 1), o.optLong("t", 0L))
        }.toMutableList()
    } catch (_: Exception) { ArrayList() }

    private fun save(list: List<Known>) {
        val a = JSONArray()
        for (k in list.sortedWith(compareByDescending<Known> { it.count }.thenByDescending { it.lastUsed }).take(MAX))
            a.put(JSONObject().put("a", k.address).put("c", k.count).put("t", k.lastUsed))
        prefs.edit().putString(KEY, a.toString()).apply()
    }

    /** One more use of [address] (lower-cased). */
    fun record(address: String, now: Long = System.currentTimeMillis()) {
        val a = address.trim().lowercase()
        if (!PATTERN.matches(a)) return
        val list = load()
        val i = list.indexOfFirst { it.address == a }
        if (i >= 0) list[i] = list[i].copy(count = list[i].count + 1, lastUsed = now) else list += Known(a, 1, now)
        save(list)
    }

    /** Added in Settings: counts as learned straight away. */
    fun add(address: String) {
        val a = address.trim().lowercase()
        if (!PATTERN.matches(a)) return
        val list = load()
        val i = list.indexOfFirst { it.address == a }
        if (i >= 0) list[i] = list[i].copy(count = maxOf(list[i].count, LEARNED)) else list += Known(a, LEARNED, System.currentTimeMillis())
        save(list)
    }

    fun remove(address: String) = save(load().filter { it.address != address.trim().lowercase() })

    fun clear() { prefs.edit().remove(KEY).apply() }

    /** Learned addresses, most used first. */
    fun known(minCount: Int = LEARNED): List<String> =
        load().filter { it.count >= minCount }.sortedWith(compareByDescending<Known> { it.count }.thenByDescending { it.lastUsed }).map { it.address }

    /** Learned addresses that start with [prefix] (ignoring case). */
    fun matches(prefix: String, limit: Int = 3): List<String> {
        val p = prefix.trim().lowercase()
        return known().filter { it.startsWith(p) && it != p }.take(limit)
    }

    companion object {
        private const val KEY = "known_emails"
        private const val MAX = 50
        const val LEARNED = 2
        val PATTERN = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
        /** An address right before the cursor (at the end of [text]). */
        private val AT_END = Regex("""(?:^|[\s<(\[,;:"'])([A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,})$""")
        fun addressAtEnd(text: String): String? = AT_END.find(text)?.groupValues?.get(1)
    }
}
