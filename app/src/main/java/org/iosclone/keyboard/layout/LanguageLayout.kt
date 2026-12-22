package org.iosclone.keyboard.layout

enum class LanguageLayout(val displayName: String, val localeCode: String) {
    QWERTY("English (US)", "en_US"),
    SPANISH("Spanish (Español)", "es_ES"),
    AZERTY("French (Français) – AZERTY", "fr_FR"),
    QWERTZ("German (Deutsch) – QWERTZ", "de_DE"),
    CYRILLIC("Russian (Русский)", "ru_RU"),
    ARABIC("Arabic (العربية)", "ar"),
    HINDI("Hindi (हिन्दी)", "hi_IN"),
    CHINESE_PINYIN("Chinese (Pinyin)", "zh_CN"),
    JAPANESE("Japanese (Romaji)", "ja_JP"),
    KOREAN("Korean (한국어)", "ko_KR"),
    THAI("Thai (ไทย)", "th_TH"),
    ITALIAN("Italian (Italiano)", "it_IT"),
    PORTUGUESE("Portuguese (Português)", "pt_BR"),
    DUTCH("Dutch (Nederlands)", "nl_NL"),
    POLISH("Polish (Polski)", "pl_PL"),
    SWEDISH("Swedish (Svenska)", "sv_SE"),
    NORWEGIAN("Norwegian (Norsk)", "nb_NO"),
    DANISH("Danish (Dansk)", "da_DK"),
    TURKISH("Turkish (Türkçe)", "tr_TR"),
    INDONESIAN("Indonesian (Bahasa Indonesia)", "id_ID"),
    UKRAINIAN("Ukrainian (Українська)", "uk_UA"),
    VIETNAMESE("Vietnamese (Tiếng Việt)", "vi_VN"),
    PERSIAN("Persian (فارسی)", "fa_IR"),
    // IMPORTED-BEGIN: 1.7.0 keyboards from HeliBoard, written by tools/import_heliboard.py
    AFRIKAANS("Afrikaans", "af_ZA"),
    BULGARIAN("Bulgarian (Български)", "bg_BG"),
    BENGALI("Bengali (বাংলা)", "bn_BD"),
    CATALAN("Catalan (Català)", "ca_ES"),
    CZECH("Czech (Čeština)", "cs_CZ"),
    GREEK("Greek (Ελληνικά)", "el_GR"),
    ESPERANTO("Esperanto", "eo"),
    ESTONIAN("Estonian (Eesti)", "et_EE"),
    BASQUE("Basque (Euskara)", "eu_ES"),
    FINNISH("Finnish (Suomi)", "fi_FI"),
    GALICIAN("Galician (Galego)", "gl_ES"),
    HEBREW("Hebrew (עברית)", "he_IL"),
    CROATIAN("Croatian (Hrvatski)", "hr_HR"),
    HUNGARIAN("Hungarian (Magyar)", "hu_HU"),
    ARMENIAN("Armenian (Հայերեն)", "hy_AM"),
    ICELANDIC("Icelandic (Íslenska)", "is_IS"),
    GEORGIAN("Georgian (ქართული)", "ka_GE"),
    KAZAKH("Kazakh (Қазақ)", "kk_KZ"),
    LITHUANIAN("Lithuanian (Lietuvių)", "lt_LT"),
    LATVIAN("Latvian (Latviešu)", "lv_LV"),
    MACEDONIAN("Macedonian (Македонски)", "mk_MK"),
    MALAYALAM("Malayalam (മലയാളം)", "ml_IN"),
    MALAY("Malay (Bahasa Melayu)", "ms_MY"),
    ROMANIAN("Romanian (Română)", "ro_RO"),
    SINHALA("Sinhala (සිංහල)", "si_LK"),
    SLOVAK("Slovak (Slovenčina)", "sk_SK"),
    SLOVENIAN("Slovenian (Slovenščina)", "sl_SI"),
    SERBIAN("Serbian (Srpski)", "sr_Latn_RS"),
    TAMIL("Tamil (தமிழ்)", "ta_IN"),
    TELUGU("Telugu (తెలుగు)", "te_IN"),
    TAGALOG("Tagalog", "tl_PH"),
    URDU("Urdu (اردو)", "ur_PK"),
    // IMPORTED-END
    ;

