package org.iosclone.keyboard.layout

object KeyboardLayoutFactory {

    private val ACCENTS_MAP = mapOf(
        'e' to listOf("ë", "é", "e", "è", "ê", "ě", "ẽ", "ē", "ė", "ę"),
        'y' to listOf("ÿ"),
        'u' to listOf("û", "ü", "ù", "ú", "ū"),
        'i' to listOf("î", "ï", "í", "ī", "į", "ì"),
        'o' to listOf("ô", "ö", "ò", "ó", "œ", "ø", "ō", "õ"),
        'a' to listOf("à", "á", "â", "ä", "æ", "ã", "å", "ā", "ą"),
        's' to listOf("ß", "ś", "š"),
        'd' to listOf("ð"),
        'l' to listOf("ł"),
        'z' to listOf("ž", "ź", "ż"),
        'c' to listOf("ç", "ć", "č"),
        'n' to listOf("ñ", "ń"),
        '0' to listOf("°"),
        '$' to listOf("€", "£", "¥", "₩", "₽", "¢"),
        '?' to listOf("¿"),
        '!' to listOf("¡"),
        '"' to listOf("“", "”", "„", "»", "«"),
        '\'' to listOf("‘", "’", "`"),
        '-' to listOf("–", "—", "•"),
        '/' to listOf("\\"),
        'е' to listOf("ё"),
        'ь' to listOf("ъ"),
        'г' to listOf("ґ"),
        'ا' to listOf("أ", "إ", "آ", "ٱ"),
        'ي' to listOf("ئ", "ى"),
        'و' to listOf("ؤ"),
        'ه' to listOf("ة"),
        'र' to listOf("ृ", "ऋ"),
        'क' to listOf("क़"),
        'ज' to listOf("ज़"),
        'फ' to listOf("फ़"),
        'ख' to listOf("ख़"),
        'ग' to listOf("ग़"),
        'ड' to listOf("ड़"),
        'ढ' to listOf("ढ़"),
        'ो' to listOf("ॉ"),
        'ओ' to listOf("ऑ"),
        'े' to listOf("ॅ"),
        '्' to listOf("़"),
        'ค' to listOf("ฅ"),
        'ข' to listOf("ฃ")
    )

    /**
     * Accent variants for a key, localized: German (QWERTZ) puts the umlaut of the
     * base key first so it is the quickest long-press to reach.
     */
    /** Vietnamese long-press: the toned vowels (useful in fields where Telex is off). */
    private val VIETNAMESE_ACCENTS = mapOf(
        'a' to listOf("à", "á", "ả", "ã", "ạ", "ă", "â"),
        'e' to listOf("è", "é", "ẻ", "ẽ", "ẹ", "ê"),
        'i' to listOf("ì", "í", "ỉ", "ĩ", "ị"),
        'o' to listOf("ò", "ó", "ỏ", "õ", "ọ", "ô", "ơ"),
        'u' to listOf("ù", "ú", "ủ", "ũ", "ụ", "ư"),
        'y' to listOf("ỳ", "ý", "ỷ", "ỹ", "ỵ"),
        'd' to listOf("đ"),
    )

    /** Persian long-press (Persian ی and ک on the keys; Arabic forms held). */
    private val PERSIAN_ACCENTS = mapOf(
        'ا' to listOf("آ", "أ", "إ"),
        'ی' to listOf("ئ", "ي", "ى"),
        'ک' to listOf("ك"),
        'ه' to listOf("ة", "ۀ", "هٔ"),
        'و' to listOf("ؤ"),
    )

    /** Zero-width non-joiner: the Persian half-space key types it. */
    const val ZWNJ = "\u200C"

    /**
     * Arabic vowel marks (iOS's ◌ً key, issue #29): tap for tanwin, hold for the rest and the
     * lengthening line. In iOS's order, left to right.
     */
    const val ARABIC_MARK = "\u064B"
    val ARABIC_MARKS = listOf("\u0653", "\u0670", "\u0640", "\u064C", "\u0652", "\u064D", "\u0650", "\u064E", "\u064F", ARABIC_MARK, "\u0651")

    /** What a key shows: an Arabic mark sits on a dotted circle, there is no letter to hold it. */
    fun shown(label: String): String =
        if (label.length == 1 && (label[0] in '\u064B'..'\u0653' || label[0] == '\u0670')) "\u25CC$label" else label

    /** The long-press letters of [c], for a letter held on a real keyboard. */
    fun accentsOf(language: LanguageLayout, c: Char): List<String> = accentsFor(language, c, c.isUpperCase())

