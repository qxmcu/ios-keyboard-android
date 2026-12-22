package org.iosclone.keyboard.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.dictionary.DictionaryEngine
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assert.*
import org.junit.Test
import org.iosclone.keyboard.dictionary.KoreanSpell
import java.io.File
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.7.0 package 9, changes 2–4: the word after the cursor, bar picks counting double, German nouns and accented names. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Package9Test {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private fun engine(lang: LanguageLayout): DictionaryEngine {
        val e = DictionaryEngine(ctx).apply { setLanguage(lang) }
        val t = System.currentTimeMillis() + 30_000
        while (!e.isReady && System.currentTimeMillis() < t) Thread.sleep(50)
        return e
    }

    private val nouns = ("zeit haus mann frau tag geld mutter vater nacht welt kinder musik arbeit familie problem sohn hilfe kind " +
        "bruder stadt kopf ende auto augen polizei tochter idee schwester hand jahr wasser geschichte woche land zimmer spiel schule " +
        "wort gesicht herz platz telefon fehler stunde büro film hund schiff feuer buch").split(' ')
    private val verbs = ("gehen machen sagen kommen sehen wissen haben sein werden können müssen wollen sollen dürfen geben finden " +
        "denken nehmen bleiben stehen liegen sitzen laufen lesen schreiben spielen arbeiten lernen kaufen trinken schlafen fahren helfen " +
        "bringen halten zeigen fragen antworten glauben brauchen verstehen kennen hören rufen warten suchen öffnen tragen ziehen beginnen").split(' ')

    @Test fun germanNounsGetTheirCapitalAndVerbsDont() {
        assertEquals(50, nouns.size); assertEquals(50, verbs.size)
        val e = engine(LanguageLayout.QWERTZ)
        for (n in nouns) {
            val r = e.getSuggestions(n, listOf("ich", "habe"))
            assertTrue("$n → ${r.centerCandidate}", r.isAutocorrectCandidate)
            assertEquals(n.replaceFirstChar { it.uppercaseChar() }, r.centerCandidate)
        }
        for (v in verbs) {
            val r = e.getSuggestions(v, listOf("wir"))
            assertFalse("$v must stay lower case, got ${r.centerCandidate}", r.isAutocorrectCandidate && r.centerCandidate != v)
        }
        // A typo of a noun is fixed with its capital; a word typed with a capital is left alone.
        assertEquals("Zeit", e.getSuggestions("zeot", listOf("keine")).centerCandidate)
        assertFalse(e.getSuggestions("Zeit").let { it.isAutocorrectCandidate && it.centerCandidate != "Zeit" })
        // Not in English.
        assertNull(engine(LanguageLayout.QWERTY).caseFormForTest("zeit"))
    }

    @Test fun namesGetTheirAccents() {
        val names = mapOf(
            LanguageLayout.SPANISH to listOf("maria" to "María", "jose" to "José", "mexico" to "México", "peru" to "Perú", "canada" to "Canadá",
                "nicolas" to "Nicolás", "andres" to "Andrés", "angela" to "Ángela", "cesar" to "César", "hector" to "Héctor",
                "ines" to "Inés", "jesus" to "Jesús", "joaquin" to "Joaquín", "julian" to "Julián", "lopez" to "López",
                "martinez" to "Martínez", "ramirez" to "Ramírez", "garcia" to "García", "gonzalez" to "González", "panama" to "Panamá"),
            LanguageLayout.AZERTY to listOf("helene" to "Hélène", "francois" to "François", "andre" to "André", "etienne" to "Étienne", "emilie" to "Émilie"),
            LanguageLayout.PORTUGUESE to listOf("joao" to "João", "brasilia" to "Brasília", "italia" to "Itália", "japao" to "Japão", "grecia" to "Grécia"),
        )
        assertEquals(30, names.values.sumOf { it.size })
        for ((lang, list) in names) {
            val e = engine(lang)
            for ((typed, want) in list) {
                val r = e.getSuggestions(typed, emptyList())
                assertEquals("$lang $typed", want, if (r.isAutocorrectCandidate) r.centerCandidate else "(kept ${r.centerCandidate})")
            }
        }
    }

    @Test fun barPicksCountDoubleAfterAWordPair() {
        val e = engine(LanguageLayout.QWERTY)
        e.resetPersonalForTest()
        fun rank(): Int { val r = e.getSuggestions("", listOf("see", "you")); return listOf(r.leftCandidate, r.centerCandidate, r.rightCandidate).map { it.lowercase() }.indexOf("thursday") }
        // Typed twice: not yet in the bar after "see you".
        val typed = DictionaryEngine(ctx).apply { setLanguage(LanguageLayout.QWERTY) }
        val t = System.currentTimeMillis() + 30_000
        while (!typed.isReady && System.currentTimeMillis() < t) Thread.sleep(50)
        typed.resetPersonalForTest()
        val picked = e
        var typedHits = 0; var pickedHits = 0
        for (i in 1..12) {
            typed.onWordCommitted("thursday", previousWords = listOf("see", "you"))
            picked.onWordCommitted("thursday", previousWords = listOf("see", "you"), picked = true)
            val a = typed.getSuggestions("", listOf("see", "you")).let { listOf(it.leftCandidate, it.centerCandidate, it.rightCandidate) }.map { it.lowercase() }
            if ("thursday" in a && typedHits == 0) typedHits = i
            if (rank() >= 0 && pickedHits == 0) pickedHits = i
        }
        assertTrue("picked $pickedHits typed $typedHits", pickedHits in 1 until (if (typedHits == 0) 99 else typedHits))
    }

    /** Change 6: Korean predicts the next word, and doesn't glide. */
    @Test fun koreanPredictsTheNextWord() {
        val e = engine(LanguageLayout.KOREAN)
        val next = e.getSuggestions("", emptyList())
        assertTrue(listOf(next.leftCandidate, next.centerCandidate, next.rightCandidate).toString(), listOf(next.leftCandidate, next.centerCandidate, next.rightCandidate).any { it.isNotBlank() })
        val after = e.getSuggestions("", listOf("나는"))
        assertTrue(listOf(after.leftCandidate, after.centerCandidate, after.rightCandidate).any { it.isNotBlank() })
        // Words in the list, and known stems with common endings, are never changed.
        for (w in listOf("안녕하세요", "학교에서", "감사합니다", "사랑해")) assertFalse(w, e.getSuggestions(w, emptyList()).isAutocorrectCandidate)
        assertNull(e.glideDecoder())
    }

    /** Korean fixes on the keys typed: one slip onto a neighbouring key, a doubled or missed key. */
    @Test fun koreanFixesSlipsOnTheKeys() {
        val e = engine(LanguageLayout.KOREAN)
        val ks = e.koreanSpellForTest()!!
        assertEquals("ㅎㅏㄴㄱㅜㄱ", KoreanSpell.keysOf("한국"))
        assertEquals("한국", KoreanSpell.compose("ㅎㅏㄴㄱㅜㄱ"))
        // 감사합니다 with ㅏ slipped onto ㅓ (a neighbour): 감서합니다.
        val r = e.getSuggestions(KoreanSpell.compose(KoreanSpell.keysOf("감사합니다")!!.replaceFirst("ㅅㅏ", "ㅅㅓ")), emptyList())
        assertTrue(r.toString(), r.isAutocorrectCandidate); assertEquals("감사합니다", r.centerCandidate)
        // A benchmark like the prototype's: 400 typos of common words, and real words not in the list.
        val words = File(System.getProperty("packs.dir"), "dictionaries/ko_words.txt").readLines().map { it.substringBefore('\t') }
        val pool = words.subList(100, 20_000).filter { it.length >= 2 }
        val rows = listOf("ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ")
        fun pos(c: Char) = rows.indexOfFirst { c in it }.let { r -> if (r < 0) null else (rows[r].indexOf(c) + floatArrayOf(0f, 0.5f, 1.5f)[r]) to r.toFloat() }
        val rnd = java.util.Random(7); var fixed = 0; var wrong = 0; var n = 0
        val known = words.toHashSet()
        while (n < 400) {
            val w = pool[rnd.nextInt(pool.size)]; val k = StringBuilder(KoreanSpell.keysOf(w) ?: continue)
            val i = rnd.nextInt(k.length); val p = pos(k[i]) ?: continue
            val nb = rows.joinToString("").filter { c -> c != k[i] && pos(c)!!.let { kotlin.math.hypot(it.first - p.first, it.second - p.second) < 1.3f } }
            if (nb.isEmpty()) continue
            k.setCharAt(i, nb[rnd.nextInt(nb.length)])
            val typed = KoreanSpell.compose(k.toString())
            if (typed in known || typed.any { it !in '가'..'힣' } || KoreanSpell.keysOf(typed) != k.toString()) continue
            n++
            val s = e.getSuggestions(typed, emptyList())
            if (s.isAutocorrectCandidate && s.centerCandidate == w) fixed++ else if (s.isAutocorrectCandidate) wrong++
        }
        println("korean neighbour slips: fixed=${fixed * 100 / n}% wrong=${wrong * 100.0 / n}% (n=$n)")
        assertTrue("fixed $fixed/$n", fixed >= n * 0.55)
        assertTrue("wrong $wrong/$n", wrong <= n * 0.03)
    }

    @Test fun koreanSlipIsFixedOnTheSpace() {
        val h = TypingHarness { enabledLanguages = listOf(LanguageLayout.KOREAN); activeLanguage = LanguageLayout.KOREAN }
        val t = System.currentTimeMillis() + 30_000
        val shared = DictionaryEngine.shared(h.service)
        while (!(shared.isReady && shared.currentLanguage == LanguageLayout.KOREAN && shared.koreanSpellForTest() != null) &&
            System.currentTimeMillis() < t) { Thread.sleep(50); h.idle(10) }
        h.type(KoreanSpell.keysOf("감사합니다")!!.replaceFirst("ㅅㅏ", "ㅅㅓ")); h.settle()
        assertEquals("감서합니다", h.text)
        assertTrue("fix offered while typing", "감사합니다" in h.strip.visibleSuggestionsForTest())
        h.type(" "); h.settle()
        assertEquals("감사합니다 ", h.text)
    }

    @Test fun koreanStartsWithoutShift() {
        // Korean has no capitals: shift would type ㄲ for ㄱ at the start of every sentence.
        val h = TypingHarness { enabledLanguages = listOf(LanguageLayout.KOREAN); activeLanguage = LanguageLayout.KOREAN }
        h.service.onStartInputView(h.info, false); h.settle()
        h.tapType("ㄱ"); h.settle()
        assertEquals("ㄱ", h.text)
        // Switching from English at a sentence start (shift on) does not carry shift over.
        val e = TypingHarness { enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.KOREAN); activeLanguage = LanguageLayout.QWERTY }
        e.service.onStartInputView(e.info, false); e.settle()
        e.service.onLanguageSelected(LanguageLayout.KOREAN); e.settle()
        e.tapType("ㄱ"); e.settle()
        assertEquals("ㄱ", e.text)
    }

    @Test fun koreanBarFillsAfterASpace() {
        val h = TypingHarness { enabledLanguages = listOf(LanguageLayout.KOREAN); activeLanguage = LanguageLayout.KOREAN }
        val t = System.currentTimeMillis() + 30_000
        val shared = DictionaryEngine.shared(h.service)
        while (!(shared.isReady && shared.currentLanguage == LanguageLayout.KOREAN && shared.getSuggestions("", emptyList()).centerCandidate.isNotBlank()) &&
            System.currentTimeMillis() < t) { Thread.sleep(50); h.idle(10) }
        h.type("ㄴㅏㄴㅡㄴ"); h.settle()
        assertTrue(h.text, h.text.isNotEmpty() && h.text.all { it in '가'..'힣' })
        h.type(" "); h.settle()
        val slots = h.strip.visibleSuggestionsForTest()
        assertTrue("bar after a Korean word: $slots", slots.any { it.isNotBlank() })
    }

    @Test fun wordAfterTheCursorPicksTheFix() {
        val e = engine(LanguageLayout.QWERTY)
        // "I [wnat] to" with nothing after is ambiguous; "to" after it settles on "want".
        val r = e.getSuggestions("wnat", listOf("i"), nextWord = "to")
        assertTrue(r.isAutocorrectCandidate); assertEquals("want", r.centerCandidate)
        // No word after: same as before.
        assertEquals(e.getSuggestions("helo", emptyList()).centerCandidate, e.getSuggestions("helo", emptyList(), nextWord = null).centerCandidate)
    }
}
