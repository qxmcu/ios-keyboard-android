package org.iosclone.keyboard

import org.iosclone.keyboard.ime.ConversionHistory
import org.iosclone.keyboard.ime.KanaConverter
import org.iosclone.keyboard.ime.SentenceConverter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Whole sentences in Japanese and Chinese (1.7.1). */
class SentenceConverterTest {
    companion object {
        private fun load(name: String) = SentenceConverter.load(File(System.getProperty("packs.dir"), "dictionaries/$name").inputStream())
        val ja by lazy { load("ja_sentences.bin") }
        val zh by lazy { load("zh_sentences.bin") }
    }

    private fun ja(romaji: String) = ja.candidates(KanaConverter.toHiragana(romaji, finish = true))
    private fun zh(pinyin: String) = zh.candidates(pinyin)

    @Test fun japaneseSentences() {
        for ((typed, want) in listOf(
            "watashihagakuseidesu" to "私は学生です", "kyouhaiitenkidesune" to "今日はいい天気ですね",
            "arigatougozaimasu" to "ありがとうございます", "ashitanogogosanjiniaimashou" to "明日の午後3時に会いましょう", "kugatsunijuugonichidesu" to "9月25日です", "futaridetabemashita" to "二人で食べました",
            "tanjoubihahatsukadesu" to "誕生日は二十日です",
            "nihongowobenkyoushiteimasu" to "日本語を勉強しています", "toukyou" to "東京", "nihon" to "日本", "kanji" to "感じ",
            "denshaniokureteshimaimashita" to "電車に遅れてしまいました"
        )) assertEquals(want, ja(typed).first().text)
        assertTrue(ja("kanji").take(6).toString(), ja("kanji").take(4).map { it.text }.contains("漢字"))
        assertTrue(ja("oha").take(4).map { it.text }.toString(), ja("oha").take(4).map { it.text }.contains("おはよう"))
        // The first word on its own, leaving the rest.
        assertTrue(ja("watashihagakuseidesu").toString(), ja("watashihagakuseidesu").any { it.text == "渡し" || it.text == "私" && it.consumes == 3 })
    }

    @Test fun chineseSentences() {
        for ((typed, want) in listOf(
            "nihao" to "你好", "xiexie" to "谢谢", "zhongguo" to "中国", "nihaoma" to "你好吗",
            "jintiantianqizenmeyang" to "今天天气怎么样", "womenyiqiquchifanba" to "我们一起去吃饭吧",
            "wozaibeijingdaxuexuexi" to "我在北京大学学习", "nih" to "你好", "nh" to "你好", "xi'an" to "西安",
            "woxiangqubeij" to "我想去北京", "nihoa" to "你好"
        )) assertTrue("$typed ${zh(typed).take(4)}", zh(typed).take(if (typed in setOf("nih", "nh", "nihoa")) 3 else 1).any { it.text == want })
        assertEquals(5, zh("xi'an").first().consumes)
        assertTrue(zh("nihaoma").any { it.text == "你好" && it.consumes == 5 })
    }

    @Test fun choicesAreRemembered() {
        val f = File.createTempFile("choices", null)
        val h = ConversionHistory(f)
        h.learn("かんじ", "幹事")
        assertEquals("幹事", ja.candidates("かんじ", h).first().text)
        // Inside a sentence too, and names the list doesn't know.
        h.learn("ぜっとけ", "是斗家")
        assertEquals("是斗家です", ja.candidates("ぜっとけです", h).first().text)
        h.save()
        assertEquals("幹事", ConversionHistory(f).forReading("かんじ")!!.first().text)
        h.learn("かんじ", "漢字")
        assertEquals("漢字", ja.candidates("かんじ", h).first().text)
        val small = ConversionHistory(null, most = 2)
        for (x in listOf("a", "b", "c")) small.learn(x, x)
        assertEquals(null, small.forReading("a")); assertEquals("c", small.forReading("c")!!.first().text)
        f.delete()
    }

    @Test fun oddInputIsHarmless() {
        for (s in listOf("", "'", "''", "x", "zzzzzz", "vvvvv", "a'", "'a", "ni'", "q".repeat(80), "b".repeat(300), "nihao'ma", "héé"))
            zh.candidates(s).forEach { assertTrue(it.consumes in 1..s.length) }
        for (s in listOf("ー", "んんん", "ky", "きょうk", "っっっ", "x", "ゔぁ", "あ".repeat(80))) ja.candidates(s).forEach { assertTrue(it.consumes in 1..s.length) }
    }

    @Test fun fastEnoughForEveryKey() {
        val typed = "wozaibeijingdaxuexuexizhongwen"; val kana = KanaConverter.toHiragana("watashihakyounihongowobenkyoushiteimasu", true)
        repeat(3) { for (i in 1..typed.length) zh.candidates(typed.take(i)); for (i in 1..kana.length) ja.candidates(kana.take(i)) }
        val t = System.nanoTime()
        for (i in 1..typed.length) zh.candidates(typed.take(i))
        val z = System.nanoTime()
        for (i in 1..kana.length) ja.candidates(kana.take(i))
        val a = (z - t) / 1e6 / typed.length; val b = (System.nanoTime() - z) / 1e6 / kana.length
        println("CJKTIME zh %.1f ms, ja %.1f ms a key".format(a, b))
        assertTrue("$a $b", a < 40 && b < 40)
    }

    @Test fun rarerRomajiSpellings() {
        for ((r, k) in listOf("kuwa" to "くわ", "kwa" to "くぁ", "tse" to "つぇ", "whisuki" to "うぃすき", "wiki" to "うぃき", "matcha" to "まっちゃ", "thi" to "てぃ",
            "dhu" to "でゅ", "twu" to "とぅ", "sye" to "しぇ", "jya" to "じゃ", "cya" to "ちゃ", "xtsu" to "っ", "ltu" to "っ", "xn" to "ん", "fyu" to "ふゅ", "qa" to "くぁ",
            "konnichiha" to "こんにちは", "kitte" to "きって", "onna" to "おんな", "ky" to "ky"))
            org.junit.Assert.assertEquals(r, k, org.iosclone.keyboard.ime.KanaConverter.toHiragana(r))
    }
}