    private fun accentsFor(language: LanguageLayout, c: Char, uppercase: Boolean): List<String> {
        if (language == LanguageLayout.VIETNAMESE) VIETNAMESE_ACCENTS[c.lowercaseChar()]?.let { v ->
            val all = v.take(2) + c.lowercaseChar().toString() + v.drop(2)
            return all.map { accentVariant(it, uppercase) }
        }
        if (language == LanguageLayout.PERSIAN) {
            val v = PERSIAN_ACCENTS[c] ?: return emptyList()
            return v.take(2) + c.toString() + v.drop(2)
        }
        // 1.7.0 keyboards: their own long-press letters (from HeliBoard), the plain letter third like iOS.
        ImportedLayouts.specs[language]?.let { spec ->
            val v = spec.popups[c.lowercaseChar()] ?: spec.popups[c] ?: return emptyList()
            val lower = if (spec.cased) c.lowercaseChar().toString() else c.toString()
            val all = (v.take(2) + lower + v.drop(2)).distinct()
            return if (spec.cased) all.map { accentVariant(it, uppercase) } else all
        }
        val raw = ACCENTS_MAP[c.lowercaseChar()] ?: return emptyList()
        // iOS 26 shows the plain letter inside the accent bar too (third slot), so a
        // long-press can always be released on the original character.
        val lower = c.lowercaseChar().toString()
        val base = if (c.isLetter() && lower !in raw) {
            val at = minOf(2, raw.size)
            raw.take(at) + lower + raw.drop(at)
        } else raw
        val ordered = if (language == LanguageLayout.QWERTZ) {
            val umlaut = when (c.lowercaseChar()) {
                'a' -> "ä"
                'o' -> "ö"
                'u' -> "ü"
                else -> null
            }
            if (umlaut != null) listOf(umlaut) + base.filter { it != umlaut } else base
        } else {
            base
        }
        return ordered.map { accentVariant(it, uppercase) }
    }

    /**
     * Uppercase form of an accent. "ß" upper-cases to the two-character "SS"
     * (wrong for a single key); use the capital sharp s "ẞ" (U+1E9E) instead.
     */
    private fun accentVariant(accent: String, uppercase: Boolean): String = when {
        !uppercase -> accent
        accent == "ß" -> "ẞ"
        else -> accent.uppercase()
    }

    fun createLayout(
        language: LanguageLayout,
        mode: KeyboardMode,
        oneHandedMode: OneHandedMode = OneHandedMode.NORMAL,
        returnKeyLabel: String = "return",
        showNumberRow: Boolean = false,
        showPeriodKey: Boolean = false,
        showCommaKey: Boolean = false,
        emojiInRow: Boolean = false,
        dictationInRow: Boolean = false,
        split: Boolean = false,
        globeInRow: Boolean = false,
        numberHints: Boolean = false,
        remap: Map<String, String> = emptyMap(),
        customSymbols: String = "",
        gboardSymbols: Boolean = false,
        customRows: List<String>? = null,
        fieldKind: Int = FIELD_TEXT,
        symbolHints: Boolean = false,
        customHints: Map<String, String> = emptyMap(),
        customLetters: String? = null,
        customNumbers: String? = null,
        customSymbolPage: String? = null,
        persianDigits: Boolean = true,
        /** Japanese / Chinese: their own punctuation (。、「」), the plain marks on long-press. */
        wideMarks: Boolean = false,
        /** "gb": English (UK), £ in place of $ on the number pages. */
        region: String = "",
        /** Move Buttons: the user's own places. */
        spots: ButtonSpots = ButtonSpots(),
        /** There is a bar under the keys to put buttons in. */
        barUsable: Boolean = false,
        /** A number-only field: its pad instead of the 123 page. */
        pad: NumberPad.Kind? = null,
        /** Landscape phone (few rows fit). */
        short: Boolean = false,
        /** Japanese: the kana keys that are flicked instead of the Romaji letters. */
        flick: Boolean = false
    ): KeyboardLayout {
        if (flick && language == LanguageLayout.JAPANESE && mode != KeyboardMode.NUMERIC && mode != KeyboardMode.SYMBOL)
            return KeyboardLayout(KanaFlick.rows(globeInRow, emojiInRow), mode, language).apply {
                isFlick = true
                heightRows = 4
                this.oneHandedMode = oneHandedMode
                this.returnKeyLabel = returnKeyLabel
            }
        if (pad != null && mode == KeyboardMode.NUMERIC) return KeyboardLayout(NumberPad.rows(pad, short), mode, language).apply {
            isPad = true
            heightRows = 4
            this.oneHandedMode = oneHandedMode
            this.returnKeyLabel = returnKeyLabel
        }
        val pound = region == "gb" && language == LanguageLayout.QWERTY
        val bottom = BottomRowSpec(showPeriodKey, emojiInRow, dictationInRow, split, globeInRow, showCommaKey, web = fieldKind, arabic = language.isArabicScript, stops = language.stops)
        val upper = mode == KeyboardMode.UPPERCASE || mode == KeyboardMode.CAPS_LOCK
        val myLetters = CustomLayouts.parse(customLetters)
        val myNumbers = CustomLayouts.parse(customNumbers)
        val mySymbols = CustomLayouts.parse(customSymbolPage)
        var rows = when (mode) {
            KeyboardMode.NUMERIC -> when {
                myNumbers != null -> customPageRows(myNumbers, KeyDefinition(code = -3, label = if (gboardSymbols) "=\\<" else "#+=", keyType = KeyType.SWITCH_SYMBOL, weight = 1.4f), bottom)
                gboardSymbols -> createGboardNumericRows(bottom, language)
                else -> createNumericRows(bottom, language, persianDigits, pound)
            }
            KeyboardMode.SYMBOL -> when {
                mySymbols != null -> customPageRows(mySymbols, KeyDefinition(code = -2, label = if (gboardSymbols) "?123" else "123", keyType = KeyType.SWITCH_NUMERIC, weight = 1.4f), bottom)
                gboardSymbols -> createGboardSymbolRows(bottom, language)
                else -> createSymbolRows(bottom, language, pound)
            }
            KeyboardMode.LOWERCASE, KeyboardMode.UPPERCASE, KeyboardMode.CAPS_LOCK ->
                if (myLetters != null) customAlphaRows(language, myLetters, upper, showNumberRow, bottom)
                else createAlphaRows(language, uppercase = upper, showNumberRow = showNumberRow, bottom = bottom, numberHints = numberHints, customRows = customRows)
        }
        // Link / email fields: "." holds the web endings (.com, .org…), on every page.
        if (fieldKind != FIELD_TEXT) rows = rows.map { row -> row.map { k ->
            if (k.keyType == KeyType.CHARACTER && k.label == ".") k.copy(accents = WEB_ENDINGS) else k } }
        // Gboard style: the letters page opens "?123".
        if (gboardSymbols) rows = rows.map { row -> row.map { if (it.keyType == KeyType.SWITCH_NUMERIC && it.label == "123") it.copy(label = "?123") else it } }
        if (wideMarks && fieldKind == FIELD_TEXT) {
            val marks = if (language == LanguageLayout.JAPANESE) JAPANESE_MARKS else CHINESE_MARKS
            val own = mode == KeyboardMode.NUMERIC && myNumbers != null || mode == KeyboardMode.SYMBOL && mySymbols != null
            if (!own) rows = rows.map { row -> row.map { k ->
                val m = if (k.keyType == KeyType.CHARACTER) marks[k.label] else null
                if (m == null) k else k.copy(code = m.codePointAt(0), label = m, accents = (listOf(m, k.label) + k.accents).distinct())
            } }
        }
        // The user's own symbols row on the #+= page.
        val mine = symbolList(customSymbols)
        if (mode == KeyboardMode.SYMBOL && mine.isNotEmpty())
            rows = listOf(mine.map { KeyDefinition(code = it.codePointAt(0), label = it, keyType = KeyType.CHARACTER) }) + rows
        // Remapped keys: type (and show) what the user chose; the original stays on long-press.
        val map = remap.filterValues { it.isNotBlank() }
        if (map.isNotEmpty()) rows = rows.map { row ->
            row.map { k ->
                val id = k.label.lowercase()
                val to = if (k.keyType == KeyType.CHARACTER) map[id] else null
                if (to == null) k else {
                    val label = if (upper && to.length == 1 && to[0].isLetter()) language.upper(to[0]) else to
                    k.copy(code = label.codePointAt(0), label = label, secondaryLabel = null, remappedFrom = id,
                        accents = (listOf(label, k.label) + k.accents).distinct())
                }
            }
        }

        // Symbol hints (held for that symbol) and your own hint per key, letters pages only.
        if (mode != KeyboardMode.NUMERIC && mode != KeyboardMode.SYMBOL && (symbolHints || customHints.isNotEmpty()))
            rows = applyHints(rows, numberHints, symbolHints && myLetters == null && letterRows(language, false).size == 3, customHints, language.isArabicScript)

        val arranged = spots.arrange(rows, letters = mode != KeyboardMode.NUMERIC && mode != KeyboardMode.SYMBOL, barUsable = barUsable)
        return KeyboardLayout(arranged.rows, mode, language).apply {
            barKeys = arranged.bar
            this.oneHandedMode = oneHandedMode
            this.returnKeyLabel = returnKeyLabel
            this.split = split
        }
    }

