package org.iosclone.keyboard.dictionary

/**
 * Tracks recent autocorrection events to support instant undo on Backspace.
 * When the user types an autocorrected word and immediately presses Backspace,
 * the original verbatim typed text is restored without fighting the user.
 * Rejected corrections are saved permanently in local SQLite so updates never erase user preferences.
 */
class AutocorrectUndoManager(private val userDb: UserDictionaryDb? = null) {

    data class ReplacementRecord(
        val originalTyped: String,
        val autocorrectedTo: String,
        val timestamp: Long,
        val separator: String = " "
    )

    private var lastReplacement: ReplacementRecord? = null
    private val ignoredWords = mutableSetOf<String>()

    init {
        loadPersistedIgnoredWords()
    }

    private fun loadPersistedIgnoredWords() {
        val db = userDb ?: return
        try {
            val allIgnored = db.getAllIgnoredWords()
            synchronized(ignoredWords) {
                ignoredWords.addAll(allIgnored)
            }
        } catch (_: Exception) {}
    }

    fun recordReplacement(original: String, replaced: String, separator: String = " ") {
        lastReplacement = ReplacementRecord(
            originalTyped = original,
            autocorrectedTo = replaced,
            timestamp = System.currentTimeMillis(),
            separator = separator
        )
    }

    /**
     * Checks if a backspace press should trigger an undo of the last autocorrection.
     */
    fun shouldUndoOnDelete(textBeforeCursor: String, remember: Boolean = true): ReplacementRecord? {
        val last = lastReplacement ?: return null
        val now = System.currentTimeMillis()
        if (now - last.timestamp > 3500) {
            lastReplacement = null
            return null
        }

        val expectedSuffix = last.autocorrectedTo + last.separator
        if (textBeforeCursor.endsWith(expectedSuffix) || textBeforeCursor.endsWith(last.autocorrectedTo)) {
            // Learn permanently: the user explicitly reverted this autocorrect!
            if (remember) ignoreWordPermanently(last.originalTyped)
            lastReplacement = null
            return if (textBeforeCursor.endsWith(expectedSuffix)) last else last.copy(separator = "")
        }

        return null
    }

    fun originalFor(corrected: String): String? =
        lastReplacement?.takeIf { it.autocorrectedTo == corrected }?.originalTyped

    fun ignoreWordPermanently(word: String) {
        val lower = word.trim().lowercase()
        if (lower.isEmpty()) return
        synchronized(ignoredWords) {
            ignoredWords.add(lower)
        }
        try {
            userDb?.addIgnoredWord(lower)
        } catch (_: Exception) {}
    }

    /** Don't correct [word] for now (memory only). Returns false if it was already ignored. */
    fun ignoreForNow(word: String): Boolean {
        val lower = word.trim().lowercase()
        return lower.isNotEmpty() && synchronized(ignoredWords) { ignoredWords.add(lower) }
    }

    /** Undo [ignoreForNow]. */
    fun forgetForNow(word: String) {
        val lower = word.trim().lowercase()
        synchronized(ignoredWords) { ignoredWords.remove(lower) }
    }

    fun isIgnored(word: String): Boolean {
        val lower = word.trim().lowercase()
        return synchronized(ignoredWords) { ignoredWords.contains(lower) }
    }

    fun clearIgnored(word: String) {
        val lower = word.trim().lowercase()
        synchronized(ignoredWords) {
            ignoredWords.remove(lower)
        }
        try {
            userDb?.removeIgnoredWord(lower)
        } catch (_: Exception) {}
    }

    fun reset() {
        lastReplacement = null
    }

    /** Forget every "don't correct this" word (memory; the database is cleared by the caller). */
    fun clearAllIgnored() {
        synchronized(ignoredWords) { ignoredWords.clear() }
        lastReplacement = null
    }
}
