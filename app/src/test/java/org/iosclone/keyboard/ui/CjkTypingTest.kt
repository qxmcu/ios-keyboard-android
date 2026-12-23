package org.iosclone.keyboard.ui

import android.view.View
import android.view.inputmethod.EditorInfo
import org.iosclone.keyboard.ime.ConversionChoices
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Korean, Japanese and Chinese typed into a real text field through the keyboard. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class CjkTypingTest {
    private fun harness(lang: LanguageLayout, type: Int = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES) =
        TypingHarness(type) { enabledLanguages = listOf(lang) }.also { h ->
            if (lang != LanguageLayout.KOREAN) h.raw("a").also { h.waitForConverter(); h.service.onDelete(); h.idle(20) }
        }
    private fun TypingHarness.waitForConverter() {
        val end = System.currentTimeMillis() + 30_000
        while (!service.converterReadyForTest() && System.currentTimeMillis() < end) { Thread.sleep(20); idle(5) }
        idle(20)
    }
    private val TypingHarness.offered get() = service.compositionCandidatesForTest()
    @Before @After fun forget() { ConversionChoices.forgetForTest(); RuntimeEnvironment.getApplication().filesDir.listFiles()?.filter { it.name.startsWith("choices_") }?.forEach { it.delete() } }
    private fun TypingHarness.raw(s: String) { for (c in s) { service.onText(c.toString(), -1f, -1f); idle(5) } }
    private fun TypingHarness.space() { service.onKey(keyboard.layout!!.rows.flatten().first { it.keyType == KeyType.SPACE }); idle(20) }

    @Test fun koreanComposesSyllables() {
        val h = harness(LanguageLayout.KOREAN)
        h.raw("ㅇㅏㄴㄴㅕㅇㅎㅏㅅㅔㅇㅛ")
        h.space()
        assertEquals("안녕하세요 ", h.text)
        h.raw("ㄷㅏㄹㄱ"); h.service.onDelete(); h.idle(20)
        h.space()
        assertEquals("안녕하세요 달 ", h.text)
    }

    @Test fun japaneseConvertsToKanji() {
        val h = harness(LanguageLayout.JAPANESE)
        h.raw("nihon")
        assertEquals("にほn", h.text)                           // live kana while typing
        assertEquals("日本", h.service.compositionCandidatesForTest().first())
        h.space()
        assertEquals("日本", h.text)
        h.raw("kyouha")
        assertTrue(h.service.compositionCandidatesForTest().toString(), h.service.compositionCandidatesForTest().contains("今日"))
        h.tap("今日")                                            // converts きょう, leaves は
        assertEquals("日本今日は", h.text)
        assertEquals("は", h.service.compositionCandidatesForTest().first())
        h.space()                                                 // particle stays kana, no space in Japanese
        assertEquals("日本今日は", h.text)
        h.raw("arigatou")
        assertTrue(h.service.compositionCandidatesForTest().contains("ありがとう"))
        h.tap("ありがとう")
        assertEquals("日本今日はありがとう", h.text)
    }

    @Test fun chinesePinyinConverts() {
        val h = harness(LanguageLayout.CHINESE_PINYIN)
        h.raw("nihao")
        assertEquals("你好", h.service.compositionCandidatesForTest().first())
        h.space()
        assertEquals("你好", h.text)
        h.raw("zhongguoren")
        h.tap(h.service.compositionCandidatesForTest().first())
        assertEquals("你好中国人", h.text)
        h.service.onDelete(); h.idle(20)
        assertEquals("你好中国", h.text)
    }

    /** 1.7.1: whole sentences at once. */
    @Test fun wholeSentencesConvert() {
        val h = harness(LanguageLayout.CHINESE_PINYIN)
        h.raw("jintiantianqizenmeyang")
        h.space()
        assertEquals("今天天气怎么样", h.text)
        val j = harness(LanguageLayout.JAPANESE)
        j.raw("watashihagakuseidesu")
        j.space()
        assertEquals("私は学生です", j.text)
    }

    @Test fun punctuationConvertsFirst_andIsWide() {
        val h = harness(LanguageLayout.CHINESE_PINYIN)
        h.raw("nihao")
        h.service.onModeChange(KeyboardMode.NUMERIC); h.idle(20)
        val keys = h.keyboard.layout!!.rows.flatten().map { it.label }
        assertTrue(keys.toString(), keys.containsAll(listOf("，", "。", "？", "！", "、", "（", "）", "¥")))
        h.raw("，")
        assertEquals("你好，", h.text)
        val j = harness(LanguageLayout.JAPANESE)
        j.raw("nihon"); j.raw("。")
        assertEquals("日本。", j.text)
    }

    @Test fun returnKeepsTheKana() {
        val j = harness(LanguageLayout.JAPANESE)
        j.raw("nihon")
        j.service.onKey(j.keyboard.layout!!.rows.flatten().first { it.keyType == KeyType.RETURN }); j.idle(20)
        assertTrue(j.text, j.text.startsWith("にほん"))
    }

    @Test fun candidatesScrollAndOpen() {
        val h = harness(LanguageLayout.CHINESE_PINYIN)
        h.raw("shi")
        val bar = h.service.candidateBarForTest()!!
        assertEquals(View.VISIBLE, bar.visibility)
        assertTrue(bar.wordsForTest().size > 20)
        bar.onExpand!!.invoke(); h.idle(50)
        val page = h.service.candidatePageForTest()!!
        assertEquals(View.VISIBLE, page.visibility); assertEquals(View.GONE, h.keyboard.visibility)
        val pick = page.wordsForTest()[15]
        page.onPicked!!.invoke(15); h.idle(50)
        assertEquals(pick, h.text)
        // Chosen: the keys and the normal bar are back.
        assertEquals(View.GONE, page.visibility); assertEquals(View.VISIBLE, h.keyboard.visibility); assertEquals(View.GONE, bar.visibility)
        // And it comes first next time.
        h.raw("shi")
        assertEquals(pick, h.offered.first())
        // Leaving in the middle of it leaves nothing behind.
        bar.onExpand!!.invoke(); h.idle(20)
        h.service.onFinishInputView(true); h.idle(20)
        assertEquals(View.VISIBLE, h.keyboard.visibility); assertEquals(View.GONE, bar.visibility)
    }

    @Test fun piecesPickedAreRememberedTogether() {
        val h = harness(LanguageLayout.JAPANESE)
        h.raw("kanjitaro")
        h.service.tapSuggestionForTest(h.offered.first { it == "漢字" }); h.idle(20)
        val rest = h.offered.last { it.length > 1 }
        while (h.service.isComposing()) { h.service.tapSuggestionForTest(h.offered.first()); h.idle(20) }
        val made = h.text
        h.raw("kanjitaro")
        assertEquals(made, h.offered.first())
        assertTrue(rest.isNotEmpty())
    }

    @Test fun passwordsTakePlainLetters_andIncognitoLearnsNothing() {
        val p = harness2(LanguageLayout.CHINESE_PINYIN, EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_PASSWORD)
        p.raw("nihao.")
        assertEquals("nihao.", p.text)
        assertFalse(p.keyboard.layout!!.rows.flatten().any { it.label == "，" })
        val h = harness(LanguageLayout.CHINESE_PINYIN)
        h.prefs.incognitoMode = true
        h.service.onStartInputView(h.info, false); h.idle(50)
        h.raw("shi")
        val first = h.offered.first()
        h.service.tapSuggestionForTest(h.offered[12]); h.idle(20)
        h.raw("shi")
        assertEquals(first, h.offered.first())
    }
    private fun harness2(lang: LanguageLayout, type: Int) = TypingHarness(type) { enabledLanguages = listOf(lang) }
}