    /** Characters (emoji included) of the user's symbols row, at most 10. */
    fun symbolList(s: String): List<String> {
        val out = ArrayList<String>()
        val it = java.text.BreakIterator.getCharacterInstance()
        it.setText(s)
        var start = it.first()
        var end = it.next()
        while (end != java.text.BreakIterator.DONE && out.size < 10) {
            val g = s.substring(start, end)
            if (g.isNotBlank()) out += g
            start = end; end = it.next()
        }
        return out
    }

    private data class BottomRowSpec(
        val period: Boolean,
        val emoji: Boolean,
        val dictation: Boolean,
        val split: Boolean,
        val globe: Boolean = false,
        val comma: Boolean = false,
        val web: Int = FIELD_TEXT,
        /** Arabic script: the comma key types "،". */
        val arabic: Boolean = false,
        /** Persian letters page: a half-space key between space and return. */
        val zwnj: Boolean = false,
        /** Arabic letters page: the vowel marks key between space and return. */
        val marks: Boolean = false,
        /** Full stops of the script ("।", "።"), held on the period key. */
        val stops: List<String> = emptyList()
    )

    const val FIELD_TEXT = 0
    const val FIELD_URL = 1
    const val FIELD_EMAIL = 2
    /** What "." offers when held in link and email fields (like iOS's .com key). */
    /** Hold the period key next to the space bar (1.7.0). */
    val PERIOD_PUNCT = listOf(".", ",", "?", "!", "'", "\"", ":", ";", "…")
    val WEB_ENDINGS = listOf(".", ".com", ".org", ".net", ".edu", ".io", ".co")
    /** Symbol hints for the three letter rows (Gboard style). */
    private val SYMBOL_HINT_ROWS = listOf("%^~|[]<>{}", "@#&*-+=()", "_$\"';:!?")

