package org.iosclone.keyboard.ui

import android.content.Context
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.clipboard.ClipboardDatabase
import org.iosclone.keyboard.ime.HardwareKeys
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.view.ClipKind
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.7.2: Select Mode, picking several clips, swiping one away, a real keyboard, reading a swipe again, landscape split. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EditAndHardwareTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    // ---- Select Mode

    @Test fun selectModeMakesTheCursorToolsSelect() {
        val h = TypingHarness { }
        h.field.setText("one two three"); h.field.setSelection(3); h.settle()
        h.service.runTool("select_mode")
        repeat(3) { h.service.runTool("right") }; h.settle()
        assertEquals(3 to 6, h.field.selectionStart to h.field.selectionEnd)
        h.service.runTool("text_end"); h.settle()
        assertEquals(3, h.field.selectionStart); assertEquals(13, h.field.selectionEnd)
        h.service.runTool("select_mode")
        h.service.runTool("left"); h.settle()
        assertEquals("off: the cursor moves", h.field.selectionStart, h.field.selectionEnd)
    }

    @Test fun typingEndsSelectMode() {
        val h = TypingHarness { }
        h.type("hello "); h.service.runTool("select_mode"); h.type("a"); h.service.runTool("left"); h.settle()
        assertEquals(h.field.selectionStart, h.field.selectionEnd)
    }

    // ---- clipboard

    private fun clips(vararg t: String): TypingHarness {
        val db = ClipboardDatabase(ctx); db.clearAll()
        t.forEach { db.addClip(it); Thread.sleep(3) }
        val h = TypingHarness { clipboardHistoryEnabled = true }
        h.service.runTool("clipboard"); h.settle()
        return h
    }

    @Test fun severalClipsArePastedTogether() {
        val h = clips("first", "second", "third")
        val d = h.service.clipboardDrawerForTest()!!
        val all = ClipboardDatabase(ctx).getAllClips().associateBy { it.text }
        d.beginSelect(all["first"]!!); h.settle()
        fun row(id: Long): View { fun f(v: View): View? { if ((v.tag as? org.iosclone.keyboard.clipboard.ClipboardEntry)?.id == id) return v
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) f(v.getChildAt(i))?.let { return it }; return null }; return f(d)!! }
        row(all["third"]!!.id).performClick(); h.settle()
        assertEquals(listOf(all["first"]!!.id, all["third"]!!.id), d.selectedForTest())
        assertEquals("nothing pasted yet", "", h.text)
        d.findViewWithTag<View>("clip_paste_selected").performClick(); h.settle()
        assertEquals("first\nthird", h.text)
        assertNull(d.selectedForTest())
    }

    @Test fun severalClipsAreDeletedTogether() {
        val h = clips("first", "second", "third")
        val d = h.service.clipboardDrawerForTest()!!
        val all = ClipboardDatabase(ctx).getAllClips()
        d.beginSelect(all[0]); h.settle()
        d.findViewWithTag<View>("clip_delete_selected").performClick(); h.settle()
        assertEquals(listOf("second", "first"), d.shownClipsForTest())
    }

    @Test fun aClipIsSwipedAway() {
        val h = clips("first", "second")
        val d = h.service.clipboardDrawerForTest()!!
        d.swipedAway(1); h.settle()   // row 0 is the "Recent" caption
        assertEquals(listOf("first"), d.shownClipsForTest())
    }

    @Test fun theLinkInsideACopyIsFound() {
        assertEquals("https://a.example/b?c=1", ClipKind.linkIn("Look at this: https://a.example/b?c=1."))
        assertEquals("www.example.com", ClipKind.linkIn("(www.example.com)"))
        assertNull("a link by itself is just a clip", ClipKind.linkIn("https://a.example/b"))
        assertNull(ClipKind.linkIn("no link here"))
    }

    // ---- a real keyboard

    private fun ev(code: Int, meta: Int = 0, repeat: Int = 0) =
        KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, repeat, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD)
    private fun TypingHarness.press(code: Int, meta: Int = 0): Boolean = service.onKeyDown(code, ev(code, meta)).also { service.onKeyUp(code, ev(code, meta)); idle(20) }
    private fun TypingHarness.hard(s: String) { for (c in s) press(if (c == ' ') KeyEvent.KEYCODE_SPACE else KeyEvent.KEYCODE_A + (c - 'a')) }

    @Test @Config(qualifiers = "+keysexposed-qwerty") fun aRealKeyboardGetsPredictionsAndFixes() {
        val h = TypingHarness { physicalKeyboard = true }
        assertTrue(h.service.onEvaluateInputViewShown())
        assertEquals("only the bar", View.GONE, h.keyboard.visibility)
        h.hard("i am hapy"); h.settle()
        assertTrue("${h.suggestions}", h.suggestions.any { it.contains("happy") })
        h.hard(" "); h.settle()
        assertEquals("I am happy ", h.text)
        h.press(KeyEvent.KEYCODE_DEL); h.settle()
        assertTrue(h.text, h.text.startsWith("I am hap"))
    }

    @Test @Config(qualifiers = "+keysexposed-qwerty") fun aHeldLetterOffersItsAccents() {
        val h = TypingHarness { physicalKeyboard = true }
        h.hard("caf"); h.service.onKeyDown(KeyEvent.KEYCODE_E, ev(KeyEvent.KEYCODE_E))
        for (i in 1..4) h.service.onKeyDown(KeyEvent.KEYCODE_E, ev(KeyEvent.KEYCODE_E, repeat = i))
        val at = h.service.heldAccentsForTest().indexOf("é")
        assertTrue("${h.service.heldAccentsForTest()}", at in 0..8)
        h.press(KeyEvent.KEYCODE_1 + at)
        assertEquals("Café", h.text)
        assertTrue(h.service.heldAccentsForTest().isEmpty())
    }

    @Test @Config(qualifiers = "+keysexposed-qwerty") fun shortcutsAndTheAppsOwnKeys() {
        val h = TypingHarness { physicalKeyboard = true; enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.SPANISH) }
        assertFalse("Ctrl+C is the app's", h.press(KeyEvent.KEYCODE_C, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON))
        assertFalse(h.press(KeyEvent.KEYCODE_DPAD_LEFT))
        assertFalse("Enter is the app's", h.press(KeyEvent.KEYCODE_ENTER))
        assertTrue(h.press(KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON))
        assertEquals(LanguageLayout.SPANISH, h.prefs.activeLanguage)
        assertTrue(h.press(KeyEvent.KEYCODE_SEMICOLON, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)); h.settle()
        assertTrue("Escape closes the emoji page", h.press(KeyEvent.KEYCODE_ESCAPE))
        assertEquals(View.GONE, h.keyboard.visibility)
    }

    @Test fun aPhysicalKeyDoesNotShadeTheKeys() {
        assertFalse(TypingHarness().keyboard.defaultFocusHighlightEnabled)
    }

    @Test @Config(qualifiers = "+keysexposed-qwerty") fun offMeansAndroidDecides() {
        val h = TypingHarness { }
        assertFalse(h.service.onEvaluateInputViewShown())
        assertFalse(h.press(KeyEvent.KEYCODE_A))
        assertEquals("", h.text)
    }

    @Test fun otherScriptsAreTypedByPlace() {
        val k = HardwareKeys()
        assertEquals("й", k.byPosition("q", false, LanguageLayout.CYRILLIC))
        assertEquals("Й", k.byPosition("Q", true, LanguageLayout.CYRILLIC))
        assertEquals("ㅂ", k.byPosition("q", false, LanguageLayout.KOREAN))
        assertEquals("ㅋ", k.byPosition("z", false, LanguageLayout.KOREAN))
        assertNull(k.byPosition("q", false, LanguageLayout.SPANISH))
        assertNull("a digit stays", k.byPosition("5", false, LanguageLayout.CYRILLIC))
        assertNull("a Russian keyboard needs no help", k.byPosition("й", false, LanguageLayout.CYRILLIC))
    }

    // ---- a swipe in the wrong language

    @Test fun aSwipeIsReadAgainAfterSwitchingLanguage() {
        val h = TypingHarness { gestureTypingEnabled = true; enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.SPANISH) }
        val kb = h.keyboard; val keys = kb.layout!!.keyMatrix
        val pts = "gracias".map { keys[it]!! }
        var t = 1000L
        fun send(a: Int, x: Float, y: Float) { kb.dispatchTouchEvent(MotionEvent.obtain(1000L, t, a, x, y, 0)); t += 16; h.idle(16) }
        send(MotionEvent.ACTION_DOWN, pts[0].x, pts[0].y)
        for (i in 1 until pts.size) for (s in 1..8) send(MotionEvent.ACTION_MOVE, pts[i - 1].x + (pts[i].x - pts[i - 1].x) * s / 8, pts[i - 1].y + (pts[i].y - pts[i - 1].y) * s / 8)
        send(MotionEvent.ACTION_UP, pts.last().x, pts.last().y); h.settle()
        val first = h.text
        assertTrue(first, first.isNotBlank())
        h.service.onLanguageSelected(LanguageLayout.SPANISH)
        val end = System.currentTimeMillis() + 20_000
        // The bar is filled right after the list is there.
        while ((!h.service.dictionaryReadyForTest() || h.suggestions.all { it.isBlank() }) && System.currentTimeMillis() < end) { Thread.sleep(20); h.idle(5) }
        h.settle()
        assertEquals("nothing changes by itself", first, h.text)
        val offered = h.suggestions.firstOrNull { it.equals("gracias", ignoreCase = true) }
        if (!first.trim().equals("gracias", ignoreCase = true)) {
            assertNotNull("${h.suggestions}", offered)
            h.service.tapSuggestionForTest(offered!!); h.settle()
            assertEquals("Gracias ", h.text)
        }
    }

    // ---- landscape split

    @Test @Config(qualifiers = "w800dp-h360dp-land-xhdpi") fun aPhoneOnItsSideCanSplitTheKeys() {
        fun gap(on: Boolean): Float {
            val h = TypingHarness { splitLandscape = on }
            val m = h.keyboard.layout!!.keyMatrix
            return m['y']!!.x - m['t']!!.x
        }
        assertTrue(gap(true) > gap(false) * 2)
        val h = TypingHarness { splitLandscape = true }
        h.type("hello there "); assertEquals("Hello there ", h.text)
        assertEquals("a space bar for each thumb", 2, h.keyboard.layout!!.rows.last().count { it.keyType == KeyType.SPACE })
    }

    @Test @Config(qualifiers = "w360dp-h800dp-port-xhdpi") fun anUprightPhoneIsNeverSplit() {
        assertFalse(TypingHarness { splitLandscape = true }.keyboard.layout!!.split)
    }
}
