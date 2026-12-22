package org.iosclone.keyboard.ui

import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import org.iosclone.keyboard.R
import org.iosclone.keyboard.dictionary.UserDictionaryDb
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.spell.IOSSpellCheckerService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/** Issue #15: every word is checked in a language that uses its alphabet (tests from Esensats' PR #21). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SpellLanguagesTest {
    @Before fun patience() { IOSSpellCheckerService.loadWaitMs = 90_000 }

    private fun service(vararg keyboards: LanguageLayout) = Robolectric.setupService(IOSSpellCheckerService::class.java).also {
        KeyboardPreferences(it).apply { enabledLanguages = keyboards.toList(); activeLanguage = keyboards.first() }
    }

    private fun session(svc: IOSSpellCheckerService, locale: String): android.service.textservice.SpellCheckerService.Session {
        val s = svc.createSession()
        // What the system does when an app asks for [locale].
        Class.forName("android.service.textservice.SpellCheckerService\$InternalISpellCheckerSession").getConstructor(
            String::class.java, Class.forName("com.android.internal.textservice.ISpellCheckerSessionListener"),
            android.os.Bundle::class.java, android.service.textservice.SpellCheckerService.Session::class.java, Int::class.javaPrimitiveType
        ).newInstance(locale, null, null, s, 0)
        s.onCreate()
        return s
    }

    private fun typo(i: SuggestionsInfo) = i.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO != 0
    private fun fixes(i: SuggestionsInfo) = (0 until i.suggestionsCount).map { i.getSuggestionAt(it) }

    @Test fun russianInAnEnglishApp() {
        val s = session(service(LanguageLayout.CYRILLIC, LanguageLayout.QWERTY), "en_US")
        fun check(w: String) = s.onGetSuggestions(TextInfo(w), 3)
        for (w in "меня до сих пор красные под русским текстом слова на языке hello mail".split(' ')) assertTrue(w, !typo(check(w)))
        assertTrue("привет" in fixes(check("превет")))
        assertEquals("receive", fixes(check("recieve")).first())
        val sentence = s.onGetSentenceSuggestionsMultiple(arrayOf(TextInfo("Я пишу превет слова and teh mail")), 3)[0]
        assertEquals(2, (0 until sentence.suggestionsCount).count { typo(sentence.getSuggestionsInfoAt(it)) })
        // Half Russian, half Latin letters: left alone.
        assertTrue(!typo(check("приvет")))
    }

    @Test fun wordsLearnedInRussianAreFine() {
        val svc = service(LanguageLayout.CYRILLIC)
        repeat(6) { UserDictionaryDb.getInstance(svc).insertOrIncrementWord("андерлайнчик", LanguageLayout.CYRILLIC.name) }
        val s = session(svc, "ru_RU")
        assertTrue(!typo(s.onGetSuggestions(TextInfo("андерлайнчик"), 3)))
        assertTrue(typo(s.onGetSuggestions(TextInfo("андерлайнчих"), 3)))
    }

    @Test fun twoLanguagesWithOneAlphabet() {
        val s = session(service(LanguageLayout.QWERTY, LanguageLayout.SPANISH, LanguageLayout.CYRILLIC, LanguageLayout.UKRAINIAN), "en_US")
        for (w in "hello gracias mañana привет дякую сьогодні".split(' ')) assertTrue(w, !typo(s.onGetSuggestions(TextInfo(w), 3)))
        assertTrue(typo(s.onGetSuggestions(TextInfo("mañanha"), 3)))
    }

    @Test fun arabicMarksAreNotMistakes() {
        val s = session(service(LanguageLayout.ARABIC), "ar_EG")
        for (w in listOf("السلام", "السَّلامُ", "كتاب", "كِتَابٌ")) assertTrue(w, !typo(s.onGetSuggestions(TextInfo(w), 3)))
        val sentence = s.onGetSentenceSuggestionsMultiple(arrayOf(TextInfo("السَّلامُ عَلَيكم")), 3)[0]
        assertEquals("marks don't cut a word in two", 2, sentence.suggestionsCount)
    }

    @Test fun languagesWithoutAListAreLeftAlone() {
        val svc = service(LanguageLayout.QWERTY)
        for (l in listOf("hi_IN", "th_TH", "zh_CN", "ja_JP", "ko_KR", "te_IN", "ka_GE", "xx_YY")) {
            val s = session(svc, l)
            for (w in listOf("नमस्ते", "สวัสดี", "你好", "こんにちは", "안녕하세요", "తెలుగు", "ქართული", "привет"))
                assertTrue("$l $w", !typo(s.onGetSuggestions(TextInfo(w), 3)))
        }
    }

    @Test fun everyKeyboardIsFoundByItsLocale() {
        for (l in LanguageLayout.entries) for (code in listOf(l.localeCode, l.localeCode.substringBefore('_'), l.localeCode.replace('_', '-')))
            assertEquals(code, l, LanguageLayout.fromLocaleOrNull(code))
        assertEquals(LanguageLayout.NORWEGIAN, LanguageLayout.fromLocaleOrNull("no"))
        assertEquals(LanguageLayout.HEBREW, LanguageLayout.fromLocaleOrNull("iw_IL"))
        assertEquals(LanguageLayout.INDONESIAN, LanguageLayout.fromLocaleOrNull("in"))
        assertNull(LanguageLayout.fromLocaleOrNull("xx_YY")); assertNull(LanguageLayout.fromLocaleOrNull(""))
        assertEquals(LanguageLayout.QWERTY, LanguageLayout.fromLocale("xx"))
    }

    @Test fun spellCheckerPageNamesEachLanguage() {
        val res = service(LanguageLayout.QWERTY).resources
        val p = res.getXml(R.xml.spellchecker); val ns = "http://schemas.android.com/apk/res/android"
        val labels = HashMap<String, String>()
        while (p.next() != XmlPullParser.END_DOCUMENT) if (p.eventType == XmlPullParser.START_TAG && p.name == "subtype")
            labels[p.getAttributeValue(ns, "subtypeLocale")] = res.getString(p.getAttributeResourceValue(ns, "label", 0))
        assertEquals("Russian (Русский)", labels["ru_RU"])
        assertEquals("each has its own name", labels.size, labels.values.toSet().size)
        for (l in labels.keys) assertTrue(l, LanguageLayout.fromLocaleOrNull(l) != null)
    }
}