    /** Arabic script has its own question mark and semicolon (#29). */
    private val ARABIC_HINTS = mapOf("?" to "؟", ";" to "؛")

    private fun applyHints(rows: List<List<KeyDefinition>>, numberHints: Boolean, symbolHints: Boolean, custom: Map<String, String>, arabic: Boolean): List<List<KeyDefinition>> {
        // Letter rows: everything but the bottom row and a top row of digits.
        val first = if (rows.firstOrNull()?.all { it.keyType == KeyType.CHARACTER && it.label.length == 1 && it.label[0].isDigit() } == true) 1 else 0
        return rows.mapIndexed { ri, row ->
            if (ri < first || ri == rows.lastIndex) row else {
                var li = 0
                val letterRow = ri - first
                row.map { k ->
                    if (k.keyType != KeyType.CHARACTER) k else {
                        val i = li++
                        val id = k.remappedFrom ?: k.label.lowercase()
                        val sym = if (symbolHints && !(letterRow == 0 && numberHints)) SYMBOL_HINT_ROWS.getOrNull(letterRow)?.getOrNull(i)?.toString()?.let { if (arabic) ARABIC_HINTS[it] ?: it else it } else null
                        val hint = custom[id]?.takeIf { it.isNotBlank() } ?: sym
                        if (hint == null || hint == k.secondaryLabel) k else {
                            val base = k.accents.filter { it != k.secondaryLabel }.ifEmpty { listOf(k.label) }
                            k.copy(secondaryLabel = hint, accents = listOf(hint) + base.filter { it != hint })
                        }
                    }
                }
            }
        }
    }

    private fun customKey(k: CustomLayouts.Key, language: LanguageLayout, upper: Boolean): KeyDefinition {
        val label = if (upper && k.label.length == 1 && k.label[0].isLetter()) language.upper(k.label[0]) else k.label
        val accents = when {
            k.popups.isNotEmpty() -> (listOf(label) + k.popups.map { if (upper && it.length == 1) accentVariant(it, true) else it }).distinct()
            k.label.length == 1 -> accentsFor(language, k.label[0], upper).ifEmpty { ACCENTS_MAP[k.label[0]] ?: emptyList() }
            else -> emptyList()
        }
        return KeyDefinition(code = label.codePointAt(0), label = label, keyType = KeyType.CHARACTER, weight = 1.0f, accents = accents)
    }

    /** Custom Layouts › Letters: your rows, with shift and delete on the last one. */
    private fun customAlphaRows(language: LanguageLayout, rows: List<List<CustomLayouts.Key>>, upper: Boolean, showNumberRow: Boolean, bottom: BottomRowSpec): List<List<KeyDefinition>> {
        val keys = rows.map { r -> r.map { customKey(it, language, upper) } }
        val last = mutableListOf<KeyDefinition>()
        if (language !in NO_SHIFT) last.add(KeyDefinition(code = -1, label = "⇧", keyType = KeyType.SHIFT, weight = 1.4f))
        last.addAll(keys.last())
        last.add(KeyDefinition(code = -5, label = "⌫", keyType = KeyType.DELETE, weight = 1.4f))
        val row4 = bottomRow(KeyDefinition(code = -2, label = "123", keyType = KeyType.SWITCH_NUMERIC, weight = 1.35f), bottom.copy(marks = language == LanguageLayout.ARABIC))
        val numberRow = if (showNumberRow && rows.size <= 3) listOf(charRow("1234567890")) else emptyList()
        return numberRow + keys.dropLast(1) + listOf(last, row4)
    }

    /** Custom Layouts › 123 / #+=: your rows, the page switch and delete on the last one. */
    private fun customPageRows(rows: List<List<CustomLayouts.Key>>, switchKey: KeyDefinition, bottom: BottomRowSpec): List<List<KeyDefinition>> {
        val keys = rows.map { r -> r.map { customKey(it, LanguageLayout.QWERTY, false) } }
        val last = listOf(switchKey) + keys.last() + KeyDefinition(code = -5, label = "⌫", keyType = KeyType.DELETE, weight = 1.4f)
        val row4 = bottomRow(KeyDefinition(code = -1, label = "ABC", keyType = KeyType.SWITCH_ALPHA, weight = 1.35f), bottom.copy(comma = false, web = FIELD_TEXT))
        return keys.dropLast(1) + listOf(last, row4)
    }

