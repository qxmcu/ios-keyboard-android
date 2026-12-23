package org.iosclone.keyboard.dictionary

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.iosclone.keyboard.layout.LanguageLayout
import kotlin.math.ln

/**
 * Predictions and autocorrection.
 *
 *  - Spelling correction: SymSpell (Wolf Garbe, MIT) over real word frequencies
 *    (Google Books Ngram ∩ SCOWL for English; SymSpell's FR/ES lists; DE list from
 *    the Coopsec161 fork), with keyboard-distance and sentence-context ranking.
 *  - Next word: SymSpell's English bigram counts plus what the user types.
 *  - Autocorrect only fires for words that are not in the dictionary and only when
 *    one fix clearly wins, so real words are left alone (iOS behaviour). Backspace
 *    right after a correction undoes it.
 *
 * Only the active language is in memory (~10 MB for English). Everything loads
 * off the main thread; until it is ready the bar just shows nothing.
 */
class DictionaryEngine(private val context: Context) {

    internal val appContext: Context = context.applicationContext

    // IO pool: loads read big asset files; the small Default pool (one thread per core) could
    // queue them behind other work for a long time.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val userDb = UserDictionaryDb.getInstance(context)

    val languageModel = QuantizedLanguageModel(context)
    val textReplacementManager = TextReplacementManager(context)
    val undoManager = AutocorrectUndoManager(userDb)

    private class LangData(
        val lexicon: SymSpellLexicon, val nextWords: NextWordModel, val trie: Trie,
        private val glideList: Pair<Array<String>, LongArray>?, val userWords: Map<String, Long>,
        /** Typed form → proper form: German nouns ("zeit" → "Zeit"), accented names ("maria" → "María"). */
        val caseForms: Map<String, String> = emptyMap(),
        /** Korean fixes on the keys typed (built with the Korean list). */
        val korean: KoreanSpell? = null,
        val vietnamese: VietnameseSpell? = null,
        val thai: ThaiWords? = null,
        val endings: WordEndings? = null,
        /** Amharic and Tigrinya: the same words as the keys pressed for them. */
        val pressed: SymSpellLexicon? = null
    ) {
        /**
         * Language-model counts for autocorrect, by lexicon rank: the curated real-word
         * list where there is one (book-scan noise like "bery" or "wat" gets 0 there, so
         * it can't block a correction), else the lexicon's own counts.
         */
        val cleanCount: LongArray = if (glideList == null) lexicon.counts else LongArray(lexicon.size).also { arr ->
            for (i in glideList.first.indices) {
                val r = lexicon.rankOf(glideList.first[i])
                if (r >= 0) arr[r] = maxOf(arr[r], glideList.second[i])
            }
            for ((w, c) in userWords) { val r = lexicon.rankOf(w); if (r >= 0) arr[r] = maxOf(arr[r], c) }
        }
        val lnTotal: Double = kotlin.math.ln(cleanCount.sumOf { it.toDouble() }.coerceAtLeast(1.0))

        /**
         * Glide decoder, built on first swipe: the curated glide list (en_glide.txt, 90k
         * real words) where there is one, else the 40k most common lexicon words; plus
         * the words the user has taught the keyboard.
         */
        @Volatile var glideBuilt = false
        val glide by lazy {
            val d = if (glideList != null) org.iosclone.keyboard.gesture.GlideTypingDecoder(glideList.first, glideList.second, curated = true)
            else {
                val n = minOf(40_000, lexicon.size)
                org.iosclone.keyboard.gesture.GlideTypingDecoder(lexicon.words.copyOf(n) as Array<String>, lexicon.counts.copyOf(n))
            }
            for ((w, c) in userWords) d.addWord(w, c)
            glideBuilt = true
            d
        }
    }

    private val lock = Any()
    @Volatile private var data: LangData? = null
    @Volatile private var dataLanguage: LanguageLayout? = null
    private val loading = mutableSetOf<LanguageLayout>()
    /** Words learned this session (word → count) on top of the lexicon. */
    private val learned = HashMap<String, Long>()

    /**
     * New words typed fewer than [LEARN_AFTER] times (word → times). Like iOS, a word is
     * only learned (and then never "corrected") once you have typed it a few times or
     * undone its correction, so a typo that slips through once ("helo") isn't learned.
     */
    private val pending = HashMap<String, Int>()
    @Volatile var conservativePortuguese = true
    private val writes = Dispatchers.IO.limitedParallelism(1)
    private val learningEpoch = java.util.concurrent.atomic.AtomicLong()

    @Volatile
    var currentLanguage: LanguageLayout = LanguageLayout.QWERTY
        private set

    /** True once the active language's dictionary has loaded. */
    val isReady: Boolean get() = data != null && dataLanguage == currentLanguage

    fun setLanguage(language: LanguageLayout) {
        synchronized(lock) {
            currentLanguage = language
            if (dataLanguage == language) return
            data = null
            dataLanguage = null
            reloadAfterLoad.remove(language)
            learned.clear()
            pending.clear()
            synchronized(personal) { personal.clear(); personalTotal.clear() }
            if (!loading.add(language)) return
        }
        scope.launch {
            load(language)
            if (synchronized(lock) { reloadAfterLoad.remove(language) }) reloadLanguage(language)
        }
    }

    /**
     * A word list: bundled (English) or a downloaded pack. Missing packs are fetched in
     * the background and the language reloads once they arrive (1.6.0, tiny APK).
     */
    private fun openDict(file: String, reloadFor: LanguageLayout? = null): java.io.InputStream? {
        val path = "dictionaries/$file"
        org.iosclone.keyboard.settings.Packs.open(context, path)?.let { base ->
            if (file != "pt_words.txt") return base
            val extra = org.iosclone.keyboard.settings.Packs.open(context, "dictionaries/pt_br_extra.txt")
                ?: return base
            return java.io.SequenceInputStream(base, java.io.SequenceInputStream(byteArrayOf(10).inputStream(), extra))
        }
        // Only the language being typed downloads (the keyboard shows "Downloading…"
        // meanwhile); other languages wait until the user switches to them.
        if (reloadFor != null && reloadFor == currentLanguage && org.iosclone.keyboard.settings.Packs.isPack(context, path)) {
            org.iosclone.keyboard.settings.Packs.download(context, path) { ok -> if (ok && reloadFor == currentLanguage) reloadLanguage(reloadFor) }
        }
        return null
    }

    /** Loads [language] again (its downloaded data just arrived). */
    /** Called (on a background thread) when a language's dictionary has finished loading. */
    @Volatile var onLanguageLoaded: ((LanguageLayout) -> Unit)? = null

    /** Incognito: nothing typed is learned or remembered (words, word pairs, fixes). */
    @Volatile var incognito: Boolean = false

    fun reloadLanguage(language: LanguageLayout) {
        synchronized(lock) {
            if (language in loading) { reloadAfterLoad += language; return }
            if (dataLanguage == language) dataLanguage = null
        }
        if (language == currentLanguage) setLanguage(language)
    }

    /** Languages whose files changed while they were loading: loaded once more afterwards. */
    private val reloadAfterLoad = mutableSetOf<LanguageLayout>()

    /** Word list for a language; null = no dictionary (scripts without one get no autocorrect). */
    private fun fileFor(language: LanguageLayout): String? = wordListFor(language)


    // ------------------------------------------------------------------ multilingual typing

    /**
     * Other keyboards the user has (iOS multilingual typing): their words are never
     * "corrected" and are offered as completions, without switching keyboards. Kept
     * light: word lists only (no correction index), 60k words each.
     */
    private val secondary = java.util.concurrent.ConcurrentHashMap<LanguageLayout, SymSpellLexicon>()

    fun setSecondaryLanguages(languages: Collection<LanguageLayout>) {
        val want = languages.filter { it != currentLanguage && fileFor(it) != null }.toSet()
        secondary.keys.filter { it !in want }.forEach { secondary.remove(it) }
        for (lang in want) if (!secondary.containsKey(lang)) scope.launch {
            try {
                val input = openDict(fileFor(lang)!!, reloadFor = lang) ?: return@launch
                val lex = input.use { SymSpellLexicon.load(it, maxWords = if (lang == LanguageLayout.PORTUGUESE) 120_000 else 60_000, indexedWords = 0) }
                secondary[lang] = lex
            } catch (e: Exception) { android.util.Log.w("DictionaryEngine", "No secondary dictionary for $lang", e) }
        }
    }

    /** Kazakh letters and the Russian ones people type in their place ("салем" for "сәлем"). */
    private fun foldKazakh(w: String): String = String(CharArray(w.length) { i -> NoisyChannel.KAZAKH[w[i]] ?: w[i] })

    private fun foldAccents(w: String): String = if (currentLanguage == LanguageLayout.KAZAKH || currentLanguage == LanguageLayout.KYRGYZ || currentLanguage == LanguageLayout.TATAR || currentLanguage == LanguageLayout.TAJIK) foldKazakh(w) else
        java.text.Normalizer.normalize(w, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").replace('ı', 'i').replace('ł', 'l').let { s ->
            if (s.any { it in NoisyChannel.HOOKED }) String(CharArray(s.length) { NoisyChannel.HOOKED[s[it]] ?: s[it] }) else s }

    /** English names, places and brands as they're written ("york" → "York", "iphone" → "iPhone"). */
    private val properNouns = java.util.concurrent.ConcurrentHashMap<String, String>(16_000)

    /** How a word is normally written (proper nouns get their capitals), else null. */
    fun properForm(word: String): String? = if (currentLanguage == LanguageLayout.QWERTY && !knownInOtherLanguage(word.lowercase())) properNouns[word.lowercase()] else null

    /** Tests: secondary dictionaries currently loaded. */
    fun secondaryLanguagesForTest(): Set<LanguageLayout> = secondary.keys.toSet()

    /** Extra languages whose words count as spelled right here (loaded ones only). */
    val mixedLanguages: Set<LanguageLayout> get() = secondary.keys.toSet()

    /** Words in the active list; a short list can't tell a typo from a word it lacks. */
    val wordCount: Int get() = data?.lexicon?.size ?: 0

    private fun knownInOtherLanguage(w: String): Boolean = secondary.values.any { it.contains(w) }

