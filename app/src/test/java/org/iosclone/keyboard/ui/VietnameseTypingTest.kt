package org.iosclone.keyboard.ui

import android.view.inputmethod.EditorInfo
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.7.0 (#8, #11): Vietnamese Telex and VNI typed through the real keyboard. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class VietnameseTypingTest {
    private fun harness(inputType: Int = EditorInfo.TYPE_CLASS_TEXT, configure: org.iosclone.keyboard.settings.KeyboardPreferences.() -> Unit = {}) =
        TypingHarness(inputType) {
            enabledLanguages = listOf(LanguageLayout.VIETNAMESE); activeLanguage = LanguageLayout.VIETNAMESE
            autoCapitalizationEnabled = false
            configure()
        }.also { it.forceCase = true; it.settle() }

    @Test fun telexWords() {
        val h = harness()
        h.type(" vieetj nam  ")
        assertTrue("got '${h.text}'", h.text.startsWith(" việt nam"))
    }

    @Test fun sentenceWithPunctuation() {
        val h = harness()
        h.type("Xin chaof, tooi laf Nam")
        h.type(" ")
        assertEquals("Xin chào, tôi là Nam ", h.text)
    }

    @Test fun englishWordStaysAsTyped() {
        val h = harness()
        h.type(" pass ")
        assertEquals(" pass ", h.text)
        h.type("test ")
        assertEquals(" pass test ", h.text)
    }

    @Test fun englishPassthroughOff() {
        val h = harness { viEnglishPassthrough = false }
        h.type("pass ")
        assertEquals("pas ", h.text)
    }

    // ---- issue #31

    @Test fun backspaceDeletesLetters_neverBringsTheKeysBack() {
        val h = harness()
        h.type("chaof ")
        assertEquals("chào ", h.text)
        h.type("\b"); assertEquals("chào", h.text)
        h.type("\b"); assertEquals("chà", h.text)
        h.type("o "); assertEquals("chào ", h.text)
    }

    @Test fun backspaceWhileComposing() {
        val h = harness()
        h.type("vieetj")
        assertEquals("việt", h.text)
        h.type("\b"); assertEquals("việ", h.text)
        h.type("c "); assertEquals("việc ", h.text)
    }

    @Test fun wordsFromTheReport() {
        val h = harness()
        for ((keys, want) in listOf("dduowcj" to "được", "vddeef" to "vđề")) {
            h.type("$keys "); assertTrue("$keys: ${h.text}", h.text.endsWith("$want "))
        }
        h.type("chaofg"); assertTrue(h.text, h.text.endsWith(" chàog"))
        h.type("\b "); assertTrue(h.text, h.text.endsWith(" chào "))
    }

    @Test fun aFinishedWordCanStillGetATone() {
        val h = harness(); h.reportSelectionChanges()
        h.type("chao \bf "); assertEquals("chào ", h.text)
        h.field.setText("toi duoc di"); h.field.setSelection(8); h.idle(50)
        h.type("wj"); assertEquals("toi dược di", h.text)
        h.type("z"); assertEquals("toi dươc di", h.text)
        // In the middle of a word letters stay letters.
        h.field.setText("chao"); h.field.setSelection(2); h.idle(50)
        h.type("f"); assertEquals("chfao", h.text)
    }

    @Test fun aSentMessageDoesNotComeBack() {
        val langs = listOf(LanguageLayout.VIETNAMESE to "xin chaof", LanguageLayout.KOREAN to "안녕ㅎㅏㄴ", LanguageLayout.JAPANESE to "konnichiha", LanguageLayout.CHINESE_PINYIN to "nihao")
        for ((lang, keys) in langs) for (restarts in listOf(false, true)) {
            val h = harness { enabledLanguages = listOf(lang); activeLanguage = lang }
            h.reportSelectionChanges()
            h.type(keys.filter { lang != LanguageLayout.KOREAN || it.code in 0x3131..0x3163 }); h.idle(50)
            assertTrue("$lang is composing", h.service.isComposing())
            h.field.setText("")
            if (restarts) { h.service.onStartInput(h.info, true); h.service.onStartInputView(h.info, true) }
            h.idle(100)
            assertEquals("$lang, restart $restarts", "", h.text)
            if (lang == LanguageLayout.VIETNAMESE) { h.type("chaof "); assertEquals("chào ", h.text) }
        }
    }

    @Test fun worksInAppsThatRestartOrReportEveryLetter() {
        val h = harness(); h.reportSelectionChanges()
        for (c in "Xin chaof, nguowif Vieetj ") { h.type("$c"); h.service.onStartInput(h.info, true); h.service.onStartInputView(h.info, true); h.idle(30) }
        assertEquals("Xin chào, người Việt ", h.text)
    }

    @Test fun translateTypesVietnamese() {
        val h = harness { translationEnabled = true }
        h.service.translator = object : org.iosclone.keyboard.translate.KeyboardTranslator {
            override suspend fun prepare(from: String, to: String) {}
            override suspend fun translate(text: String, from: String, to: String) = "[$from>$to] $text"
        }
        h.service.startTranslate(); h.settle()
        val panel = h.service.translatePanelForTest()!!
        h.type("xin chaofg"); assertEquals("xin chàog", panel.sourceText)
        h.type("\b"); h.settle(); assertEquals("xin chào", panel.sourceText)
        assertTrue(panel.translationText, panel.translationText.startsWith("[vi>") && panel.translationText.endsWith("] xin chào"))
        h.type(" \b\b"); assertEquals("xin chà", panel.sourceText)
        h.type("o test ok"); assertEquals("xin chào test ok", panel.sourceText)
        assertEquals("nothing reached the app", "", h.text)
    }

    @Test fun translateTypesKorean() {
        val h = harness { translationEnabled = true; enabledLanguages = listOf(LanguageLayout.KOREAN); activeLanguage = LanguageLayout.KOREAN }
        h.service.startTranslate(); h.settle()
        val panel = h.service.translatePanelForTest()!!
        h.type("ㅎㅏㄴㄱㅡㄹ"); assertEquals("한글", panel.sourceText)
        h.type("\b"); assertEquals("한그", panel.sourceText)
        h.type(" ㄱ"); assertEquals("한그 ㄱ", panel.sourceText)
    }

    @Test fun barOffersTheRawKeys() {
        val h = harness()
        h.type("vieetj")
        assertTrue("raw keys in the bar: ${h.suggestions}", h.suggestions.any { it.contains("vieetj") })
        h.tap("vieetj")
        assertEquals("vieetj ", h.text)
        assertEquals("", h.service.vietRawForTest())
    }

    /** #32: closing the keyboard with a word still underlined typed it twice. */
    @Test fun closingTheKeyboardKeepsOneWord() {
        val langs = listOf(LanguageLayout.VIETNAMESE to "xin chaof", LanguageLayout.VIETNAMESE to "the pass", LanguageLayout.KOREAN to "\u3131\u314F\u3134", LanguageLayout.JAPANESE to "hon", LanguageLayout.CHINESE_PINYIN to "nihao")
        for ((lang, keys) in langs) for (finishing in listOf(false, true)) for (ended in listOf(false, true)) {
            val h = harness { enabledLanguages = listOf(lang); activeLanguage = lang }
            h.type(keys); h.idle(50)
            assertTrue("$lang is composing", h.service.isComposing())
            if (ended) h.ic.finishComposingText()   // some systems end the word before the keyboard hears of it
            h.service.onFinishInputView(finishing); h.service.onWindowHidden(); h.idle(100)
            val want = when (lang) { LanguageLayout.VIETNAMESE -> if (keys == "the pass") keys else "xin chào"; LanguageLayout.KOREAN -> "간"; LanguageLayout.JAPANESE -> "ほん"; else -> "nihao" }
            assertEquals("$lang, finishing $finishing, ended $ended", want, h.text)
        }
    }

    /** #33: address bars are search boxes too. */
    @Test fun addressBarTypesVietnamese_butAddressesStay() {
        val h = harness(EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_URI or EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        h.type("thowif tieest"); h.type(" ")
        assertEquals("thời tiết ", h.text)
        for (a in listOf("voz.vn/thas", "dantri.com.vn", "www.shopee.vn", "facebook.com", "vnexpress.net", "tuoitre.vn")) {
            h.field.setText(""); h.idle(50)
            h.type(a); h.service.onFinishInputView(false); h.idle(50)
            assertEquals(a, h.text)
            h.service.onStartInputView(h.info, false); h.idle(50)
        }
        val mail = harness(EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        mail.type("chaof"); assertEquals("chaof", mail.text)
    }

    /** #31: tagging "@Tú" gave "@Tus". */
    @Test fun tagsTakeTones() {
        val h = harness(); h.reportSelectionChanges()
        h.type("@Tus "); assertEquals("@Tú ", h.text)
        h.type("chao @Dduwcs "); assertEquals("@Tú chao @Đức ", h.text)
        h.type("me@tus "); assertTrue(h.text, h.text.endsWith("me@tus "))
    }

    @Test fun passwordFieldTypesPlainLetters() {
        val h = harness(EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_PASSWORD)
        h.type("aa")
        assertEquals("aa", h.text)
    }

    @Test fun vniUsesTheNumberRow() {
        val h = harness { viMethod = "vni" }
        assertTrue("number row shown", h.keyboard.layout!!.rows[0].all { it.label.length == 1 && it.label[0].isDigit() })
        h.type("viet65 ")
        assertEquals("việt ", h.text)
        h.type("2026 ")
        assertEquals("việt 2026 ", h.text)
    }

    @Test fun classicTones() {
        val h = harness { viToneStyle = "classic" }
        h.type("hoaf ")
        assertEquals("hòa ", h.text)
    }

    @Test fun layoutAndLongPress() {
        val l = KeyboardLayoutFactory.createLayout(LanguageLayout.VIETNAMESE, KeyboardMode.LOWERCASE)
        val a = l.rows.flatten().first { it.label == "a" }
        assertTrue(a.accents.containsAll(listOf("à", "á", "ả", "ã", "ạ", "ă", "â")))
        assertTrue(l.rows.flatten().first { it.label == "d" }.accents.contains("đ"))
        assertTrue(l.rows.flatten().any { it.keyType == KeyType.SHIFT })
    }
}