    /**
     * iOS 26 bottom row: [123] [emoji]? [space] [return]. The emoji key only sits in the
     * row when the globe takes the bottom-left slot under the keys (several keyboards
     * added); split keyboards get a space bar on each half.
     */
    private fun bottomRow(switchKey: KeyDefinition, spec: BottomRowSpec): List<KeyDefinition> {
        val row = mutableListOf(switchKey.copy(slotId = ButtonSpots.SWITCH))
        if (spec.globe) row.add(KeyDefinition(code = -6, label = "🌐", keyType = KeyType.GLOBE, weight = 1.2f, slotId = ButtonSpots.GLOBE))
        if (spec.emoji) row.add(KeyDefinition(code = -7, label = "🙂", keyType = KeyType.EMOJI, weight = 1.2f, slotId = ButtonSpots.EMOJI))
        if (spec.dictation) row.add(KeyDefinition(code = -11, label = "🎙", keyType = KeyType.DICTATION, weight = 1.2f, slotId = ButtonSpots.MIC))
        if (spec.comma && spec.web == FIELD_TEXT) row.add(
            if (spec.arabic) KeyDefinition(code = '،'.code, label = "،", keyType = KeyType.CHARACTER, weight = 1.0f, accents = listOf("،", ",", "؛"), slotId = ButtonSpots.COMMA)
            else KeyDefinition(code = 44, label = ",", keyType = KeyType.CHARACTER, weight = 1.0f, slotId = ButtonSpots.COMMA))
        row.add(KeyDefinition(code = 32, label = "space", keyType = KeyType.SPACE, weight = if (spec.web != FIELD_TEXT) 3.6f else 5.0f, slotId = ButtonSpots.SPACE))
        if (spec.split) row.add(KeyDefinition(code = 32, label = "space", keyType = KeyType.SPACE, weight = 3.0f, slotId = ButtonSpots.SPACE))
        // Link fields get "/" and ".", email fields "@" and "." next to the space bar (iOS).
        if (spec.web == FIELD_URL) row.add(KeyDefinition(code = '/'.code, label = "/", keyType = KeyType.CHARACTER, weight = 1.0f, accents = listOf("/", "\\", ":")))
        if (spec.web == FIELD_EMAIL) row.add(KeyDefinition(code = '@'.code, label = "@", keyType = KeyType.CHARACTER, weight = 1.0f))
        // Hold . and slide for punctuation (link and email fields swap in .com, .org… below).
        if (spec.period || spec.web != FIELD_TEXT) row.add(KeyDefinition(code = 46, label = ".", keyType = KeyType.CHARACTER, weight = 1.0f,
            accents = if (spec.arabic) listOf(".", "…") else spec.stops + PERIOD_PUNCT, slotId = ButtonSpots.PERIOD))
        if (spec.zwnj && spec.web == FIELD_TEXT) row.add(KeyDefinition(code = 0x200C, label = ZWNJ, keyType = KeyType.CHARACTER, weight = 0.9f, slotId = ButtonSpots.ZWNJ))
        if (spec.marks && spec.web == FIELD_TEXT) row.add(KeyDefinition(code = ARABIC_MARK[0].code, label = ARABIC_MARK, keyType = KeyType.CHARACTER, weight = 1.0f,
            accents = ARABIC_MARKS, slotId = ButtonSpots.MARKS))
        row.add(KeyDefinition(code = -4, label = "↵", keyType = KeyType.RETURN, weight = 2.45f, slotId = ButtonSpots.RETURN))
        return row
    }

    /**
     * Letter rows for a language (top to bottom; the last one gets shift / delete).
     * Scripts without capitals give Shift a second set of letters instead (Thai, Hindi
     * InScript, Korean double consonants), like their iOS / standard layouts.
     */
    private fun letterRows(language: LanguageLayout, shifted: Boolean): List<String> = when (language) {
        LanguageLayout.QWERTY, LanguageLayout.CHINESE_PINYIN, LanguageLayout.JAPANESE,
        LanguageLayout.ITALIAN, LanguageLayout.PORTUGUESE, LanguageLayout.DUTCH, LanguageLayout.POLISH,
        LanguageLayout.INDONESIAN, LanguageLayout.VIETNAMESE -> listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        LanguageLayout.QWERTZ -> listOf("qwertzuiopü", "asdfghjklöä", "yxcvbnm")
        LanguageLayout.AZERTY -> listOf("azertyuiop", "qsdfghjklm", "wxcvbn")
        LanguageLayout.SPANISH -> listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm")
        LanguageLayout.SWEDISH -> listOf("qwertyuiopå", "asdfghjklöä", "zxcvbnm")
        LanguageLayout.NORWEGIAN -> listOf("qwertyuiopå", "asdfghjkløæ", "zxcvbnm")
        LanguageLayout.DANISH -> listOf("qwertyuiopå", "asdfghjklæø", "zxcvbnm")
        LanguageLayout.TURKISH -> listOf("qwertyuıopğü", "asdfghjklşi", "zxcvbnmöç")
        LanguageLayout.CYRILLIC -> listOf("йцукенгшщзхъ", "фывапролджэ", "ячсмитьбю")
        LanguageLayout.UKRAINIAN -> listOf("йцукенгшщзхї", "фівапролджє", "ячсмитьбю")
        // Arabic (standard layout, all 28 letters + hamza forms; no capitals, so no shift).
        LanguageLayout.ARABIC -> listOf("ضصثقفغعهخحجد", "شسيبلاتنمكط", "ذئءؤرىةوزظ")
        // Persian (standard layout, like iOS): Persian ی (U+06CC) and ک (U+06A9), not Arabic ي / ك.
        LanguageLayout.PERSIAN -> listOf("ضصثقفغعهخحجچ", "شسیبلاتنمکگ", "ظطژزرذدپو")
        // Hindi InScript: Shift gives aspirated consonants and full vowels.
        LanguageLayout.HINDI -> if (!shifted) listOf("ौैाीूबहगदजड", "ोे्िुपरकतचट", "ंमनवलसय")
            else listOf("औऐआईऊभङघधझढ", "ओएअइउफऱखथछठ", "ँणञळशषः")
        // Korean 2-beolsik: Shift gives the double consonants and ㅒ ㅖ.
        LanguageLayout.KOREAN -> if (!shifted) listOf("ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ")
            else listOf("ㅃㅉㄸㄲㅆㅛㅕㅑㅒㅖ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ")
        // Thai Kedmanee: four letter rows (like iOS), Shift for the rest.
        LanguageLayout.THAI -> if (!shifted) listOf("ๅภถุึคตจขช", "ๆไำพะัีรนยบล", "ฟหกดเ้่าสวง", "ผปแอิืทมใฝ")
            else listOf("๑๒๓๔ู๕๖๗๘๙", "๐ฎฑธํ๊ณฯญฐ", "ฤฆฏโฌ็๋ษศซ", "ฉฮฺ์ฒฬฦ")
        // 1.7.0: keyboards imported from HeliBoard.
        else -> ImportedLayouts.specs.getValue(language).let { if (shifted) it.shifted ?: it.rows else it.rows }
    }