    /**
     * Full spelling data for another keyboard's language, built the first time a sentence
     * is clearly in that language (so typos in it get fixed in that language too).
     */
    private val sentenceData = java.util.concurrent.ConcurrentHashMap<LanguageLayout, LangData>()
    private val sentenceLoading = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<LanguageLayout, Boolean>())

    /**
     * The words that were before the cursor when the user switched keyboards. Switching says
     * which language comes next, so these don't count when guessing the sentence's language.
     */
    @Volatile private var beforeSwitch: List<String> = emptyList()
    fun keyboardSwitched(previousWords: List<String>) { beforeSwitch = previousWords }

    private fun sinceKeyboardSwitch(previousWords: List<String>): List<String> {
        val old = beforeSwitch
        for (k in minOf(old.size, previousWords.size) downTo 1)
            if (previousWords.subList(0, k) == old.subList(old.size - k, old.size)) return previousWords.drop(k)
        return previousWords
    }

    /**
     * Which of the user's other languages the sentence is in: at least two of the last few
     * words belong only to that language, and more of them than to the keyboard's own.
     */
    private fun sentenceLanguage(previousWords: List<String>, primary: LangData): LanguageLayout? {
        if (secondary.isEmpty()) return null
        val recent = sinceKeyboardSwitch(previousWords).takeLast(5).map { it.trim().lowercase() }.filter { it.length >= 2 && it.all { c -> c.inWord() } }
        if (recent.size < 2) return null
        fun inPrimary(w: String) = primary.lexicon.rankOf(w).let { it >= 0 && primary.cleanCount[it] > 0 } || synchronized(lock) { learned.containsKey(w) }
        var primaryOnly = 0
        val counts = HashMap<LanguageLayout, Int>()
        for (w in recent) {
            val langs = secondary.entries.filter { it.value.contains(w) }.map { it.key }
            val p = inPrimary(w)
            if (p && langs.isEmpty()) primaryOnly++
            else if (!p && langs.size == 1) counts.merge(langs[0], 1, Int::plus)
        }
        val (lang, n) = counts.maxByOrNull { it.value }?.toPair() ?: return null
        if (n < 2 || n <= primaryOnly) return null
        if (!sentenceData.containsKey(lang) && sentenceLoading.add(lang)) scope.launch {
            try {
                val file = fileFor(lang) ?: return@launch
                val lex = (openDict(file) ?: return@launch).use { SymSpellLexicon.load(it, maxWords = 100_000, indexedWords = 30_000) }
                // Only the newest one is kept (memory).
                sentenceData.keys.filter { it != lang }.forEach { sentenceData.remove(it) }
                sentenceData[lang] = LangData(lex, NextWordModel.EMPTY, Trie(), null, emptyMap())
            } catch (e: Exception) {
                android.util.Log.w("DictionaryEngine", "No sentence dictionary for $lang", e)
            } finally { sentenceLoading.remove(lang) }
        }
        return lang
    }

    /** Tests: wait for / read the language detected for a sentence. */
    fun sentenceLanguageForTest(previousWords: List<String>): LanguageLayout? = data?.let { sentenceLanguage(previousWords, it) }
    fun sentenceDataReadyForTest(lang: LanguageLayout) = sentenceData.containsKey(lang)

    private fun load(language: LanguageLayout) {
        val epoch = learningEpoch.get()
        try {
            val user = HashMap<String, Long>()
            val savedPending = HashMap<String, Int>()
            try {
                for ((w, f) in userDb.getAllWordsForLanguage(language.name)) {
                    // Words typed only once or twice stay "pending": earlier versions learned
                    // every typo at once, and those must not block autocorrect forever.
                    if (f >= learnAfterTypo || undoManager.isIgnored(w)) user[w.lowercase()] = USER_WORD_COUNT * f.coerceIn(1, 10)
                    else savedPending[w.lowercase()] = f.coerceAtLeast(1)
                }
            } catch (_: Exception) {}
            val file = fileFor(language)
            // Your own word list (Settings › Word Lists): extra words, or the whole dictionary
            // for keyboards that have none built in.
            val imported = if (ImportedDictionaries.canImport(language)) ImportedDictionaries.words(context, language) else emptyMap()
            if (file == null && imported.isEmpty()) {
                synchronized(lock) { loading.remove(language); if (language == currentLanguage) { data = null; dataLanguage = language } }
                return
            }
            val input = if (file != null) openDict(file, reloadFor = language) else ImportedDictionaries.stream(context, language)
            if (input == null) {
                // Pack still downloading: no autocorrect for now (reloads when it's here).
                synchronized(lock) { loading.remove(language); if (language == currentLanguage) { data = null; dataLanguage = language } }
                return
            }
            val extra = if (file != null && imported.isNotEmpty()) HashMap(imported).apply { putAll(user) } else user
            val lexicon = input.use {
                SymSpellLexicon.load(it, maxWords = 200_000, indexedWords = if (language.isEthiopic) 0 else 50_000, extra = extra)
            }
            // Next-word predictions: English built in, other languages a pack (1.6.0).
            val ngrams = file?.replace("_words.txt", "_ngrams.txt")
            val nextWords = if (ngrams == null) NextWordModel.EMPTY else if (!multilingualPredictionsOff) try {
                openDict(ngrams, reloadFor = language)?.use { NextWordModel.load(it, lexicon.words) { w -> lexicon.rankOf(w) } } ?: NextWordModel.EMPTY
            } catch (_: Exception) { NextWordModel.EMPTY } else if (file == "en_words.txt") try {
                context.assets.open("dictionaries/en_ngrams.txt").use { NextWordModel.load(it, lexicon.words) { w -> lexicon.rankOf(w) } }
            } catch (_: Exception) { NextWordModel.EMPTY } else NextWordModel.EMPTY
            if (file == "en_words.txt" && properNouns.isEmpty()) try {
                context.assets.open("dictionaries/en_proper.txt").bufferedReader().useLines { lines ->
                    for (l in lines) { val t = l.indexOf('\t'); if (t > 0) properNouns[l.substring(0, t)] = l.substring(t + 1) }
                }
            } catch (_: Exception) {}
            // German noun capitals and accented names (1.7.0): a small optional pack beside the word list.
            val caseForms = file?.replace("_words.txt", "_case.txt")?.takeIf { org.iosclone.keyboard.settings.Packs.isPack(context, "dictionaries/$it") }
                ?.let { cf -> try { openDict(cf, reloadFor = language)?.bufferedReader()?.useLines { lines -> loadCaseForms(lines) } } catch (_: Exception) { null } }
                ?: emptyMap()
            val glideList = if (fileFor(language) == "en_words.txt") {
                try { context.assets.open("dictionaries/en_glide.txt").use { loadGlideList(it, lexicon) } } catch (_: Exception) { null }
            } else null
            // Glide typing walks a trie of the 30k most common words.
            val trie = Trie()
            val top = minOf(30_000, lexicon.size)
            for (i in 0 until top) trie.insert(lexicon.words[i], frequencyScore(lexicon.counts[i]))
            val savedPairs = userDb.getAllBigrams(language.name)
            val pressed = if (language.isEthiopic) SymSpellLexicon.fromWords(
                lexicon.words.map { org.iosclone.keyboard.ime.Ethiopic.pressed(it) }, lexicon.counts.asList(), indexedWords = 80_000) else null
            synchronized(lock) {
                if (epoch != learningEpoch.get()) return
                loading.remove(language)
                if (language == currentLanguage) {
                    for ((word, count) in savedPending) {
                        if (!lexicon.contains(word) && word !in learned)
                            pending[word] = maxOf(pending[word] ?: 0, count)
                    }
                    synchronized(personal) {
                        for ((ctx, pairs) in savedPairs) for ((w, count) in pairs) {
                            val delta = count - (personal[ctx]?.get(w) ?: 0)
                            if (delta > 0) addPersonal(ctx, w, delta)
                        }
                    }
                    val korean = if (language == LanguageLayout.KOREAN) try { KoreanSpell(lexicon.words, lexicon.counts) } catch (_: Throwable) { null } else null
                    data = LangData(lexicon, nextWords, trie, glideList, user, caseForms, korean,
                        if (language == LanguageLayout.VIETNAMESE) VietnameseSpell(lexicon.words, lexicon.counts) else null,
                        if (language.spaceless) ThaiWords(lexicon, nextWords, language) else null,
                        if (language in WITH_ENDINGS) WordEndings(lexicon) else null,
                        pressed)
                    dataLanguage = language
                    // Words typed a few times that don't look like typos stay learned
                    // (names, slang); typo-looking ones wait for LEARN_AFTER_TYPO uses.
                    for ((w, f) in pending.toList()) if (f >= learnAfter && !looksLikeTypo(w)) learnLocked(w)
                }
            }
            if (language == currentLanguage) try { onLanguageLoaded?.invoke(language) } catch (_: Exception) {}
        } catch (e: Throwable) { // also out of memory: the language must be able to load again
            synchronized(lock) { loading.remove(language) }
            android.util.Log.e("DictionaryEngine", "Dictionary load failed", e)
        }
    }

    private fun loadCaseForms(lines: Sequence<String>): Map<String, String> {
        val m = HashMap<String, String>()
        for (l in lines) { val t = l.indexOf('\t'); if (t > 0 && t < l.length - 1) m[l.substring(0, t)] = l.substring(t + 1) }
        return m
    }

    /** Tests: the proper form the active language's case list gives [word], or null. */
    fun caseFormForTest(word: String): String? = data?.caseForms?.get(word.lowercase())

    /** Maps raw corpus counts (1 … 2.6e10) onto 1..1000 for the trie / glide ranking. */
    private fun frequencyScore(count: Long): Int = (ln(count.toDouble() + 1) * 40).toInt().coerceIn(1, 1000)

    fun isKnownWord(word: String): Boolean {
        val w = oneForm(word.lowercase())
        val d = data ?: return true // unknown until loaded: never flag anything
        return d.lexicon.contains(w) || synchronized(lock) { learned.containsKey(w) } || knownInOtherLanguage(w) ||
            (currentLanguage == LanguageLayout.PORTUGUESE && BrazilianPortuguese.conversational(w))
    }

    /** For benchmarks: words of the active lexicon, most frequent first. */
    /** [word] typed without its accents. */
    fun plainForTest(word: String) = foldAccents(word)
    fun lexiconWordsForTest(): Array<String> = data?.lexicon?.words ?: emptyArray()

    fun glideDecoder(): org.iosclone.keyboard.gesture.GlideTypingDecoder? =
        if (currentLanguage in PREDICTION_ONLY) null else data?.takeIf { dataLanguage == currentLanguage }?.glide

    /** How often each word follows [previousWord] (bigram counts), for ranking swipes. */
    fun glideContext(previousWord: String?): ((String) -> Long)? {
        val prev = previousWord?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
        val d = data ?: return null
        return { w -> d.nextWords.count(prev, w) }
    }

    /** en_glide.txt: word<TAB>round(100·ln count). Reuses the lexicon's strings where it can. */
    private fun loadGlideList(input: java.io.InputStream, lexicon: SymSpellLexicon): Pair<Array<String>, LongArray> {
        val ws = ArrayList<String>(90_000); val cs = ArrayList<Long>(90_000)
        input.bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (line in lines) {
                val tab = line.indexOf('\t')
                if (tab <= 0) continue
                val w = line.substring(0, tab)
                val lc = line.substring(tab + 1).toIntOrNull() ?: continue
                val r = lexicon.rankOf(w)
                ws += if (r >= 0) lexicon.words[r] else w
                cs += kotlin.math.exp(lc / 100.0).toLong().coerceAtLeast(1)
            }
        }
        return ws.toTypedArray() to cs.toLongArray()
    }

    fun getTrie(language: LanguageLayout): Trie? = data?.takeIf { dataLanguage == language }?.trie

    // ------------------------------------------------------------------ suggestions

    fun getSuggestions(
        rawInput: String,
        previousWords: List<String> = emptyList(),
        autocorrectEnabled: Boolean = true,
        touchPoints: List<TouchPoint>? = null,
        keyMatrix: Map<Char, KeyCenter>? = null,
        /** The word right after the cursor, when fixing a word in the middle of a sentence. */
        nextWord: String? = null
    ): AutocorrectResult = withoutBlocked(rawInput, pickSuggestions(rawInput, previousWords, autocorrectEnabled, touchPoints, keyMatrix, nextWord))

    private fun pickSuggestions(rawInput: String, previousWords: List<String>, autocorrectEnabled: Boolean,
                                touchPoints: List<TouchPoint>?, keyMatrix: Map<Char, KeyCenter>?, nextWord: String?
    ): AutocorrectResult = if (currentLanguage == LanguageLayout.KOREAN && rawInput.isNotBlank())
        koreanSuggestions(rawInput, autocorrectEnabled, keyMatrix)
        else if (currentLanguage.spaceless && rawInput.isNotBlank())
        thaiPicks(rawInput, previousWords).map { it.text }.let { p ->
            AutocorrectResult(p.getOrNull(0) ?: "", p.getOrNull(1) ?: "", p.getOrNull(2) ?: "", true, "")
        }
        else if (currentLanguage in PREDICTION_ONLY && rawInput.isNotBlank())
        AutocorrectResult(rawInput, "", "", true, rawInput)
        else if (currentLanguage == LanguageLayout.PERSIAN)
        suggestionsFor(persianForm(rawInput), previousWords.map { persianForm(it) }, autocorrectEnabled, touchPoints, keyMatrix, nextWord?.let { persianForm(it) })
        else if (currentLanguage.isArabicScript && ArabicMarks.inWord(rawInput))
        // Vowel marks are put there on purpose: offer words for the plain spelling, change nothing.
        suggestionsFor(ArabicMarks.strip(rawInput), previousWords.map { ArabicMarks.strip(it) }, false, null, keyMatrix, nextWord)
            .let { r -> r.copy(leftCandidate = rawInput, rawTypedWord = rawInput, isAutocorrectCandidate = false, shortcutReplacement = null, inlinePrediction = null) }
        else {
            val raw = oneForm(rawInput)
            suggestionsFor(raw, previousWords.map { oneForm(it) }, autocorrectEnabled, touchPoints?.takeIf { raw.length == rawInput.length }, keyMatrix, nextWord?.let { oneForm(it) })
        }

    /** Vowel signs typed in two parts (Sinhala ෙ + ා) and letters with a dot (Bengali য়) as the lists have them. */
    private fun oneForm(s: String): String =
        if (currentLanguage !in PARTS || java.text.Normalizer.isNormalized(s, java.text.Normalizer.Form.NFC)) s else java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC)

    /** Korean: a fix on the keys typed when one clearly wins, else completions and fixes in the bar. */
    private fun koreanSuggestions(raw: String, autocorrect: Boolean, keys: Map<Char, KeyCenter>?): AutocorrectResult {
        val d = data?.takeIf { dataLanguage == currentLanguage } ?: return AutocorrectResult(raw, "", "", true, raw)
        val ks = d.korean ?: return AutocorrectResult(raw, "", "", true, raw)
        val word = raw.trim()
        if (!KoreanSpell.canFix(word) || undoManager.isIgnored(word)) return AutocorrectResult(raw, "", "", true, raw)
        val known = d.lexicon.contains(word)
        val completions = d.lexicon.completions(word, 3).map { it.term }.filter { it != word }
        val (fix, cands) = ks.fix(word, keys, keys?.let { channel.keyWidth(it) } ?: 0f)
        if (fix != null && autocorrect)
            return AutocorrectResult(fix, raw, (completions + cands).firstOrNull { it != fix } ?: "", false, raw, isAutocorrectCandidate = true)
        val others = (if (known || ks.looksReal(word)) completions else cands.take(1) + completions.take(1) + cands.drop(1) + completions.drop(1))
            .filter { it != word }.distinct()
        return AutocorrectResult(others.getOrNull(0) ?: "", raw, others.getOrNull(1) ?: "", known, raw)
    }

    private fun thai(): ThaiWords? = data?.takeIf { dataLanguage == currentLanguage }?.thai

    /** Thai: what the bar offers for the text since the last space, and how much of it each word replaces. */
    fun thaiPicks(run: String, previousWords: List<String>): List<ThaiWords.Pick> = thai()?.picks(run, previousWords) ?: emptyList()

    /** Thai: [run] with a clear slip put right, or null. */
    fun thaiFix(run: String, keys: Map<Char, KeyCenter>?): String? =
        if (undoManager.isIgnored(run)) null else thai()?.fix(run, keys, keys?.let { channel.keyWidth(it) } ?: 0f)

    /** The words of a Thai text without spaces ([run] itself until the list is loaded). */
    fun thaiWords(run: String): List<String> = thai()?.words(run) ?: listOf(run)
    fun isThaiWord(word: String) = thai()?.isWord(word) == true

    /** Vietnamese: a common word as its marks go ("khong" → "không"), or null. */
    fun vietnameseWithMarks(word: String): String? = data?.takeIf { dataLanguage == currentLanguage }?.vietnamese?.withMarks(word)

    /** Vietnamese: words meant by the keys [raw], best first, and whether the first clearly wins. Nothing for a word that is used. */
    fun vietnameseFixes(raw: String, shown: String, method: org.iosclone.keyboard.ime.VietnameseInput.Method, style: org.iosclone.keyboard.ime.VietnameseInput.ToneStyle,
                        previousWords: List<String>, keys: Map<Char, KeyCenter>?): Pair<List<String>, Boolean> {
        val none = emptyList<String>() to false
        val d = data?.takeIf { dataLanguage == currentLanguage } ?: return none
        val v = d.vietnamese ?: return none
        val w = shown.lowercase()
        if (v.isWord(w) || d.lexicon.rankOf(w) in 0 until 3_000 || undoManager.isIgnored(w) || synchronized(lock) { learned.containsKey(w) || pending[w] ?: 0 >= 2 }) return none
        val prev = previousWords.lastOrNull()?.lowercase() ?: "<s>"
        return v.fixes(raw, shown, method, style, keys, keys?.let { channel.keyWidth(it) } ?: 0f) { d.nextWords.prob(prev, it) }
    }

    /** For tests: the Korean speller, once the Korean list is loaded. */
    fun koreanSpellForTest(): KoreanSpell? = data?.takeIf { dataLanguage == currentLanguage }?.korean

    /** Rank of [word] in the active word list (0 = most common), or -1 if it isn't in it. */
    fun wordRank(word: String): Int {
        val d = data?.takeIf { dataLanguage == currentLanguage } ?: return -1
        return d.lexicon.rankOf(word.lowercase())
    }

    private fun suggestionsFor(
        rawInput: String,
        previousWords: List<String>,
        autocorrectEnabled: Boolean,
        touchPoints: List<TouchPoint>?,
        keyMatrix: Map<Char, KeyCenter>?,
        nextWord: String? = null
    ): AutocorrectResult {
        val prevWord = previousWords.lastOrNull()?.trim()?.lowercase()
        if (rawInput.isBlank()) return nextWordResult(previousWords)

        // Text replacement shortcuts ("omw" → "On my way!")
        textReplacementManager.getReplacement(rawInput)?.let { rep ->
            return AutocorrectResult(rep, rawInput, "", false, rawInput, isAutocorrectCandidate = autocorrectEnabled, shortcutReplacement = rep)
        }

        val lower = rawInput.lowercase()
        // Multilingual typing: a sentence in another of the user's languages is spelled in that language.
        val primary = data
        val otherLanguage = if (primary != null && autocorrectEnabled) sentenceLanguage(previousWords, primary) else null
        val otherData = otherLanguage?.let { sentenceData[it] }
        val english = currentLanguage == LanguageLayout.QWERTY && otherData == null
        val pt = conservativePortuguese && (currentLanguage == LanguageLayout.PORTUGUESE ||
            otherLanguage == LanguageLayout.PORTUGUESE ||
            (LanguageLayout.PORTUGUESE in secondary.keys && BrazilianPortuguese.conversational(lower)))
        val ignored = undoManager.isIgnored(rawInput) || (pt && BrazilianPortuguese.protect(rawInput, lower))
        if (autocorrectEnabled && !ignored) {
            val taught = learnedFixFor(lower)
            val fix = taught ?: if (pt) BrazilianPortuguese.clearFix(lower) else null
            if (fix != null) return AutocorrectResult(applyCasing(fix, rawInput), rawInput, "", false, rawInput, isAutocorrectCandidate = true)
        }

        // Deterministic English fixes: contractions ("dont" → "don't"), "i" → "I", common typos ("teh").
        if (english && autocorrectEnabled && !ignored) {
            val fix = when {
                lower == "i" -> "I"
                else -> CONTRACTIONS[lower] ?: TypoCorrectionCorpus.findCorrection(lower)?.takeIf { !it.equals(lower, true) }
            }
            if (fix != null && fix != rawInput) {
                val cased = if (fix == "I" || fix.startsWith("I'") || fix.startsWith("I ")) fix else applyCasing(fix, rawInput)
                val emoji = PredictiveEmojiEngine.getSuggestedEmojis(fix)?.firstOrNull()
                return AutocorrectResult(cased, rawInput, emoji ?: "", false, rawInput, isAutocorrectCandidate = true, suggestedEmoji = emoji)
            }
        }

        // Names, places and brands get their capitals ("london" → "London", "iphone" → "iPhone").
        // (Not for words of the user's other languages: Spanish "como" isn't Lake Como.)
        if (english && autocorrectEnabled && !ignored && rawInput.all { it.isLowerCase() || it == '\'' } && !knownInOtherLanguage(lower)) {
            properNouns[lower]?.let { p ->
                return AutocorrectResult(p, rawInput, "", false, rawInput, isAutocorrectCandidate = true)
            }
        }

        val d = otherData ?: primary ?: return AutocorrectResult(rawInput, "", "", true, rawInput)
        // German nouns get their capital, names their accents ("zeit" → "Zeit", "maria" → "María").
        val typedLower = rawInput.all { it.isLowerCase() || it == '\'' }
        val caseFix = if (autocorrectEnabled && !ignored && typedLower) d.caseForms[lower] else null
        fun cased(w: String) = (if (typedLower) d.caseForms[w] else null) ?: applyCasing(w, rawInput)
        val lex = d.lexicon
        val rank = lex.rankOf(lower)
        val learnedCount = synchronized(lock) { learned[lower] }
        // "Known" = a real word (or one the user has typed). Junk-only entries are not.
        val knownInPrimary = otherData != null && primary != null && primary.lexicon.rankOf(lower).let { it >= 0 && primary.cleanCount[it] > 0 }
        val known = lower != hiddenForTest && ((rank >= 0 && d.cleanCount[rank] > 0) || learnedCount != null || knownInOtherLanguage(lower) || knownInPrimary ||
            (pt && BrazilianPortuguese.conversational(lower)))
        val tuned = if (autocorrectTuning === DEFAULT_TUNING) TUNED[otherLanguage ?: currentLanguage] else null
        val tu = tuned ?: autocorrectTuning
        val slips = if (tuned != null) TUNED_CHANNELS.getValue(otherLanguage ?: currentLanguage) else channel

        // Candidates: completions of what is typed + corrections within two edits.
        // Completions: real words starting with what's typed, ranked by how likely they
        // follow the previous word (not just by overall frequency).
        val completions = run {
            val pool = LinkedHashSet<String>()
            lex.completions(lower, limit = 40, maxScan = 20_000).forEach { if (unigram(d, it.term) > 0) pool += it.term }
            for (ctx in contexts(previousWords))
                d.nextWords.next(ctx, 20).forEach { if (it.length > lower.length && it.startsWith(lower)) pool += it }
            synchronized(lock) { learned.keys.forEach { if (it.length > lower.length && it.startsWith(lower)) pool += it } }
            personalNext(previousWords, 20).forEach { if (it.length > lower.length && it.startsWith(lower)) pool += it }
            val ct = tu.copy(contextLambda = predictionTuning.completionLambda)
            pool.removeAll { isBlocked(it) }
            val ranked = pool.map { it to languageScore(d, it, previousWords, ct) }.sortedByDescending { it.second }.take(4).map { it.first }
            // Multilingual: the most likely completion from the user's other keyboards too.
            val otherLex = secondary.values.mapNotNull { lx -> lx.completions(lower, limit = 1).firstOrNull()?.let { lx to it.term } }
                .minByOrNull { (lx, w) -> lx.rankOf(w) }
            val other = otherLex?.second
            // Put it first when it's more common in its language than our best guess is in ours.
            val otherFirst = otherLex != null && ranked.firstOrNull()?.let { otherLex.first.rankOf(otherLex.second) < lex.rankOf(it).let { r -> if (r < 0) Int.MAX_VALUE else r } } != false
            (if (other == null || other in ranked) ranked else if (otherFirst) listOf(other) + ranked else ranked.take(2) + other + ranked.drop(2)).take(4)
                .map { SymSpellLexicon.Suggestion(it, 0, 0) }
        }
        val lettersOnly = lower.length >= 2 && lower.all { it.inWord() }
        // Amharic: a syllable is two keys, so slips are looked for on the keys pressed (like Korean).
        val pressed = d.pressed?.let { org.iosclone.keyboard.ime.Ethiopic.pressed(lower) }
        val corrections = if (!known && lettersOnly && pressed != null)
            d.pressed.lookup(pressed, maxDistance = if (pressed.length <= 3) 1 else 2, limit = 150)
                .mapNotNull { s -> org.iosclone.keyboard.ime.Ethiopic.written(s.term).takeIf { it != lower && unigram(d, it) > 0 }?.let { SymSpellLexicon.Suggestion(it, s.distance, s.count) } } +
                learnedLookup(lower).filter { it.distance > 0 }
        else if (!known && lettersOnly)
            (lex.lookup(lower, maxDistance = if (lower.length <= 3) 1 else 2, limit = 60) + learnedLookup(lower))
                .filter { s -> s.distance > 0 && (unigram(d, s.term) > 0) }
        else emptyList()

        // The word after the cursor (editing mid-sentence) favours fixes it usually follows.
        val after = nextWord?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it.all { c -> c.inWord() } }
        val afterUni = after?.let { (unigram(d, it).toDouble() / kotlin.math.exp(d.lnTotal)).coerceAtLeast(1e-7) }
        fun lm(word: String): Double = languageScore(d, word, previousWords, tu) +
            (if (after != null && tu.nextWeight > 0) tu.nextWeight / tu.lmWeight * ln((d.nextWords.prob(word, after) + afterUni!!) / afterUni) else 0.0)
        val kw = channel.keyWidth(keyMatrix)

        val ranked = corrections.distinctBy { it.term }.map { s ->
            s to (tu.lmWeight * lm(s.term) - (if (pressed != null) pressedChannel.cost(pressed, org.iosclone.keyboard.ime.Ethiopic.pressed(s.term), touchPoints, keyMatrix, kw)
                else slips.cost(lower, s.term, touchPoints, keyMatrix, kw)))
        }.sortedByDescending { it.second }.toMutableList()

        // Typed without accents ("dziekuje", "tesekkurler"): subtitle word lists contain the
        // bare spelling too, so it looks "known". Fix it when the accented word is far more common.
        // Also short words ("fur" → "für", "nao" → "não": a much bigger margin) and words only
        // known from the user's other keyboards ("estes" → "estés" in a Spanish sentence).
        if (known && !english && !pt && autocorrectEnabled && !ignored && learnedCount == null && lower.length >= 3) {
            val folded = foldAccents(lower)
            if (folded == lower) {
                val need = if (rank >= 0) lex.counts[rank] * (if (lower.length <= 3) 100 else 20) else 1000L
                val accented = lex.lookup(lower, maxDistance = 2, limit = 20)
                    .filter { it.term != lower && foldAccents(it.term) == lower && it.count >= need }
                    .maxByOrNull { it.count }
                if (accented != null) {
                    val fix = applyCasing(accented.term, rawInput)
                    return AutocorrectResult(fix, rawInput, "", false, rawInput, isAutocorrectCandidate = true)
                }
            }
        }

        // Missed space ("ofthe") or space typed as c/v/b/n ("ofvthe").
        val split = if (!known && lettersOnly && lower.length >= 4) bestSplit(d, lower, previousWords, tu) else null

        // Score of leaving the word as typed: a junk-list entry or an unknown word (name, slang),
        // or a listed word with a common ending where no list has every form.
        val form = if (known) null else d.endings?.likelihood(lower, d.lnTotal)
        val slip = lower.zipWithNext().any { (x, y) -> x == y && x.isMark() }   // the same vowel sign twice: no word
        val keepScore = if (slip) -99.0 else tu.lmWeight * maxOf(form?.plus(tu.formBonus) ?: Double.NEGATIVE_INFINITY, if (rank >= 0 && d.cleanCount[rank] == 0L) ln(lex.counts[rank].toDouble() + 1) - d.lnTotal - tu.junkPenalty
            else tu.novelWord - (pressed ?: lower).length * tu.novelPerLetter)
        val bestSingle = ranked.firstOrNull()
        val useSplit = split != null && (bestSingle == null || split.second > bestSingle.second)
        val bestScore = if (useSplit) split!!.second else bestSingle?.second
        val runnerUp = if (useSplit) bestSingle?.second else listOfNotNull(ranked.getOrNull(1)?.second, split?.second).maxOrNull()

        val emojiFor: (String) -> String? = { PredictiveEmojiEngine.getSuggestedEmojis(it)?.firstOrNull() }
        if (debugScores) lastDebug = "keep=%.2f split=%s ranked=%s".format(keepScore, split, ranked.take(5).map { "${it.first.term}:%.2f".format(it.second) })

        // Autocorrect when the word isn't a real word and one fix clearly beats keeping it.
        val willCorrect = autocorrectEnabled && !known && !ignored && bestScore != null &&
            rawInput.length >= 2 && !(rawInput.length > 1 && rawInput.all { it.isUpperCase() }) &&
            bestScore - keepScore > (if (useSplit) tu.splitMargin else tu.margin) &&
            (runnerUp == null || slip || bestScore - runnerUp > tu.runnerUpMargin) &&
            (!pt || (!useSplit && BrazilianPortuguese.confident(rawInput, bestSingle?.first,
                bestScore - keepScore, bestScore - (runnerUp ?: Double.NEGATIVE_INFINITY))))

        if (caseFix != null) {
            // Keep the longer words this may be the start of in the bar ("mann" → Mann | Mannschaft).
            val more = completions.map { cased(it.term) }.firstOrNull { !it.equals(caseFix, true) }
            return AutocorrectResult(caseFix, rawInput, more ?: "", false, rawInput, isAutocorrectCandidate = true)
        }

        // Badly mashed words ("nosjjssjtsj"): nothing within two edits wins, so read the taps as a swipe.
        if (!willCorrect && !known && lettersOnly && lower.length >= 5 && keyMatrix != null && split == null) {
            rescueByShape(d, lower, touchPoints, keyMatrix, kw)?.let { (word, sure) ->
                val cased = applyCasing(word, rawInput)
                if (sure && autocorrectEnabled && !ignored && !rawInput.all { it.isUpperCase() } && (!pt || ranked.isEmpty()))
                    return AutocorrectResult(cased, rawInput, "", false, rawInput, isAutocorrectCandidate = true)
                if (ranked.isEmpty() && split == null)
                    return AutocorrectResult(cased, rawInput, "", false, rawInput, isAutocorrectCandidate = false)
            }
        }

        val completionWords = completions.map { properNouns[it.term]?.takeIf { _ -> english && !knownInOtherLanguage(it.term) } ?: cased(it.term) }

        return if (willCorrect) {
            val fixWord = if (useSplit) split!!.first else bestSingle!!.first.term
            val fix = if (useSplit) applyCasing(fixWord, rawInput) else cased(fixWord)
            // The other slot: a completion if the word may be unfinished, else the next-best fix.
            val alt = completionWords.firstOrNull { !it.equals(fix, true) }
                ?: ranked.map { applyCasing(it.first.term, rawInput) }.firstOrNull { !it.equals(fix, true) }
            val emoji = emojiFor(fixWord.substringAfterLast(' '))
            AutocorrectResult(fix, rawInput, emoji ?: alt ?: "", false, rawInput, isAutocorrectCandidate = true, suggestedEmoji = emoji)
        } else {
            // Keep what was typed in the middle (quoted on the left on iOS) and offer completions / fixes.
            // Finishing the word being typed comes first (iOS), then spelling alternatives.
            val fixes = (listOfNotNull(split?.takeIf { useSplit }?.first) + ranked.map { it.first.term }).map { applyCasing(it, rawInput) }
            val others = (if (known) completionWords else fixes.take(1) + completionWords.take(1) + fixes.drop(1) + completionWords.drop(1))
                .filter { !it.equals(rawInput, true) }.distinct()
            val emoji = emojiFor(lower)
            AutocorrectResult(
                centerCandidate = others.getOrNull(0) ?: "",
                leftCandidate = rawInput,
                rightCandidate = emoji ?: others.getOrNull(1) ?: "",
                isExactMatch = known,
                rawTypedWord = rawInput,
                isAutocorrectCandidate = false,
                suggestedEmoji = emoji,
                inlinePrediction = completionWords.firstOrNull()?.substring(rawInput.length.coerceAtMost(completionWords.first().length))
            )
        }
    }

    /**
     * Reads the taps of a word that is too far from anything (more than two edits) as one swipe
     * and lets the glide decoder pick the word. Returns the word and whether it is sure enough to
     * autocorrect (its score beats the runner-up by [RESCUE_MARGIN]); null when there's no shape.
     */
    private fun rescueByShape(d: LangData, lower: String, touches: List<TouchPoint>?, keys: Map<Char, KeyCenter>, kw: Float): Pair<String, Boolean>? {
        val scored = shapeScores(d, lower, touches, keys, kw) ?: return null
        // Only words that differ from the typed letters by slips onto neighbouring keys and doubled taps.
        val top = scored.firstOrNull() ?: return null
        if (top.first == lower) return null  // the shape is the word as typed: leave it
        // Only words that differ from the typed letters by slips onto neighbouring keys and doubled taps.
        val near0 = scored.take(RESCUE_POOL).filter { it.first.first() == lower.first() && slipCost(lower, it.first, keys, kw) <= RESCUE_MAX_SLIP }
        if (TAP_LAMBDA >= 0.0 && near0.isNotEmpty()) {
            // Score each word by how well the taps land on its keys and how common it is.
            val pts = touches?.takeIf { it.size == lower.length }?.map { it.x to it.y }
                ?: lower.map { c -> keys[c]?.let { it.x to it.y } ?: return null }
            val ranked = near0.map { (w, shape) -> Triple(w, shape, tapScore(pts, w, keys, kw) + TAP_LAMBDA * kotlin.math.ln(unigram(d, w) + 1.0)) }
                .sortedByDescending { it.third }
            val best = ranked.first()
            val m = best.third - (ranked.getOrNull(1)?.third ?: Double.NEGATIVE_INFINITY)
            // The shape alone was already sure (the rule before tap scoring) and the taps agree.
            val shapeBest = near0.first()
            val shapeRunner = scored.firstOrNull { it.first != shapeBest.first && it.first.first() == lower.first() }?.second ?: Double.NEGATIVE_INFINITY
            if (m > TAP_MARGIN && best.second >= RESCUE_MIN_SCORE) return best.first to true
            if (shapeBest.second >= RESCUE_MIN_SCORE && shapeBest.second - shapeRunner > RESCUE_MARGIN) return shapeBest.first to true
            return best.first to false
        }
        val near = near0
        val best = near.firstOrNull() ?: return null
        // A weak shape is only a guess for the bar.
        if (best.second < RESCUE_MIN_SCORE) return best.first to false
        // Sure only when no other word starting with the same letter comes close, plausible or not.
        val runner = scored.firstOrNull { it.first != best.first && it.first.first() == lower.first() }?.second ?: Double.NEGATIVE_INFINITY
        val m = best.second - runner
        // A clean slip pattern (few, close slips) may win by a smaller margin.
        return best.first to (m > RESCUE_MARGIN || (m > RESCUE_LOW_MARGIN && slipCost(lower, best.first, keys, kw) <= RESCUE_LOW_SLIP))
    }

    /**
     * How well taps [pts] fit [word]'s keys, as a log-likelihood (higher is better). Each tap is a
     * Gaussian around its key (as in AOSP LatinIME's spatial model); a tap may repeat the letter
     * before it (a doubled tap), be extra, or a letter may be skipped, each at a fixed cost.
     */
    fun tapScore(pts: List<Pair<Float, Float>>, word: String, keys: Map<Char, KeyCenter>, kw: Float): Double {
        val sig2 = 2.0 * (TAP_SIGMA * kw) * (TAP_SIGMA * kw)
        fun hit(i: Int, j: Int): Double {
            val k = keys[word[j]] ?: return TAP_EXTRA
            val dx = (pts[i].first - k.x).toDouble(); val dy = (pts[i].second - k.y).toDouble()
            return (dx * dx + dy * dy) / sig2
        }
        val n = pts.size; val m = word.length
        val inf = 1e18
        // dp[i][j]: taps 0..i-1 used, letters 0..j-1 covered.
        val dp = Array(n + 1) { DoubleArray(m + 1) { inf } }
        dp[0][0] = 0.0
        for (i in 0..n) for (j in 0..m) {
            val c = dp[i][j]; if (c >= inf) continue
            if (i < n && j < m) dp[i + 1][j + 1] = minOf(dp[i + 1][j + 1], c + hit(i, j))
            if (i < n && j > 0) dp[i + 1][j] = minOf(dp[i + 1][j], c + hit(i, j - 1) + TAP_DOUBLE)
            if (i < n) dp[i + 1][j] = minOf(dp[i + 1][j], c + TAP_EXTRA)
            if (j < m) dp[i][j + 1] = minOf(dp[i][j + 1], c + TAP_SKIP)
        }
        return -dp[n][m]
    }

    /**
     * Edit distance from what was typed to [word] where a slip onto a neighbouring key costs 0.3,
     * a doubled tap 0.15 and anything else 1.2, so mashing stays cheap and a different word doesn't.
     */
    fun slipCost(typed: String, word: String, keys: Map<Char, KeyCenter>, kw: Float): Double {
        fun sub(a: Char, b: Char): Double {
            if (a == b) return 0.0
            val ka = keys[a] ?: return 1.0; val kb = keys[b] ?: return 1.0
            return if (kotlin.math.hypot(ka.x - kb.x, ka.y - kb.y) < kw * 1.3f) 0.3 else 1.0
        }
        val n = typed.length; val m = word.length
        val dp = Array(n + 1) { DoubleArray(m + 1) }
        for (i in 1..n) dp[i][0] = dp[i - 1][0] + if (i > 1 && typed[i - 1] == typed[i - 2]) 0.15 else 1.2
        for (j in 1..m) dp[0][j] = j * 1.2
        for (i in 1..n) for (j in 1..m) {
            val extra = if (i > 1 && typed[i - 1] == typed[i - 2]) 0.15 else 1.2
            dp[i][j] = minOf(dp[i - 1][j - 1] + sub(typed[i - 1], word[j - 1]), dp[i - 1][j] + extra, dp[i][j - 1] + 1.2)
        }
        return dp[n][m]
    }

    /** The glide decoder's words for the taps of [lower], best first (only words that still look like it). */
    private fun shapeScores(d: LangData, lower: String, touches: List<TouchPoint>?, keys: Map<Char, KeyCenter>, kw: Float): List<Pair<String, Double>>? {
        val pts = touches?.takeIf { it.size == lower.length }?.map { it.x to it.y }
            ?: lower.map { c -> keys[c]?.let { it.x to it.y } ?: return null }
        // Repeated taps on one key add nothing to the shape.
        val path = pts.filterIndexed { i, p -> i == 0 || kotlin.math.hypot(p.first - pts[i - 1].first, p.second - pts[i - 1].second) > kw * 0.3f }
        if (path.size < 3 || kw <= 0f) return null
        val glide = d.glide
        return try {
            glide.features(path.map { it.first }.toFloatArray(), path.map { it.second }.toFloatArray(), keys, kw)
                .filter { it.word.length >= 3 && it.word.length <= lower.length + 1 && it.word.length >= path.size - 3 }
                .map { it.word to glide.score(it) }.sortedByDescending { it.second }.distinctBy { it.first }
        } catch (e: Exception) { null }
    }

    /** For tuning: the shape decoder's ranked words for a typed word. */
    fun shapeScoresForTest(word: String, touches: List<TouchPoint>?, keys: Map<Char, KeyCenter>): List<Pair<String, Double>> {
        val d = data ?: return emptyList()
        return shapeScores(d, word.lowercase(), touches, keys, channel.keyWidth(keys)) ?: emptyList()
    }

    /**
     * P(next character | prefix, previous words) for predictive key hitboxes. Derived from
     * weighted word completions of [prefix] and next-word predictions for the sentence
     * context in the active language. Keys are lowercase letters and values sum to 1.
     * Empty when the dictionary is not ready or has no prediction (static fallback).
     *
     * Only asked for a tap between two keys, so ordinary taps cost nothing.
     * (Issue #16; from Esensats' PR #23.)
     */
    fun nextCharProbabilities(prefix: String, previousWords: List<String>): Map<Char, Double> {
        val lower = prefix.lowercase()
        val d = data
        if (d == null || dataLanguage != currentLanguage || currentLanguage in PREDICTION_ONLY) return emptyMap()
        val tu = autocorrectTuning
        val weights = HashMap<String, Double>()

        if (lower.isEmpty()) {
            // After a space (or at the start): first letter of the predicted next word.
            val cands = LinkedHashSet<String>()
            for (ctx in contexts(previousWords).reversed()) cands += d.nextWords.next(ctx, 20)
            cands += personalNext(previousWords, 20)
            if (previousWords.isEmpty() && currentLanguage == LanguageLayout.QWERTY) cands += CHAT_STARTS.keys
            val chatWeight = predictionTuning.chatStartWeight
            for (w in cands) {
                if (w.isEmpty() || !w[0].isLetter()) continue
                var p = contextProb(d, w, previousWords)
                if (previousWords.isEmpty() && currentLanguage == LanguageLayout.QWERTY) {
                    val chat = CHAT_STARTS[w]
                    p = if (chat != null) (1 - chatWeight) * p + chatWeight * chat else (1 - chatWeight) * p
                }
                if (p > 0.0) weights[w] = p
            }
        } else {
            // Mid-word: completions of the prefix, weighted by unigram frequency and context.
            val pool = LinkedHashSet<String>()
            d.lexicon.completions(lower, limit = 60, maxScan = 8_000).forEach { pool += it.term }
            for (ctx in contexts(previousWords)) d.nextWords.next(ctx, 20).forEach { if (it.length > lower.length && it.startsWith(lower)) pool += it }
            personalNext(previousWords, 20).forEach { if (it.length > lower.length && it.startsWith(lower)) pool += it }
            synchronized(lock) { learned.keys.forEach { if (it.length > lower.length && it.startsWith(lower)) pool += it } }
            var maxScore = Double.NEGATIVE_INFINITY
            val scored = ArrayList<Pair<String, Double>>(pool.size)
            for (w in pool) {
                if (w.length <= lower.length || !w[lower.length].isLetter()) continue
                val s = languageScore(d, w, previousWords, tu)
                if (s > maxScore) maxScore = s
                scored += w to s
            }
            if (scored.isEmpty() || maxScore == Double.NEGATIVE_INFINITY) return emptyMap()
            for ((w, s) in scored) weights[w] = kotlin.math.exp(s - maxScore)
        }

        val chars = HashMap<Char, Double>()
        var total = 0.0
        for ((w, weight) in weights) {
            if (weight <= 0.0 || w.length <= lower.length) continue
            val c = w[lower.length].lowercaseChar()
            if (!c.isLetter()) continue
            chars[c] = (chars[c] ?: 0.0) + weight
            total += weight
        }
        if (total <= 0.0) return emptyMap()
        return chars.mapValues { it.value / total }
    }

    /** Autocorrect weights (log-probabilities in nats); tuned with AutocorrectReport. */
    data class AutocorrectTuning(
        val novelWord: Double = -16.0,      // log-prob of a word the dictionary doesn't know…
        val formBonus: Double = -5.0,      // added to ln P(a listed stem + a common ending)
        val novelPerLetter: Double = 1.3,  // …minus this per letter (long unknown words are mostly typos)
        val junkPenalty: Double = 3.5,     // book-scan entries count for less than real words
        val margin: Double = 0.5,          // a fix must beat keeping the word by this much
        val splitMargin: Double = 1.0,     // …two words by a little more ("quibbleton" isn't "quibble ton")
        val runnerUpMargin: Double = 0.15, // …and the second-best fix by this much
        val contextLambda: Double = 0.15,  // weight of the previous words (tuned with ContextTuning)
        val splitContextLambda: Double = 0.35, // previous words when reading a missed space
        val splitCost: Double = 1.0,       // missed space bar
        val slipSplitCost: Double = 3.0,   // space typed as c / v / b / n
        val lmWeight: Double = 0.5,        // word likelihood vs typing-error likelihood
        val nextWeight: Double = 0.3,      // the word after the cursor (mid-sentence fixes, ContextTuning)
        val channel: NoisyChannel.Costs = NoisyChannel.Costs()
    )

    /** Scores behind the last suggestion (tests / tuning only; off on the keyboard). */
    @Volatile var lastDebug: String = ""
    var debugScores = false
    /** Tests: treat this word as one no list has. */
    @Volatile var hiddenForTest: String? = null

    var autocorrectTuning = DEFAULT_TUNING
        set(value) { field = value; channel = NoisyChannel(value.channel); pressedChannel = NoisyChannel(value.channel.copy(subBase = value.channel.subBase + PRESSED_SUB)) }
    private var channel = NoisyChannel(autocorrectTuning.channel)
    /** Amharic and Tigrinya: nearly every slip still makes a possible syllable, so a wrong key counts for more. */
    private var pressedChannel = NoisyChannel(autocorrectTuning.channel.let { it.copy(subBase = it.subBase + PRESSED_SUB) })

    /** Corpus count of a real word (0 for junk entries and unknown words). */
    private fun unigram(d: LangData, w: String): Long {
        if (isBlocked(w)) return 0L
        val r = d.lexicon.rankOf(w)
        val c = if (r >= 0) d.cleanCount[r] else 0L
        return maxOf(c, synchronized(lock) { learned[w] } ?: 0L)
    }

    /** Prediction weights; tuned with PredictionReport. */
    data class PredictionTuning(
        val trigramWeight: Double = 0.9,   // two-word context vs one-word context
        val personalPrior: Double = 150.0,  // how many of the user's own uses after one word outweigh the built-in data
        val personalPrior2: Double = 30.0,  // …after two words (30 with bar picks counting double, 1.7.0)
        val completionLambda: Double = 0.95, // context vs overall frequency when finishing a word
        val chatStartWeight: Double = 0.3   // messaging prior at the start of a sentence
    )

    var predictionTuning = PredictionTuning()

    /** The last 1–3 words as n-gram contexts ("<s>" marks the start of the sentence), longest last. */
    private fun contexts(prevWords: List<String>): List<String> {
        val w = (listOf("<s>") + prevWords.map { it.lowercase() }).takeLast(3)
        return (w.size - 1 downTo 0).map { w.subList(it, w.size).joinToString(" ") }.filter { it != "<s>" || prevWords.isEmpty() }
    }

    /**
     * P(word | the previous words) from the n-gram table (0 if unlisted): the longest
     * context the table knows, interpolated with the shorter ones.
     */
    private fun contextProb(d: LangData, w: String, prevWords: List<String>): Double {
        val all = contexts(prevWords)
        val ctxs = all.filter { d.nextWords.hasContext(it) }
        val l = predictionTuning.trigramWeight
        var p = 0.0
        if (ctxs.isNotEmpty()) {
            p = d.nextWords.prob(ctxs[0], w)
            for (i in 1 until ctxs.size) p = l * d.nextWords.prob(ctxs[i], w) + (1 - l) * p
        }
        // The user's own phrases count as extra evidence on top of the built-in odds
        // (P = (times typed + α·P) / (n + α)), longest context first.
        synchronized(personal) {
            for (c in all) {
                val n = personalTotal[c] ?: continue
                if (n <= 0) continue
                val k = personal[c]?.get(w) ?: 0
                // A repeated phrase ("at the gym") is stronger evidence than a habit after one word.
                val a = if (' ' in c) predictionTuning.personalPrior2 else predictionTuning.personalPrior
                p = (k + a * p) / (n + a)
            }
        }
        return p
    }

    /** Words the user has typed after these contexts, most frequent first. */
    private fun personalNext(prevWords: List<String>, limit: Int): List<String> = synchronized(personal) {
        contexts(prevWords).reversed().flatMap { c -> personal[c]?.entries?.sortedByDescending { it.value }?.take(limit)?.map { it.key } ?: emptyList() }.distinct()
    }

    /** ln P(word | previous words): unigram interpolated with the n-gram table and the user's habits. */
    private fun languageScore(d: LangData, w: String, prevWords: List<String>, tu: AutocorrectTuning): Double {
        val uni = unigram(d, w).toDouble() / kotlin.math.exp(d.lnTotal)
        val ctx = contextProb(d, w, prevWords)
        return ln((1 - tu.contextLambda) * uni + tu.contextLambda * ctx + 1e-12)
    }

    /** Best two-word reading of a run-together word, with its score. */
    private fun bestSplit(d: LangData, typed: String, prevWords: List<String>, tu0: AutocorrectTuning): Pair<String, Double>? {
        val tu = tu0.copy(contextLambda = tu0.splitContextLambda)
        var best: Pair<String, Double>? = null
        fun ok(w: String) = (w.length >= 2 || w == "a" || w == "i") && unigram(d, w) > 0
        fun consider(a: String, b: String, cost: Double) {
            // No word starts with a vowel sign or another mark.
            if (!ok(a) || !ok(b) || b[0].isMark()) return
            val sc = tu.lmWeight * (languageScore(d, a, prevWords, tu) + languageScore(d, b, prevWords + a, tu)) - cost
            if (best == null || sc > best!!.second) best = "${if (a == "i") "I" else a} $b" to sc
        }
        for (i in 1 until typed.length) {
            consider(typed.substring(0, i), typed.substring(i), tu.splitCost)
            if (typed[i] in "cvbn" && i < typed.length - 1) consider(typed.substring(0, i), typed.substring(i + 1), tu.slipSplitCost)
        }
        return best
    }

    /** Next-word predictions after a space (or at the start of a sentence). */
    private fun nextWordResult(previousWords: List<String>): AutocorrectResult {
        val prev = previousWords.lastOrNull()?.lowercase()
        val d = data
        val scores = HashMap<String, Double>()
        if (d != null) {
            val cands = LinkedHashSet<String>()
            for (ctx in contexts(previousWords).reversed()) cands += d.nextWords.next(ctx, 10)
            cands += personalNext(previousWords, 5).filter { it !in CONTRACTIONS }
            for (w in cands) if (!isBlocked(w)) scores[w] = contextProb(d, w, previousWords)
            // Sentence start in English: the built-in counts come from books and subtitles
            // ("the", "he"); people texting start with "I", "hey", "thanks"… Blend a
            // messaging prior in (the user's own habits still win through contextProb).
            if (previousWords.isEmpty() && currentLanguage == LanguageLayout.QWERTY) {
                val w = predictionTuning.chatStartWeight
                for ((word, p) in CHAT_STARTS) if (!isBlocked(word)) scores[word] = (1 - w) * (scores[word] ?: contextProb(d, word, previousWords)) + w * p
                for (k in scores.keys.toList()) if (k !in CHAT_STARTS) scores[k] = (1 - w) * scores[k]!!
            }
        }
        if (scores.isEmpty() && currentLanguage == LanguageLayout.QWERTY && prev == null) listOf("i", "the", "i'm").forEachIndexed { i, w -> scores[w] = 1.0 - i * 0.1 }
        val startOfSentence = previousWords.isEmpty()
        val list = scores.entries.sortedByDescending { it.value }.map { it.key }.take(3).map { w ->
            when {
                w == "i" || w.startsWith("i'") -> w.replaceFirstChar { it.uppercaseChar() }
                startOfSentence -> currentLanguage.capital(w)
                else -> w
            }
        }
        val emoji = prev?.let { PredictiveEmojiEngine.getSuggestedEmojis(it)?.firstOrNull() }
        if (list.isEmpty() && emoji == null) return AutocorrectResult.Empty
        // iOS puts the most likely word in the middle.
        return AutocorrectResult(
            centerCandidate = list.getOrNull(0) ?: "",
            leftCandidate = list.getOrNull(1) ?: "",
            rightCandidate = emoji ?: list.getOrNull(2) ?: "",
            isExactMatch = true,
            rawTypedWord = "",
            suggestedEmoji = emoji
        )
    }


    private fun learnedLookup(input: String): List<SymSpellLexicon.Suggestion> = synchronized(lock) {
        learned.entries.mapNotNull { (w, c) ->
            val dist = SymSpellLexicon.damerauOsa(input, w, 2)
            if (dist in 1..2) SymSpellLexicon.Suggestion(w, dist, c) else null
        }
    }

    private fun collapseDoubles(w: String): String {
        val sb = StringBuilder(w.length)
        for (c in w) if (sb.isEmpty() || sb.last() != c) sb.append(c)
        return sb.toString()
    }

    private fun applyCasing(word: String, typed: String): String = when {
        typed.length > 1 && typed.all { it.isUpperCase() } -> currentLanguage.capitals(word)
        typed.firstOrNull()?.isUpperCase() == true -> currentLanguage.capital(word)
        else -> word
    }

    // ------------------------------------------------------------------ learning

    private var wordsSinceLastBackup = 0

    /**
     * What this user types after a given context ("<s>", "see", "see you" → next word →
     * times). Learned as they type, kept on the device (user dictionary database), and
     * mixed into predictions, completions and autocorrect: the more often a phrase is
     * used, the more it is trusted over the built-in data.
     */
    private val personal = HashMap<String, HashMap<String, Int>>()
    private val personalTotal = HashMap<String, Int>()

    private fun addPersonal(ctx: String, w: String, n: Int) = synchronized(personal) {
        if (personal.size >= MAX_PERSONAL_CONTEXTS && !personal.containsKey(ctx)) return
        val m = personal.getOrPut(ctx) { HashMap() }
        if (m.size >= 40 && !m.containsKey(w)) {
            val weakest = m.minByOrNull { it.value }!!
            m.remove(weakest.key); personalTotal[ctx] = (personalTotal[ctx] ?: 0) - weakest.value
        }
        m[w] = (m[w] ?: 0) + n
        personalTotal[ctx] = (personalTotal[ctx] ?: 0) + n
    }

    /**
     * Reset Keyboard Dictionary (iOS): forgets every learned word, phrase and undone
     * correction, on disk and in memory, then reloads the built-in dictionary.
     */
    fun forgetEverythingLearned() {
        synchronized(learningEpoch) {
            learningEpoch.incrementAndGet()
            userDb.clearAll()
        }
        personalFixes.clear(); tentativeFixes.clear(); fixPrefs.edit().clear().apply()
        undoManager.clearAllIgnored()
        synchronized(blocked) { blocked.clear() }
        EmailMemory(context).clear()
        org.iosclone.keyboard.ime.ConversionChoices.clear(context)
        synchronized(personal) { personal.clear(); personalTotal.clear() }
        val lang = currentLanguage
        synchronized(lock) {
            learned.clear(); pending.clear()
            data = null; dataLanguage = null
            loading.clear()
        }
        setLanguage(lang)
    }

    /** Tests: forget the user's phrases (memory only). */
    fun resetPersonalForTest() = synchronized(personal) { personal.clear(); personalTotal.clear() }

    private fun remember(write: () -> Unit) {
        val epoch = learningEpoch.get()
        scope.launch(writes) {
            synchronized(learningEpoch) {
                if (learningEpoch.get() == epoch) write()
            }
        }
    }

    // ------------------------------------------------------------------ your own fixes

    /**
     * Fixes learned from the user: they typed X (not a word), then fixed it to Y themselves
     * (picked Y in the bar, or backspaced and retyped it). Next time X becomes Y on its own,
     * even when X is too far from Y for normal autocorrect ("nosjjssjtsj" → "nothing").
     * Kept in its own file so saving one doesn't refresh the keyboard's settings.
     */
    private val fixPrefs = context.getSharedPreferences("ios_keyboard_learning", android.content.Context.MODE_PRIVATE)
    private val personalFixes: MutableMap<String, String> = java.util.concurrent.ConcurrentHashMap<String, String>().also { m ->
        try {
            val o = org.json.JSONObject(fixPrefs.getString("fixes", "{}") ?: "{}")
            for (k in o.keys()) m[k] = o.getString(k)
        } catch (_: Exception) {}
    }

    private val tentativeFixes = object : LinkedHashMap<String, String>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 256
    }

    private fun fixKey(lower: String) = if (currentLanguage == LanguageLayout.QWERTY) lower else "${currentLanguage.name}:$lower"

    private fun saveFixes() {
        val o = org.json.JSONObject()
        for ((k, v) in personalFixes.entries.take(2000)) o.put(k, v)
        fixPrefs.edit().putString("fixes", o.toString()).apply()
    }

    /** The user fixed [typed] to [intended] by hand: remember it. */
    fun learnFix(typed: String, intended: String) {
        if (incognito) return
        val t = typed.trim().lowercase(); val i = intended.trim()
        if (t.length < 2 || i.isEmpty() || t == i.lowercase() || !t.all { it.inWord() } || !i.all { it.inWord() }) return
        val key = fixKey(t)
        val replacement = i.lowercase()
        // Choosing a completion is not a request to make the prefix a permanent shortcut.
        if (replacement.startsWith(t) || undoManager.isIgnored(t) || t.length > 32 || i.length > 32) return
        if (currentLanguage == LanguageLayout.PORTUGUESE && conservativePortuguese) {
            if (t.length < 4 || BrazilianPortuguese.protect(typed, t) || isKnownWord(t)) return
            if (tentativeFixes.put(key, replacement) != replacement) return
            tentativeFixes.remove(key)
        }
        personalFixes[key] = replacement
        saveFixes()
    }

    /** Tests / Settings: the fix learned for [typed], if any. */
    fun learnedFixFor(typed: String): String? = personalFixes[fixKey(typed.lowercase())]

    /** Close to a common real word (so more likely a misspelling than a new word). */
    private fun looksLikeTypo(w: String): Boolean {
        val d = data ?: return false
        if (w.length < 3) return false
        // One slip (a wrong, missing, extra or swapped letter) is how typos usually look;
        // two only for long words, so new short words ("zorbly") still learn quickly.
        return d.lexicon.lookup(w, maxDistance = if (w.length >= 8) 2 else 1, limit = 8).any { s ->
            s.distance > 0 && d.lexicon.rankOf(s.term).let { r -> r in 0 until 30_000 && d.cleanCount[r] > 0 }
        }
    }

    /** Settings › Learning Speed: how many uses teach a new word, and one that looks like a typo. */
    @Volatile private var learnAfter = LEARN_AFTER
    @Volatile private var learnAfterTypo = LEARN_AFTER_TYPO
    fun setLearningSpeed(speed: String) {
        val (word, typo) = when (speed) { "fast" -> 1 to 3; "slow" -> 6 to 14; else -> LEARN_AFTER to LEARN_AFTER_TYPO }
        learnAfter = word; learnAfterTypo = typo
    }

    // Words never suggested or corrected to (hold a word in the bar). Typing one still works.
    private val blocked: MutableSet<String> = HashSet<String>().also { s -> try { s += userDb.getAllBlockedWords() } catch (_: Exception) {} }
    fun isBlocked(word: String): Boolean = synchronized(blocked) { blocked.isNotEmpty() && word.lowercase() in blocked }

    fun blockWord(word: String) {
        val lower = word.trim().lowercase()
        if (lower.isEmpty()) return
        synchronized(blocked) { blocked += lower }
        forgetWord(lower)
        remember { userDb.addBlockedWord(lower) }
    }

    fun unblockWord(word: String) {
        val lower = word.trim().lowercase()
        if (synchronized(blocked) { blocked.remove(lower) }) remember { userDb.removeBlockedWord(lower) }
    }

    /** A word this user taught the keyboard (not one of the built-in list). */
    fun isLearned(word: String): Boolean {
        val lower = word.trim().lowercase()
        return synchronized(lock) { learned.containsKey(lower) || data?.userWords?.containsKey(lower) == true }
    }

    /** Forgets one learned word, the phrases that end in it and the fixes that lead to it. */
    fun forgetWord(word: String) {
        val lower = word.trim().lowercase()
        if (lower.isEmpty()) return
        val language = currentLanguage
        val inList = synchronized(lock) { learned.remove(lower); pending.remove(lower); data?.userWords?.containsKey(lower) == true }
        synchronized(personal) {
            for ((ctx, next) in personal) next.remove(lower)?.let { personalTotal[ctx] = (personalTotal[ctx] ?: it) - it }
        }
        if (personalFixes.values.removeAll { it.equals(lower, ignoreCase = true) }) saveFixes()
        undoManager.clearIgnored(lower)
        // A word learned before this start is part of the loaded list: load it again without the word.
        remember { userDb.forgetWord(lower, language.name); if (inList) reloadLanguage(language) }
    }

    /** Takes blocked words out of the bar; what was typed always stays. */
    private fun withoutBlocked(typed: String, r: AutocorrectResult): AutocorrectResult {
        if (r.shortcutReplacement != null || synchronized(blocked) { blocked.isEmpty() }) return r
        fun bad(w: String) = w.isNotBlank() && !w.equals(typed, true) && w.split(' ').any { isBlocked(it) }
        val inline = r.inlinePrediction?.takeUnless { bad(typed + it) }
        if (!bad(r.centerCandidate) && !bad(r.leftCandidate) && !bad(r.rightCandidate)) return if (inline == r.inlinePrediction) r else r.copy(inlinePrediction = inline)
        val rest = listOf(r.centerCandidate, r.rightCandidate).filter { it.isNotBlank() && !bad(it) }
        return r.copy(centerCandidate = rest.getOrElse(0) { "" }, rightCandidate = rest.getOrElse(1) { "" },
            leftCandidate = if (bad(r.leftCandidate)) typed else r.leftCandidate,
            isAutocorrectCandidate = r.isAutocorrectCandidate && !bad(r.centerCandidate), inlinePrediction = inline)
    }

    /** Tests: how many times [word] must be typed before it's learned. */
    fun timesNeededToLearnForTest(word: String): Int = synchronized(lock) { if (looksLikeTypo(word.lowercase())) learnAfterTypo else learnAfter }

    /** Learns words and phrases the user types (kept on the device). */
    /** Must hold [lock]: [lower] is now a word of the user's (known, completable, swipeable). */
    private fun learnLocked(lower: String) {
        pending.remove(lower)
        if (learned.size < 3000) learned[lower] = (learned[lower] ?: 0L) + USER_WORD_COUNT
        // New words become swipeable too (only once the decoder exists).
        data?.takeIf { it.glideBuilt }?.glide?.addWord(lower, USER_WORD_COUNT)
    }

    /**
     * The user insisted on this word (undid its correction or tapped it as typed in the
     * bar): learn it now instead of waiting for it to be typed [LEARN_AFTER] times.
     */
    /** The user undid a fix they taught us for [word]: it no longer applies. */
    fun dropFixFor(word: String) {
        val key = fixKey(word.trim().lowercase())
        tentativeFixes.remove(key)
        if (personalFixes.remove(key) != null) saveFixes()
    }

    fun learnWordNow(word: String, asked: Boolean = false) {
        if (incognito && !asked) return
        val lower = word.trim().lowercase()
        if (lower.length !in 2..32 || !lower.all { it.inWord() }) return
        dropFixFor(lower)
        unblockWord(lower)
        if (!undoManager.isIgnored(lower)) undoManager.ignoreWordPermanently(lower)
        synchronized(lock) { if (data?.lexicon?.contains(lower) != true) learnLocked(lower) }
        val language = currentLanguage.name
        remember { userDb.insertOrIncrementWord(lower, language, LEARN_AFTER) }
    }

    /** Tests: how many more times [word] must be typed before it is learned (0 = known). */
    fun timesUntilLearnedForTest(word: String): Int = synchronized(lock) {
        val l = word.lowercase()
        if (learned.containsKey(l) || data?.lexicon?.contains(l) == true) 0 else learnAfter - (pending[l] ?: 0)
    }

    /**
     * [picked]: the word was taken from the prediction bar. Such a phrase counts twice as much as
     * a typed one (package 9, change 3), so the user's own phrases rise above the built-in data sooner.
     */
    fun onWordCommitted(word0: String, previousWord: String? = null, previousWords: List<String>? = null, picked: Boolean = false) {
        if (incognito) return
        val word = (if (currentLanguage == LanguageLayout.PERSIAN) persianForm(word0) else oneForm(word0))
            .let { if (currentLanguage.isArabicScript) ArabicMarks.strip(it) else it }
        val trimmed = word.trim()
        if (trimmed.isEmpty() || trimmed.length > 32 || !trimmed.all { it.inWord() }) return
        val lower = trimmed.lowercase()
        val language = currentLanguage.name
        val prevs = (previousWords ?: listOfNotNull(previousWord)).takeLastWhile { token ->
            token.length in 1..32 && token.all { it.inWord() }
        }
        val ctxs = contexts(prevs).take(2) // one and two words of context (plus "<s>" at a sentence start)
        // Only the word pair counts double: after one word the built-in data is already good.
        fun weightFor(c: String) = if (picked && ' ' in c) PICKED_WEIGHT else 1
        for (c in ctxs) addPersonal(c, lower, weightFor(c))
        if (trimmed.length >= 2) synchronized(lock) {
            if (data?.lexicon?.contains(lower) != true) {
                val times = (pending[lower] ?: 0) + 1
                // A word one or two letters away from a common word is probably a typo that
                // slipped through ("thnks", "becuase"): it needs many more uses before it's learned.
                val need = if (looksLikeTypo(lower)) learnAfterTypo else learnAfter
                if (learned.containsKey(lower) || times >= need) learnLocked(lower) else pending[lower] = times
            }
        }
        remember {
            if (trimmed.length >= 2) userDb.insertOrIncrementWord(trimmed, language)
            for (c in ctxs) userDb.learnBigram(c, lower, language, weightFor(c))
            // Every 20 words, a backup in Documents: learned words survive a reinstall.
            if (++wordsSinceLastBackup >= 20) {
                wordsSinceLastBackup = 0
                try { UserDictionaryBackupHelper.backup(context, userDb) } catch (_: Exception) {}
            }
        }
    }

    /**
     * Spell checker for Proofread: the autocorrect decision for one word, given the words
     * before it (null = leave it). Text-replacement shortcuts are not expanded.
     */
    fun proofreadSpeller(): (String, List<String>) -> String? = { word, prev ->
        if (word.length < 2 || textReplacementManager.getReplacement(word) != null || isKnownWord(word)) null
        else getSuggestions(word, prev, autocorrectEnabled = true).takeIf { it.isAutocorrectCandidate && it.shortcutReplacement == null }
            ?.centerCandidate?.takeIf { it.isNotBlank() && !it.equals(word, true) }
    }

    /** Spelling suggestions for a word under the cursor (tap-to-fix callout). */
    fun getFuzzySuggestions(word: String, limit: Int = 3): List<String> {
        val lower = word.lowercase().trim()
        val d = data ?: return emptyList()
        if (lower.isEmpty()) return emptyList()
        return (d.lexicon.lookup(lower, 2, limit + 2) + learnedLookup(lower))
            .filter { it.distance > 0 }
            .sortedWith(compareBy<SymSpellLexicon.Suggestion> { it.distance }.thenByDescending { it.count })
            .map { applyCasing(it.term, word) }.distinct().take(limit)
    }

    companion object {
        private const val PRESSED_SUB = 1.0
        private val DEFAULT_TUNING = AutocorrectTuning()
        /**
         * Languages that do better with weights of their own (TypoGrid): how often a word is used
         * counts for less where one word has many near twins (Oromo gurracha / gurraacha, where a
         * doubled letter isn't just left out), the keys that were hit count for more.
         */
        private val TUNED: Map<LanguageLayout, AutocorrectTuning> = DEFAULT_TUNING.channel.let { c ->
            val near = DEFAULT_TUNING.copy(lmWeight = .4, runnerUpMargin = .1, channel = c.copy(subBase = .8))
            mapOf(LanguageLayout.OROMO to near.copy(channel = near.channel.copy(deleteDouble = 1.5)),
                LanguageLayout.TAJIK to near.copy(lmWeight = .35), LanguageLayout.TATAR to near, LanguageLayout.ALBANIAN to DEFAULT_TUNING.copy(lmWeight = .4))
        }
        private val TUNED_CHANNELS = TUNED.mapValues { NoisyChannel(it.value.channel) }
        /** How far the shape rescue's best word must beat the next one to autocorrect (glide score units). */
        var RESCUE_MARGIN = 2.0
        /** The most [slipCost] a rescued word may have. */
        var RESCUE_MAX_SLIP = 1.6
        /** The lowest shape score a rescue may autocorrect with. */
        var RESCUE_MIN_SCORE = -3.0
        /** …or this margin, when the slips cost at most [RESCUE_LOW_SLIP]. */
        var RESCUE_LOW_MARGIN = 2.0
        var RESCUE_LOW_SLIP = 0.0
        /** Tap scoring for the rescue: weight of ln(word count); below 0 turns it off. */
        var TAP_LAMBDA = 1.0
        var TAP_MARGIN = 3.0
        var TAP_SIGMA = 0.7
        var TAP_DOUBLE = 0.8
        var TAP_EXTRA = 4.0
        var TAP_SKIP = 4.0
        /** How many of the shape decoder's words the rescue looks at. */
        var RESCUE_POOL = 12

        /** Word list file for a language (null = none). */
        fun wordListFor(language: LanguageLayout): String? = when (language) {
            LanguageLayout.QWERTY -> "en_words.txt"
            LanguageLayout.SPANISH -> "es_words.txt"
            LanguageLayout.AZERTY -> "fr_words.txt"
            LanguageLayout.QWERTZ -> "de_words.txt"
            LanguageLayout.CYRILLIC -> "ru_words.txt"
            LanguageLayout.ITALIAN -> "it_words.txt"
            LanguageLayout.PORTUGUESE -> "pt_words.txt"
            LanguageLayout.DUTCH -> "nl_words.txt"
            LanguageLayout.POLISH -> "pl_words.txt"
            LanguageLayout.SWEDISH -> "sv_words.txt"
            LanguageLayout.NORWEGIAN -> "no_words.txt"
            LanguageLayout.DANISH -> "da_words.txt"
            LanguageLayout.TURKISH -> "tr_words.txt"
            LanguageLayout.INDONESIAN -> "id_words.txt"
            LanguageLayout.UKRAINIAN -> "uk_words.txt"
            LanguageLayout.ARABIC -> "ar_words.txt"
            LanguageLayout.VIETNAMESE -> "vi_words.txt"
            LanguageLayout.PERSIAN -> "fa_words.txt"
            LanguageLayout.HINDI -> "hi_words.txt"
            LanguageLayout.THAI -> "th_words.txt"
            LanguageLayout.KOREAN -> "ko_words.txt"
            // 1.7.0 keyboards (word lists built by tools/build_hunspell_lists.py).
            else -> org.iosclone.keyboard.layout.ImportedLayouts.specs[language]?.let { "${it.code}_words.txt" }
        }

        /** Benchmarks: compare with the 1.5.8 behaviour (no predictions outside English). */
        @Volatile var multilingualPredictionsOff = false

        /** Downloads a keyboard language needs (tiny APK): its word list or CJK converter. */
        fun packsFor(language: LanguageLayout): List<String> = when (language) {
            LanguageLayout.PORTUGUESE -> listOf("dictionaries/pt_words.txt", "dictionaries/pt_ngrams.txt",
                "dictionaries/pt_br_extra.txt")
            LanguageLayout.JAPANESE -> listOf("dictionaries/ja_sentences.bin")
            LanguageLayout.CHINESE_PINYIN -> listOf("dictionaries/zh_sentences.bin")
            else -> wordListFor(language)?.takeIf { !it.startsWith("en_") }
                ?.let { listOf("dictionaries/$it", "dictionaries/" + it.replace("_words.txt", "_ngrams.txt")) } ?: emptyList()
        }


        /** How messages usually start (rough shares), for sentence-start predictions. */
        val CHAT_STARTS: Map<String, Double> = linkedMapOf(
            "i" to 0.14, "i'm" to 0.05, "hey" to 0.05, "the" to 0.04, "thanks" to 0.035, "ok" to 0.03,
            "yes" to 0.025, "what" to 0.03, "can" to 0.025, "so" to 0.02, "how" to 0.025, "it's" to 0.02,
            "we" to 0.025, "you" to 0.02, "that's" to 0.015, "sorry" to 0.015, "please" to 0.012, "did" to 0.015,
            "do" to 0.015, "let's" to 0.012, "just" to 0.012, "no" to 0.015, "hi" to 0.015, "is" to 0.012, "are" to 0.012
        )

        /** Arabic-keyboard ي / ك (pasted text) as the Persian ی / ک the word list uses. */
        fun persianForm(s: String): String = s.replace('ي', 'ی').replace('ك', 'ک')

        @Volatile private var sharedInstance: DictionaryEngine? = null

        /** One engine per process: the keyboard and the system spell checker share it. */
        fun shared(context: Context): DictionaryEngine = sharedInstance?.takeIf { it.appContext === context.applicationContext } ?: synchronized(this) {
            sharedInstance?.takeIf { it.appContext === context.applicationContext } ?: DictionaryEngine(context.applicationContext).also {
                it.setLanguage(LanguageLayout.QWERTY)
                sharedInstance = it
            }
        }

        /** Corpus-scale count given to a word each time the user types it. */
        private const val USER_WORD_COUNT = 200_000L
        /** Times a new word must be typed before it's learned (iOS learns after a few uses). */
        const val LEARN_AFTER = 3
        /** Uses before a typo-looking word is learned (see looksLikeTypo). */
        const val LEARN_AFTER_TYPO = 7
        private const val MAX_PERSONAL_CONTEXTS = 30_000
        /** Languages with their own way of finding words and fixes (Korean on its keys, Thai without spaces); no glide typing. */
        val PREDICTION_ONLY = setOf(LanguageLayout.KOREAN, LanguageLayout.THAI, LanguageLayout.LAO, LanguageLayout.KHMER, LanguageLayout.BURMESE)
        private val PARTS = setOf(LanguageLayout.BENGALI, LanguageLayout.HINDI, LanguageLayout.SINHALA, LanguageLayout.TAMIL, LanguageLayout.MALAYALAM,
            LanguageLayout.MARATHI, LanguageLayout.NEPALI, LanguageLayout.PUNJABI, LanguageLayout.ODIA, LanguageLayout.ASSAMESE, LanguageLayout.KANNADA, LanguageLayout.YORUBA, LanguageLayout.IGBO)
        private val WITH_ENDINGS = setOf(LanguageLayout.ARMENIAN, LanguageLayout.GEORGIAN, LanguageLayout.TAMIL, LanguageLayout.TELUGU,
            LanguageLayout.MALAYALAM, LanguageLayout.SINHALA)
        /** How much a phrase picked from the bar counts, against 1 for a typed one. */
        @JvmField var PICKED_WEIGHT = 2

        private val CONTRACTIONS = mapOf(
            "dont" to "don't", "cant" to "can't", "wont" to "won't", "im" to "I'm", "ive" to "I've",
            "ill" to "I'll", "youre" to "you're", "theyre" to "they're", "isnt" to "isn't", "arent" to "aren't",
            "didnt" to "didn't", "doesnt" to "doesn't", "wasnt" to "wasn't", "werent" to "weren't",
            "couldnt" to "couldn't", "shouldnt" to "shouldn't", "wouldnt" to "wouldn't", "havent" to "haven't",
            "hasnt" to "hasn't", "hadnt" to "hadn't", "thats" to "that's", "whats" to "what's",
            "theres" to "there's", "heres" to "here's", "youve" to "you've", "youll" to "you'll",
            "theyve" to "they've", "weve" to "we've", "shes" to "she's", "hes" to "he's", "itll" to "it'll",
            "lets" to "let's", "ain't" to "ain't", "aint" to "ain't", "yall" to "y'all", "id" to "I'd", "iam" to "I am"
        )
    }
}
