package org.iosclone.keyboard.dictionary

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/**
 * Manages iOS-style text replacement shortcuts (e.g. "omw" -> "On my way!").
 * Synchronously checks and expands shortcuts upon typing space or punctuation.
 */
class TextReplacementManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("ios_text_replacements", Context.MODE_PRIVATE)

    // Like iOS, only "omw" ships by default. Abbreviations such as "tbh" or "idk" are
    // how people text now, so they are not expanded unless the user adds them.
    private val defaultShortcuts = mapOf(
        "omw" to "On my way!"
    )

    private val userShortcuts = mutableMapOf<String, String>()

    /** Picks up edits made in Settings while the keyboard process is running. */
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> loadShortcuts() }

    init {
        loadShortcuts()
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    /** Shortcuts with something other than letters in them ("#ad", ";aws", "@@", "addr2"). */
    @Volatile var hasSymbolShortcuts = false
        private set

    private fun changed() { hasSymbolShortcuts = userShortcuts.keys.any { k -> !k.all { it.inWord() } } }

    private fun loadShortcuts() {
        userShortcuts.clear()
        val removed = prefs.getStringSet("removed_defaults", emptySet()) ?: emptySet()
        userShortcuts.putAll(defaultShortcuts.filterKeys { it !in removed })

        val jsonStr = prefs.getString("shortcuts_json", null)
        if (jsonStr != null) {
            try {
                val json = JSONObject(jsonStr)
                for (key in json.keys()) {
                    userShortcuts[key] = json.getString(key)
                }
            } catch (e: Exception) {
                // Ignore parse errors
            }
        }
        changed()
    }

    private fun saveShortcuts() {
        changed()
        try {
            val json = JSONObject()
            for ((k, v) in userShortcuts) {
                json.put(k, v)
            }
            prefs.edit().putString("shortcuts_json", json.toString()).apply()
        } catch (e: Exception) {
            // Ignore
        }
    }

    /**
     * Checks if a word is an active shortcut. Returns replacement text or null.
     */
    fun getReplacement(shortcut: String): String? {
        val lower = shortcut.trim().lowercase()
        return userShortcuts[lower]
    }

    companion object {
        const val MAX_SHORTCUT = 64
        private val OPENERS = charArrayOf('(', '[', '{', '"', '“', '‘', '«', '¿', '¡')

        /** Why [shortcut] can't be used, or null when it is fine. */
        fun problem(shortcut: String): String? = when {
            shortcut.isBlank() -> "Type a shortcut"
            shortcut.trim().any { it.isWhitespace() } -> "A shortcut can’t have spaces in it"
            shortcut.trim().length > MAX_SHORTCUT -> "That shortcut is too long"
            else -> null
        }

        /**
         * Reads a file of shortcuts: this app's JSON (or any {"shortcut": "phrase"}), Gboard's
         * dictionary ZIP, or lines of "shortcut,phrase" (quotes as in a spreadsheet) or with a tab.
         */
        fun parse(bytes: ByteArray): List<Pair<String, String>> {
            if (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte())
                return ImportedDictionaries.parse(bytes).shortcuts
            val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
            if (text.trimStart().startsWith("{")) return try {
                val o = JSONObject(text).let { it.optJSONObject("shortcuts") ?: it }
                o.keys().asSequence().mapNotNull { k -> (o.opt(k) as? String)?.let { k to it } }.toList()
            } catch (_: Exception) { emptyList() }
            return csv(text).filter { it.size >= 2 && it[0].isNotBlank() && it[1].isNotBlank() }
                .map { it[0].trim() to it[1].trim() }
                .filterNot { it.first.equals("shortcut", true) && it.second.equals("phrase", true) }
        }

        /** Fields of a CSV or tab-separated file; quoted fields may hold commas and line breaks. */
        private fun csv(text: String): List<List<String>> {
            val sep = if (text.lineSequence().firstOrNull { it.isNotBlank() }?.contains('\t') == true) '\t' else ','
            val rows = ArrayList<List<String>>(); var row = ArrayList<String>(); val cell = StringBuilder()
            var quoted = false; var i = 0
            while (i < text.length) {
                val c = text[i]
                when {
                    quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                    c == '"' && (quoted || cell.isBlank()) -> { if (!quoted) cell.clear(); quoted = !quoted }
                    quoted -> cell.append(c)
                    // The phrase is the rest of the line, commas and all.
                    c == sep && row.isEmpty() -> { row.add(cell.toString()); cell.clear() }
                    c == '\n' || c == '\r' -> { if (cell.isNotEmpty() || row.isNotEmpty()) { row.add(cell.toString()); rows.add(row) }; row = ArrayList(); cell.clear() }
                    else -> cell.append(c)
                }
                i++
            }
            if (cell.isNotEmpty() || row.isNotEmpty()) { row.add(cell.toString()); rows.add(row) }
            return rows
        }
    }

    /** A shortcut found at the end of the text: what was typed and what it stands for. */
    data class Match(val typed: String, val phrase: String)

    /**
     * The shortcut right before the cursor: everything since the last space, or that without
     * an opening bracket or quote. Null while a longer shortcut could still come of it with [next].
     */
    fun matchAtEnd(before: String, next: String = ""): Match? {
        val token = before.takeLastWhile { !it.isWhitespace() }
        if (token.isEmpty() || token.length > MAX_SHORTCUT) return null
        for (t in listOf(token, token.trimStart(*OPENERS)).distinct()) {
            val phrase = userShortcuts[t.lowercase()] ?: continue
            if (next.isNotBlank() && userShortcuts.keys.any { it.startsWith(t.lowercase() + next) }) return null
            // "Omw" at the start of a sentence → "On my way!"; an address or a name keeps its look.
            val first = phrase.takeWhile { !it.isWhitespace() }
            val capital = t[0].isUpperCase() && first.length < phrase.length && first.all { it.inWord() }
            return Match(t, if (capital) phrase.replaceFirstChar { it.uppercaseChar() } else phrase)
        }
        return null
    }

    /** All shortcuts as a file (JSON: {"shortcuts": {"omw": "On my way!"}}). */
    fun export(): String = JSONObject().put("shortcuts", JSONObject(userShortcuts.toSortedMap() as Map<*, *>)).toString(2)

    fun addAll(items: List<Pair<String, String>>): Int {
        var n = 0
        for ((k, v) in items) {
            val s = k.trim().lowercase(); val p = v.trim()
            if (problem(s) != null || p.isEmpty()) continue
            userShortcuts[s] = p; n++
        }
        if (n > 0) saveShortcuts()
        return n
    }

    fun getAllShortcuts(): Map<String, String> {
        return userShortcuts.toMap()
    }

    fun addOrUpdateShortcut(shortcut: String, phrase: String) {
        val s = shortcut.trim().lowercase()
        val p = phrase.trim()
        if (s.isNotEmpty() && p.isNotEmpty()) {
            userShortcuts[s] = p
            saveShortcuts()
        }
    }

    fun deleteShortcut(shortcut: String) {
        val s = shortcut.trim().lowercase()
        userShortcuts.remove(s)
        if (s in defaultShortcuts) {
            val removed = (prefs.getStringSet("removed_defaults", emptySet()) ?: emptySet()) + s
            prefs.edit().putStringSet("removed_defaults", removed).apply()
        }
        saveShortcuts()
    }
}