    /** The standard letter rows of a keyboard (Layout Editor starts from these). */
    fun baseLetterRows(language: LanguageLayout): List<String> = letterRows(language, shifted = false)

    /** The letters behind Shift ([baseLetterRows] without it). */
    fun shiftedLetterRows(language: LanguageLayout): List<String> = letterRows(language, shifted = true)

    /** Layout Editor works on keyboards without a second Shift layer. */
    fun isEditable(language: LanguageLayout) = language !in SHIFT_LAYER

    /** Same letters as the standard rows (each exactly once), same number of rows, 1–12 keys a row. */
    fun isValidArrangement(language: LanguageLayout, rows: List<String>): Boolean =
        isValidArrangement(rows, letterRows(language, shifted = false)) || language == LanguageLayout.KAZAKH && isValidArrangement(rows, KAZAKH_COMPACT)

    /** Kazakh without its own top row: ә і ң ғ ү ұ қ ө һ on hold, keys as tall as in Russian. */
    val KAZAKH_COMPACT = listOf("йцукенгшщзх", "фывапролджэ", "ячсмитьбю")

    private fun isValidArrangement(rows: List<String>, base: List<String>): Boolean {
        if (rows.size != base.size || rows.any { it.isEmpty() || it.length > 12 }) return false
        return rows.joinToString("").toList().sorted() == base.joinToString("").toList().sorted()
    }

    /** Scripts with a real second Shift layer (labels come from [letterRows], not upper-casing). */
    private val SHIFT_LAYER = setOf(LanguageLayout.HINDI, LanguageLayout.KOREAN, LanguageLayout.THAI) +
        ImportedLayouts.specs.filterValues { it.shifted != null }.keys
    /** No capitals and nothing for Shift to do. */
    private val NO_SHIFT = setOf(LanguageLayout.ARABIC, LanguageLayout.PERSIAN) +
        ImportedLayouts.specs.filterValues { !it.cased && it.shifted == null }.keys

    private fun createAlphaRows(
        language: LanguageLayout,
        uppercase: Boolean,
        showNumberRow: Boolean,
        bottom: BottomRowSpec,
        numberHints: Boolean = false,
        customRows: List<String>? = null
    ): List<List<KeyDefinition>> {
        val layer = language in SHIFT_LAYER
        val rowsChars = customRows?.takeIf { !layer && isValidArrangement(language, it) } ?: letterRows(language, shifted = uppercase && layer)
        fun keyFor(c: Char): KeyDefinition {
            val charStr = if (uppercase && !layer) language.upper(c) else c.toString()
            return KeyDefinition(code = charStr[0].code, label = charStr, keyType = KeyType.CHARACTER, weight = 1.0f,
                accents = accentsFor(language, c, uppercase && !layer))
        }

        var letterRowsKeys = rowsChars.dropLast(1).map { r -> r.map { keyFor(it) } }
        // Long-press numbers: the top letter row's keys offer 1…0 first (with or without the number row).
        if (numberHints && rowsChars.size == 3) letterRowsKeys = letterRowsKeys.mapIndexed { ri, row ->
            if (ri != 0) row else row.mapIndexed { i, k ->
                if (i >= 10) k else k.copy(accents = listOf("1234567890"[i].toString()) + k.accents.ifEmpty { listOf(k.label) }, secondaryLabel = "1234567890"[i].toString())
            }
        }
        val lastRow = mutableListOf<KeyDefinition>()
        if (language !in NO_SHIFT) lastRow.add(KeyDefinition(code = -1, label = "⇧", keyType = KeyType.SHIFT, weight = 1.4f))
        for (c in rowsChars.last()) lastRow.add(keyFor(c))
        // AZERTY (6 letters on the bottom row): iOS French adds an apostrophe key there, so the
        // letters keep the same size as the rows above instead of stretching.
        if (rowsChars.size == 3 && rowsChars.last().length == 6 && rowsChars.none { '\'' in it } && language !in NO_SHIFT)
            lastRow.add(KeyDefinition(code = '\''.code, label = "'", keyType = KeyType.CHARACTER, weight = 1.0f, accents = listOf("'", "’", "‘")))
        lastRow.add(KeyDefinition(code = -5, label = "⌫", keyType = KeyType.DELETE, weight = 1.4f))

        val row4Keys = bottomRow(KeyDefinition(code = -2, label = "123", keyType = KeyType.SWITCH_NUMERIC, weight = 1.35f),
            bottom.copy(zwnj = language == LanguageLayout.PERSIAN, marks = language == LanguageLayout.ARABIC))

        // Thai already has four letter rows: no extra number row.
        return if (showNumberRow && rowsChars.size == 3) {
            val numberRow = "1234567890".map { c ->
                val accents = ACCENTS_MAP[c] ?: emptyList()
                KeyDefinition(code = c.code, label = c.toString(), keyType = KeyType.CHARACTER, weight = 1.0f, accents = accents)
            }
            listOf(numberRow) + letterRowsKeys + listOf(lastRow, row4Keys)
        } else {
            letterRowsKeys + listOf(lastRow, row4Keys)
        }
    }

