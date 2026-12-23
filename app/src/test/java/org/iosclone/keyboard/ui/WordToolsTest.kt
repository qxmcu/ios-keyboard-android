package org.iosclone.keyboard.ui

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.dictionary.DictionaryEngine
import org.iosclone.keyboard.dictionary.UserDictionaryBackupHelper
import org.iosclone.keyboard.dictionary.UserDictionaryDb
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.view.IOSContextMenu
import org.iosclone.keyboard.view.SuggestionStripView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Hold a word in the bar: add, forget, never suggest. Learning speed. Typed words stay in the bar. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class WordToolsTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private fun engine(l: LanguageLayout = LanguageLayout.QWERTY): DictionaryEngine {
        val ready = CountDownLatch(1)
        return DictionaryEngine(ctx).also {
            it.onLanguageLoaded = { ready.countDown() }
            it.setLanguage(l)
            assertTrue(ready.await(60, TimeUnit.SECONDS))
        }
    }
    private fun bar(e: DictionaryEngine, typed: String, prev: List<String> = emptyList()) =
        e.getSuggestions(typed, prev).let { listOf(it.leftCandidate, it.centerCandidate, it.rightCandidate) }

    @Test fun blockedWordsAreNeverOffered() {
        val e = engine()
        assertTrue(bar(e, "keyboar").any { it == "keyboard" })
        e.blockWord("Keyboard")
        assertFalse(bar(e, "keyboar").any { it.equals("keyboard", true) })
        assertFalse("not corrected to either", bar(e, "keybaord").any { it.equals("keyboard", true) })
        // Typing it by hand still works and is left alone.
        assertEquals("keyboard", e.getSuggestions("keyboard").let { it.leftCandidate })
        assertFalse(e.getSuggestions("keyboard").isAutocorrectCandidate)
        val next = bar(e, "", listOf("thank")).first { it.isNotEmpty() && it[0].isLetter() }
        e.blockWord(next)
        assertFalse(bar(e, "", listOf("thank")).any { it.equals(next, true) })
        e.unblockWord("keyboard")
        assertTrue(bar(e, "keyboar").any { it == "keyboard" })
    }

    @Test fun blockedWordsSurviveARestartAndABackup() {
        val db = UserDictionaryDb.getInstance(ctx)
        db.addBlockedWord("moist")
        assertTrue(DictionaryEngine(ctx).isBlocked("Moist"))
        UserDictionaryBackupHelper.backup(ctx, db)
        db.clearAll()
        assertTrue(db.getAllBlockedWords().isEmpty())
        UserDictionaryBackupHelper.restoreIfAvailable(ctx, db)
        assertEquals(listOf("moist"), db.getAllBlockedWords())
    }

    @Test fun aForgottenWordIsCorrectedAgain() {
        val e = engine()
        assertFalse(e.isKnownWord("thnks"))
        e.learnWordNow("thnks")
        assertTrue(e.isLearned("thnks"))
        assertFalse(e.getSuggestions("thnks").isAutocorrectCandidate)
        e.forgetWord("thnks")
        assertFalse(e.isLearned("thnks"))
        assertFalse(e.isKnownWord("thnks"))
        assertTrue(e.getSuggestions("thnks").isAutocorrectCandidate)
    }

    @Test fun learningSpeedChangesHowManyUses() {
        val e = engine()
        e.setLearningSpeed("fast")
        e.onWordCommitted("florbix")
        assertTrue(e.isKnownWord("florbix"))
        e.setLearningSpeed("slow")
        repeat(5) { e.onWordCommitted("glorbax") }
        assertFalse(e.isKnownWord("glorbax"))
        e.onWordCommitted("glorbax")
        assertTrue(e.isKnownWord("glorbax"))
    }

    /** What was typed is always one of the three words, corrected or not. */
    @Test fun aRealWordTypedRightStaysInTheBar() {
        for (l in listOf(LanguageLayout.QWERTY, LanguageLayout.QWERTZ, LanguageLayout.SPANISH)) {
            val e = engine(l)
            for (w in e.lexiconWordsForTest().asSequence().filter { it.length in 2..12 }.take(3000).filterIndexed { i, _ -> i % 10 == 0 })
                assertTrue("$l $w: ${bar(e, w)}", bar(e, w).any { it.equals(w, true) })
        }
    }

    @Test fun holdingAWordOpensTheMenu() {
        val h = TypingHarness()
        fun find(v: View): SuggestionStripView? = v as? SuggestionStripView ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
        val strip = find(h.root)!!
        h.type("zorbly")
        fun hold(slot: Int): IOSContextMenu? {
            IOSContextMenu.dismissAll()
            val t = android.os.SystemClock.uptimeMillis()
            val x = strip.width * (slot * 2 + 1) / 6f
            strip.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, strip.height / 2f, 0))
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(700, TimeUnit.MILLISECONDS)
            strip.dispatchTouchEvent(MotionEvent.obtain(t, t + 700, MotionEvent.ACTION_UP, x, strip.height / 2f, 0))
            return IOSContextMenu.lastForTest()
        }
        val typed = strip.visibleSuggestionsForTest()[0]
        val m = hold(0)
        assertEquals("text is not typed by a hold", typed, h.field.text.toString())
        assertEquals(listOf("Add “$typed”"), m!!.titlesForTest())
        m.targetViewsForTest()[0].performClick()
        assertTrue(DictionaryEngine.shared(ctx).isLearned("zorbly"))
        assertEquals(listOf("Forget “$typed”", "Don’t Suggest “$typed”"), hold(0)!!.titlesForTest())
    }
}