    /**
     * The keyboard's name in the app language ("Français", "Anglais (English)", "日本語 (Romaji)"…);
     * with the app in English, [displayName] as before.
     */
    val localName: String get() {
        val app = org.iosclone.keyboard.i18n.I18n.current
        if (app == "en") return displayName
        val appLocale = java.util.Locale.forLanguageTag(if (app == "nb") "no" else app)
        val loc = java.util.Locale.forLanguageTag(localeCode.replace('_', '-'))
        fun cap(x: String, l: java.util.Locale) = x.replaceFirstChar { if (it.isLowerCase()) it.titlecase(l) else it.toString() }
        val name = cap(loc.getDisplayLanguage(appLocale), appLocale)
        val native = cap(loc.getDisplayLanguage(loc), loc)
        return when (this) {
            CHINESE_PINYIN -> "$name (Pinyin)"
            JAPANESE -> "$name (Romaji)"
            // Say the layout too: people look for "AZERTY" / "QWERTZ".
            AZERTY -> (if (name.equals(native, true)) name else "$name ($native)") + " – AZERTY"
            QWERTZ -> (if (name.equals(native, true)) name else "$name ($native)") + " – QWERTZ"
            else -> if (name.equals(native, true)) name else "$name ($native)"
        }
    }

    /** [localName] without the layout ("German (Deutsch)"), for cards and lists where the layout doesn't matter. */
    val shortName: String get() = localName.substringBefore(" – ")

    /** Latin-alphabet languages typed on a QWERTY-style keyboard (multilingual typing mixes these). */
    // Vietnamese is typed on QWERTY but Telex changes the letters, so it never mixes with others.
    val isLatin: Boolean get() = ImportedLayouts.specs[this]?.latin ?: (this !in setOf(CYRILLIC, UKRAINIAN, ARABIC, PERSIAN, HINDI, CHINESE_PINYIN, JAPANESE, KOREAN, THAI, VIETNAMESE))

    /** Cyrillic keyboards; their languages mix like the Latin ones do. */
    val isCyrillic: Boolean get() = this == CYRILLIC || this == UKRAINIAN || this == KAZAKH || this == BULGARIAN || this == MACEDONIAN

    /** Words are built in the text field before they are committed (an input method engine). */
    val composes: Boolean get() = this == KOREAN || this == JAPANESE || this == CHINESE_PINYIN || this == VIETNAMESE

    /** Written in Arabic script: Arabic punctuation (؟ ، ؛) and right-to-left text. */
    val isArabicScript: Boolean get() = this == ARABIC || this == PERSIAN || this == URDU

    /** No capital letters (Shift is never turned on by itself). */
    val caseless: Boolean get() = ImportedLayouts.specs[this]?.let { !it.cased }
        ?: (this in setOf(KOREAN, THAI, HINDI, ARABIC, PERSIAN, CHINESE_PINYIN, JAPANESE))

    /** Upper-case a key label the way this language does (Turkish i → İ, ı → I). */
    fun upper(c: Char): String = if (this == TURKISH) c.toString().uppercase(java.util.Locale("tr")) else c.uppercase()

    /** A word with its first letter as a capital, the way this language writes it (Georgian has no capitals). */
    fun capital(w: String): String = w.replaceFirstChar {
        when {
            it == 'ß' -> "ẞ"
            it in '\u10D0'..'\u10FF' -> it.toString()
            else -> upper(it)
        }
    }

    /** A whole word in capitals (Caps Lock); Georgian stays as it is. */
    fun capitals(w: String): String = when {
        w.firstOrNull()?.let { it in '\u10D0'..'\u10FF' } == true -> w
        this == TURKISH -> w.uppercase(java.util.Locale("tr"))
        else -> w.uppercase()
    }

    companion object {
        fun fromLocale(code: String): LanguageLayout = fromLocaleOrNull(code) ?: QWERTY

        /** Exact locale match first ("de_DE"), then language-only ("de", "en_GB"); null without a keyboard for it. */
        fun fromLocaleOrNull(raw: String): LanguageLayout? {
            val code = raw.trim().replace('-', '_')
            // Old and alternative codes Android still uses.
            val language = when (val l = code.substringBefore('_').lowercase()) {
                "" -> return null
                "no", "nn" -> "nb"
                "in" -> "id"
                "iw" -> "he"
                "fil" -> "tl"
                else -> l
            }
            return entries.firstOrNull { it.localeCode.equals(code, ignoreCase = true) }
                ?: entries.firstOrNull {
                    it.localeCode.substringBefore('_').substringBefore('-').equals(language, ignoreCase = true)
                }
        }
    }
}