    /**
     * Arabic script punctuation (issue #10): the Arabic comma, question mark and semicolon are
     * right-to-left characters, so they land on the correct side of the text; the Latin ones
     * stay on long-press.
     */
    private val ARABIC_PUNCT_ACCENTS = mapOf(
        "؟" to listOf("؟", "?", "¿"),
        "،" to listOf("،", ",", "؛"),
        "." to listOf(".", "…"),
        ";" to listOf(";", "؛"),
        "%" to listOf("%", "٪"),
        "\"" to listOf("\"", "«", "»", "“", "”"),
    )

    /** The 123 and #+= pages of the Japanese and Chinese keyboards, by the key they stand on. */
    private val JAPANESE_MARKS = mapOf("." to "。", "," to "、", "?" to "？", "!" to "！", "'" to "・", ":" to "：", ";" to "@",
        "(" to "（", ")" to "）", "$" to "「", "£" to ";", "&" to "」", "@" to "¥", "\"" to "&", "¥" to "'", "~" to "〜", "•" to "…")
    private val CHINESE_MARKS = mapOf("." to "。", "," to "，", "?" to "？", "!" to "！", "'" to "、", ":" to "：", ";" to "；",
        "(" to "（", ")" to "）", "$" to "¥", "£" to "$", "&" to "@", "@" to "“", "\"" to "”", "¥" to "'", "[" to "【", "]" to "】",
        "<" to "《", ">" to "》", "~" to "～", "•" to "…", "€" to "&")

    /** Middle keys of row 3 on the 123 / #+= pages. */
    private fun row3Middle(language: LanguageLayout): List<KeyDefinition> {
        val chars = if (language.isArabicScript) listOf(".", "،", "؟", "!", "'") else listOf(".", ",", "?", "!", "'")
        return chars.map { s ->
            val accents = (if (language.isArabicScript) ARABIC_PUNCT_ACCENTS[s] else null) ?: ACCENTS_MAP[s[0]] ?: emptyList()
            KeyDefinition(code = s.codePointAt(0), label = s, keyType = KeyType.CHARACTER, weight = 1.0f, accents = accents)
        }
    }

    private const val PERSIAN_DIGITS = "۱۲۳۴۵۶۷۸۹۰"

    private fun createNumericRows(bottom: BottomRowSpec, language: LanguageLayout = LanguageLayout.QWERTY, persianDigits: Boolean = true, pound: Boolean = false): List<List<KeyDefinition>> {
        val row1 = if (language == LanguageLayout.PERSIAN) "1234567890".mapIndexed { i, latin ->
            // Persian digits with the Latin one on long-press (or the other way round, Settings).
            val fa = PERSIAN_DIGITS[i]
            val (main, alt) = if (persianDigits) fa to latin else latin to fa
            KeyDefinition(code = main.code, label = main.toString(), keyType = KeyType.CHARACTER, weight = 1.0f,
                accents = listOf(main.toString(), alt.toString()) + (ACCENTS_MAP[latin] ?: emptyList()))
        } else "1234567890".map { c ->
            val accents = ACCENTS_MAP[c] ?: emptyList()
            KeyDefinition(code = c.code, label = c.toString(), keyType = KeyType.CHARACTER, weight = 1.0f, accents = accents)
        }

        val row2Chars = listOf("-", "/", ":", ";", "(", ")", if (pound) "£" else "$", "&", "@", "\"")
        val row2 = row2Chars.map { s ->
            val accents = if (s == "£") POUND_ACCENTS
                else (if (language.isArabicScript) ARABIC_PUNCT_ACCENTS[s] else null) ?: ACCENTS_MAP[s[0]] ?: emptyList()
            KeyDefinition(code = s[0].code, label = s, keyType = KeyType.CHARACTER, weight = 1.0f, accents = accents)
        }

        val row3Keys = mutableListOf<KeyDefinition>()
        row3Keys.add(KeyDefinition(code = -3, label = "#+=", keyType = KeyType.SWITCH_SYMBOL, weight = 1.4f))
        row3Keys.addAll(row3Middle(language))
        row3Keys.add(KeyDefinition(code = -5, label = "⌫", keyType = KeyType.DELETE, weight = 1.4f))

        val row4Keys = bottomRow(KeyDefinition(code = -1, label = "ABC", keyType = KeyType.SWITCH_ALPHA, weight = 1.35f), bottom.copy(comma = false, web = FIELD_TEXT))

        return listOf(row1, row2, row3Keys, row4Keys)
    }

