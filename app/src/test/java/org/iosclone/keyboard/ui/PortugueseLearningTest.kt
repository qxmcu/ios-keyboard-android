package org.iosclone.keyboard.ui

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodSubtype
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.dictionary.DictionaryEngine
import org.iosclone.keyboard.dictionary.UserDictionaryBackupHelper
import org.iosclone.keyboard.dictionary.UserDictionaryDb
import org.iosclone.keyboard.i18n.I18n
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.view.IOSContextMenu
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PortugueseLearningTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val pt = LanguageLayout.PORTUGUESE
    private fun engine(): DictionaryEngine {
        val ready = CountDownLatch(1)
        return DictionaryEngine(ctx).also {
            it.onLanguageLoaded = { ready.countDown() }
            it.setLanguage(pt)
            assertTrue(ready.await(30, TimeUnit.SECONDS))
        }
    }

    @Test @Config(qualifiers = "pt-rBR-w452dp-h986dp-xxhdpi")
    fun portugueseSubtypeAndOptionalCompactLanguageMenu() {
        // The menu registry is process-wide and unordered across Robolectric tests.
        IOSContextMenu.dismissAll()
        val prefs = KeyboardPreferences(ctx)
        prefs.appLanguage = "pt"
        prefs.enabledLanguages = listOf(LanguageLayout.QWERTY, pt)
        prefs.activeLanguage = LanguageLayout.QWERTY
        val h = TypingHarness()
        fun capture(name: String) {
            h.settle()
            val bmp = android.graphics.Bitmap.createBitmap(h.root.width, h.root.height, android.graphics.Bitmap.Config.ARGB_8888)
            h.root.draw(android.graphics.Canvas(bmp))
            Shots.save(name, bmp)
        }
        // A regional locale alone must never replace an explicit choice.
        assertEquals(LanguageLayout.QWERTY, h.keyboard.layout!!.language)
        capture("pt_br_before")
        prefs.keysBelowKeyboard = false
        prefs.showGlobeInRow = false
        prefs.showMicKey = false
        val subtype = InputMethodSubtype.InputMethodSubtypeBuilder()
            .setLanguageTag("pt-BR").setSubtypeMode("keyboard").build()
        h.service.javaClass.getDeclaredMethod("onCurrentInputMethodSubtypeChanged", InputMethodSubtype::class.java)
            .apply { isAccessible = true }.invoke(h.service, subtype)
        capture("pt_br_compact")
        val layout = h.keyboard.layout!!
        assertEquals("pt", I18n.current)
        assertEquals(pt, layout.language)
        assertEquals(pt, DictionaryEngine.shared(ctx).currentLanguage)
        assertEquals("Português (BR)", layout.spaceText)
        assertNull(layout.spaceTag)
        assertTrue(layout.globeButtonBounds.isEmpty && layout.dictationButtonBounds.isEmpty)
        assertEquals(listOf(KeyType.SWITCH_NUMERIC, KeyType.EMOJI, KeyType.SPACE, KeyType.RETURN),
            layout.rows.last().map { it.keyType })
        assertTrue(layout.rows.last().first { it.keyType == KeyType.SPACE }.bounds.width() > h.keyboard.width * 0.40f)
        h.gesture(h.keyOf(KeyType.EMOJI), emptyList(), holdMs = 700)
        val menu = IOSContextMenu.lastForTest()!!
        val titles = menu.titlesForTest().map(I18n::tr)
        assertTrue(titles.toString(), titles.containsAll(listOf("Ditado", "Português", "Configurações do teclado…")))
        menu.popupForTest()!!.dismiss()
        h.service.onLanguageSelected(LanguageLayout.QWERTY)
        prefs.setUpKeyboardLanguageOnce()
        assertEquals(LanguageLayout.QWERTY, prefs.activeLanguage)
        assertEquals("pt", prefs.appLanguage)
    }

    @Test fun messagesKeepSlangNamesAndAmbiguousWords() {
        val e = engine()
        assertTrue(e.lexiconWordsForTest().size >= 107000)
        for (w in "vc vcs pq tb tbm blz dnv dps msg slk mto qnd mano bagulho ta to pra pro pix kkkkk rsrs ADB ChatGPT MacBook Ana esta pais tem pode vouuuu".split(" ")) {
            val s = e.getSuggestions(w, listOf("fala"))
            assertFalse("$w became ${s.centerCandidate}", s.isAutocorrectCandidate)
        }
        for ((w, fix) in mapOf("nao" to "não", "Voce" to "Você", "tambem" to "também", "obrigdo" to "obrigado")) {
            val s = e.getSuggestions(w)
            assertTrue("$w: $s", s.isAutocorrectCandidate)
            assertEquals(fix, s.centerCandidate)
            assertFalse(e.getSuggestions(w, autocorrectEnabled = false).isAutocorrectCandidate)
        }
        val uncertain = e.getSuggestions("qro")
        assertFalse(uncertain.isAutocorrectCandidate)
        assertTrue(uncertain.centerCandidate.isNotBlank())
    }

    @Test fun onlyRepeatedDeliberateEditsTeachASubstitution() {
        val e = engine()
        repeat(3) { e.learnFix("tecla", "teclado"); e.learnFix("mto", "muito") }
        assertNull(e.learnedFixFor("tecla"))
        assertNull(e.learnedFixFor("mto"))
        e.learnFix("zxxpaz", "zap")
        assertNull(e.learnedFixFor("zxxpaz"))
        e.learnFix("zxxpaz", "zap")
        assertEquals("zap", e.getSuggestions("zxxpaz").centerCandidate)
        e.learnWordNow("zxxpaz")
        assertNull(e.learnedFixFor("zxxpaz"))
        assertFalse(engine().getSuggestions("zxxpaz").isAutocorrectCandidate)
    }

    @Test fun actualTypingAndUndoRemainVerbatim() {
        val h = TypingHarness {
            enabledLanguages = listOf(pt)
            activeLanguage = pt
            autoCapitalizationEnabled = false
        }
        h.forceCase = true
        h.type("vc ta de boa mano pq nao ")
        assertEquals("vc ta de boa mano pq não ", h.text)
        h.type("\b nao ")
        assertEquals("vc ta de boa mano pq nao nao ", h.text)
        assertFalse(engine().getSuggestions("nao").isAutocorrectCandidate)
        h.type("tambem,")
        assertTrue(h.text.endsWith("também,"))
        h.type("\b ")
        assertTrue(h.text.endsWith("tambem "))
    }

    @Test fun learnsRecurringPhraseFromTypingWithoutTrainingOnPrivateUndo() {
        val h = TypingHarness {
            enabledLanguages = listOf(pt)
            activeLanguage = pt
            autoCapitalizationEnabled = false
        }
        h.forceCase = true
        val e = DictionaryEngine.shared(ctx)
        repeat(5) { h.type("bora pro zorpado ") }
        assertTrue(e.isKnownWord("zorpado"))
        assertEquals("zorpado", e.getSuggestions("", listOf("bora", "pro")).centerCandidate)
        h.info.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        h.service.onStartInputView(h.info, false)
        h.type("nao \b")
        assertFalse(e.undoManager.isIgnored("nao"))
        assertTrue(e.incognito)
    }

    @Test fun wordsAndPairsReloadOnlyInTheirLanguage() {
        val db = UserDictionaryDb.getInstance(ctx)
        db.insertOrIncrementWord("zorpado", pt.name)
        db.insertOrIncrementWord("zorpado", "QWERTY", 4)
        assertEquals(1, db.getAllWordsForLanguage(pt.name).single().second)
        assertEquals(4, db.getAllWordsForLanguage("QWERTY").single().second)
        db.learnBigram("cheguei", "zorpado", pt.name, 500)
        assertTrue(db.getAllBigrams("QWERTY").isEmpty())
        val e = engine()
        assertFalse(e.isKnownWord("zorpado"))
        assertEquals("zorpado", e.getSuggestions("", listOf("cheguei")).centerCandidate)
        val backup = UserDictionaryBackupHelper.exportJson(ctx, db)!!
        db.clearAll()
        UserDictionaryBackupHelper.restoreJson(backup, db)
        assertEquals(500, db.getAllBigrams(pt.name)["cheguei"]!!.single().second)
        assertEquals(1, db.getAllWordsForLanguage(pt.name).single().second)
    }

    @Test fun migrationKeepsPriorChoicesWithoutTreatingOneTapAs100Uses() {
        val db = UserDictionaryDb(ctx)
        SQLiteDatabase.create(null).use { sql ->
            sql.execSQL("CREATE TABLE user_words(word TEXT PRIMARY KEY,frequency INTEGER,language TEXT,last_used INTEGER)")
            sql.execSQL("CREATE TABLE user_bigrams(prev_word TEXT,next_word TEXT,frequency INTEGER)")
            sql.execSQL("INSERT INTO user_words VALUES('zorpado',100,'PORTUGUESE',1),('pix',106,'PORTUGUESE',2)")
            sql.execSQL("INSERT INTO user_bigrams VALUES('manda','pix',7)")
            db.onUpgrade(sql, 2, 3)
            sql.rawQuery("SELECT frequency FROM user_words ORDER BY last_used", null).use {
                assertTrue(it.moveToFirst()); assertEquals(1, it.getInt(0))
                assertTrue(it.moveToNext()); assertEquals(7, it.getInt(0))
            }
            sql.rawQuery("SELECT language FROM user_bigrams", null).use {
                assertTrue(it.moveToFirst()); assertEquals(pt.name, it.getString(0))
            }
        }
    }

    @Test fun privateFieldsDoNotLearnOrCorrect() {
        val h = TypingHarness(EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_PASSWORD) {
            enabledLanguages = listOf(pt)
            activeLanguage = pt
        }
        h.forceCase = true
        h.type("nao zorpado zorpado zorpado ")
        assertEquals("nao zorpado zorpado zorpado ", h.text)
        val e = DictionaryEngine.shared(ctx)
        assertTrue(e.incognito)
        assertFalse(e.isKnownWord("zorpado"))
        assertTrue(UserDictionaryDb.getInstance(ctx).getAllWordsForLanguage(pt.name).isEmpty())
    }
}
