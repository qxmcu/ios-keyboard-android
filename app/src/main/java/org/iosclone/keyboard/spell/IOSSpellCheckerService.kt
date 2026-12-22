package org.iosclone.keyboard.spell

import android.service.textservice.SpellCheckerService
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import org.iosclone.keyboard.dictionary.ArabicMarks
import org.iosclone.keyboard.dictionary.DictionaryEngine
import org.iosclone.keyboard.dictionary.inWord
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.Packs

/**
 * System spell checker (Settings › Spell checker): apps underline misspelled words in
 * red and offer the keyboard's own fixes, like iOS. Uses the same dictionary as the
 * keyboard (shared in memory when it is on the same language).
 *
 * Apps often ask for the phone's language whatever is being typed, so each word is checked
 * in the languages that use its alphabet: the one asked for, the keyboard in use and the
 * user's other keyboards. A word we can't judge is never underlined.
 * (Issue #15; picking the language by script is from Esensats' PR #21.)
 */
class IOSSpellCheckerService : SpellCheckerService() {
    override fun createSession(): Session = IOSSession()

    private inner class IOSSession : Session() {
        private val own = HashMap<LanguageLayout, DictionaryEngine>()
        private val available = java.util.concurrent.ConcurrentHashMap<LanguageLayout, Boolean>()
        /** Lists that didn't load in time: not waited for again in this session. */
        private val gaveUp = java.util.concurrent.CopyOnWriteArraySet<List<LanguageLayout>>()
        /** The app's language; null when there is no keyboard for it. */
        private var wanted: LanguageLayout? = LanguageLayout.QWERTY
        private val prefs by lazy { KeyboardPreferences(this@IOSSpellCheckerService) }

        override fun onClose() = synchronized(own) { own.clear() }

        override fun onCreate() {
            val asked = try { locale } catch (_: Throwable) { null }
            wanted = if (asked.isNullOrBlank()) LanguageLayout.QWERTY else LanguageLayout.fromLocaleOrNull(asked)
        }

        private fun hasWords(l: LanguageLayout) = available[l] == true || (DictionaryEngine.wordListFor(l)
            ?.let { Packs.isAvailable(this@IOSSpellCheckerService, "dictionaries/$it") } == true).also { available[l] = it }

        /** Languages to check [word] in, the likeliest first; empty = leave it alone. */
        private fun languagesFor(word: String): List<LanguageLayout> {
            val asked = wanted ?: return emptyList()
            val script = scriptOf(word) ?: return emptyList()
            val using = try { prefs.activeLanguage } catch (_: Throwable) { asked }
            val mine = try { prefs.enabledLanguages } catch (_: Throwable) { emptyList() }
            val langs = (listOf(asked, using) + mine).distinct().filter { scriptOf(it) == script }
            // The app's language or the one being typed has no list: the word may well be right.
            if (langs.any { (it == asked || it == using) && !hasWords(it) } || langs.filter { hasWords(it) } in gaveUp) return emptyList()
            return langs.filter { hasWords(it) }
        }

        /**
         * A loaded dictionary for [langs], or null. Waits (on this background thread) for it to
         * load: answering "correct" while loading would be remembered by the app, and those
         * typos would never be underlined.
         */
        private fun engineFor(langs: List<LanguageLayout>): DictionaryEngine? {
            val first = langs.first(); val rest = langs.drop(1).toSet()
            val shared = DictionaryEngine.shared(this@IOSSpellCheckerService)
            // The keyboard's own one is used as it is; what it mixes is the user's setting.
            val e = if (shared.currentLanguage == first && shared.mixedLanguages.containsAll(rest)) shared
                else synchronized(own) { own.getOrPut(first) { DictionaryEngine(this@IOSSpellCheckerService).also { it.setLanguage(first) } } }
                    .also { if (!it.mixedLanguages.containsAll(rest)) it.setSecondaryLanguages(rest) }
            val until = System.currentTimeMillis() + loadWaitMs
            while (!(e.isReady && e.mixedLanguages.containsAll(rest)) && System.currentTimeMillis() < until) Thread.sleep(25)
            if (!e.isReady || !e.mixedLanguages.containsAll(rest)) { gaveUp += langs; return null }
            return e.takeIf { it.wordCount >= MIN_WORDS }
        }

        override fun onGetSuggestions(textInfo: TextInfo?, suggestionsLimit: Int): SuggestionsInfo =
            check(textInfo?.text.orEmpty(), suggestionsLimit, textInfo?.cookie ?: 0, textInfo?.sequence ?: 0)

        override fun onGetSentenceSuggestionsMultiple(textInfos: Array<out TextInfo>?, suggestionsLimit: Int): Array<SentenceSuggestionsInfo> =
            (textInfos ?: emptyArray()).map { ti ->
                val text = ti.text.orEmpty()
                val infos = ArrayList<SuggestionsInfo>(); val offsets = ArrayList<Int>(); val lengths = ArrayList<Int>()
                for (m in WORD.findAll(text)) {
                    infos += check(m.value, suggestionsLimit, ti.cookie, ti.sequence); offsets += m.range.first; lengths += m.value.length
                }
                SentenceSuggestionsInfo(infos.toTypedArray(), offsets.toIntArray(), lengths.toIntArray())
            }.toTypedArray()

        fun check(word: String, limit: Int, cookie: Int, seq: Int): SuggestionsInfo {
            val fine by lazy { SuggestionsInfo(SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY, emptyArray(), cookie, seq) }
            val w = ArabicMarks.strip(word.trim())
            // Numbers and very short words are never flagged.
            if (w.length < 2 || !w.all { it.inWord() }) return fine
            val langs = languagesFor(w).ifEmpty { return fine }
            val engine = engineFor(langs) ?: return fine
            if (engine.isKnownWord(w) || engine.properForm(w) != null) return fine
            val fixes = engine.getFuzzySuggestions(w, limit.coerceIn(1, 5)).toTypedArray()
            val attrs = SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO or (if (fixes.isNotEmpty()) SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS else 0)
            return SuggestionsInfo(attrs, fixes, cookie, seq)
        }
    }

    companion object {
        /** How long a check may wait for the dictionary to load (tests on a busy machine wait longer). */
        @Volatile var loadWaitMs = 10_000L
        /** Languages with a shorter list than this get no underlines: too many real words are missing. */
        const val MIN_WORDS = 24_000
        private val WORD = Regex("""[\p{L}\p{M}']+""")

        /** The alphabet a keyboard writes in; null for those that build their words some other way. */
        internal fun scriptOf(l: LanguageLayout): Character.UnicodeScript? =
            if (l.composes && l != LanguageLayout.VIETNAMESE) null
            else KeyboardLayoutFactory.baseLetterRows(l).joinToString("").firstOrNull { it.isLetter() }?.let { Character.UnicodeScript.of(it.code) }

        /** The one alphabet a word is written in, or null when it mixes several. */
        internal fun scriptOf(word: String): Character.UnicodeScript? =
            word.filter { it.isLetter() }.map { Character.UnicodeScript.of(it.code) }.distinct().singleOrNull()
    }
}