    /** English (UK): holding £ offers the other currencies, $ first. */
    private val POUND_ACCENTS = listOf("$", "€", "¥", "₩", "₽", "¢")

    private fun createSymbolRows(bottom: BottomRowSpec, language: LanguageLayout = LanguageLayout.QWERTY, pound: Boolean = false): List<List<KeyDefinition>> {
        val row1Chars = listOf("[", "]", "{", "}", "#", "%", "^", "*", "+", "=")
        val row1 = row1Chars.map { s ->
            val accents = (if (language.isArabicScript) ARABIC_PUNCT_ACCENTS[s] else null) ?: emptyList()
            KeyDefinition(code = s[0].code, label = s, keyType = KeyType.CHARACTER, weight = 1.0f, accents = accents)
        }

        // Arabic script: percent, decimal and thousands separators in place of € £ ¥.
        val row2Chars = if (language.isArabicScript) listOf("_", "\\", "|", "~", "<", ">", "٪", "٫", "٬", "•")
            else if (pound) listOf("_", "\\", "|", "~", "<", ">", "€", "$", "¥", "•")
            else listOf("_", "\\", "|", "~", "<", ">", "€", "£", "¥", "•")
        val row2 = row2Chars.map { s ->
            KeyDefinition(code = s[0].code, label = s, keyType = KeyType.CHARACTER, weight = 1.0f)
        }

        val row3Keys = mutableListOf<KeyDefinition>()
        row3Keys.add(KeyDefinition(code = -2, label = "123", keyType = KeyType.SWITCH_NUMERIC, weight = 1.4f))
        row3Keys.addAll(row3Middle(language))
        row3Keys.add(KeyDefinition(code = -5, label = "⌫", keyType = KeyType.DELETE, weight = 1.4f))

        val row4Keys = bottomRow(KeyDefinition(code = -1, label = "ABC", keyType = KeyType.SWITCH_ALPHA, weight = 1.35f), bottom.copy(comma = false, web = FIELD_TEXT))

        return listOf(row1, row2, row3Keys, row4Keys)
    }

    private fun charRow(chars: String, accents: Boolean = true): List<KeyDefinition> {
        val out = ArrayList<KeyDefinition>()
        val it = java.text.BreakIterator.getCharacterInstance().apply { setText(chars) }
        var start = it.first()
        var end = it.next()
        while (end != java.text.BreakIterator.DONE) {
            val c = chars.substring(start, end)
            if (c != " ") out += KeyDefinition(code = c.codePointAt(0), label = c, keyType = KeyType.CHARACTER, weight = 1.0f,
                accents = if (accents) ACCENTS_MAP[c[0]] ?: emptyList() else emptyList())
            start = end; end = it.next()
        }
        return out
    }

    /** Optional Gboard-style ?123 page (Settings › Layout): 1–0 / @#₹_&-+()/ / =\< *"':;!? ⌫. */
    // Like Gboard, its pages always keep "," and "." next to the space bar: they have no other
    // period key, so the Period Key setting (letters page) must not take it away here.
    private fun createGboardNumericRows(bottom: BottomRowSpec, language: LanguageLayout = LanguageLayout.QWERTY): List<List<KeyDefinition>> {
        val marks = if (language.isArabicScript) charRow("*\"':؛!؟").map { k -> ARABIC_PUNCT_ACCENTS[k.label]?.let { k.copy(accents = it) } ?: k }
            else charRow("*\"':;!?")
        val row3 = listOf(KeyDefinition(code = -3, label = "=\\<", keyType = KeyType.SWITCH_SYMBOL, weight = 1.4f)) +
            marks + KeyDefinition(code = -5, label = "⌫", keyType = KeyType.DELETE, weight = 1.4f)
        val row4 = bottomRow(KeyDefinition(code = -1, label = "ABC", keyType = KeyType.SWITCH_ALPHA, weight = 1.35f), bottom.copy(comma = true, period = true, web = FIELD_TEXT))
        return listOf(charRow("1234567890"), charRow("@#₹_&-+()/"), row3, row4)
    }

    /** Gboard-style second page: ~`|•√π÷×§Δ / €¥$¢^°={}\\ / ?123 %©®™✓[] ⌫. */
    private fun createGboardSymbolRows(bottom: BottomRowSpec, language: LanguageLayout = LanguageLayout.QWERTY): List<List<KeyDefinition>> {
        val row3 = listOf(KeyDefinition(code = -2, label = "?123", keyType = KeyType.SWITCH_NUMERIC, weight = 1.4f)) +
            charRow(if (language.isArabicScript) "%٪©®™[]" else "%©®™✓[]", accents = false) + KeyDefinition(code = -5, label = "⌫", keyType = KeyType.DELETE, weight = 1.4f)
        val row4 = bottomRow(KeyDefinition(code = -1, label = "ABC", keyType = KeyType.SWITCH_ALPHA, weight = 1.35f), bottom.copy(comma = true, period = true, web = FIELD_TEXT))
        return listOf(charRow("~`|•√π÷×§Δ", accents = false), charRow("€¥\$¢^°={}\\", accents = false), row3, row4)
    }
}
