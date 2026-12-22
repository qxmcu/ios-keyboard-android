package org.iosclone.keyboard.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.clipboard.ClipboardDatabase
import org.iosclone.keyboard.clipboard.ClipboardManagerHelper
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Paste chip: text, codes and private clips (PR #13 rework). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QuickPasteTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val cm = ctx.getSystemService(ClipboardManager::class.java)

    private fun copy(text: String, sensitive: Boolean = false) {
        val clip = ClipData.newPlainText("test", text)
        if (sensitive) clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
        cm.setPrimaryClip(clip)
    }

    private fun tapChip(h: TypingHarness) {
        val r = h.strip.pasteRectForTest()
        assertFalse("chip on screen", r.isEmpty)
        h.strip.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, r.centerX(), r.centerY(), 0))
        h.strip.dispatchTouchEvent(MotionEvent.obtain(0, 40, MotionEvent.ACTION_UP, r.centerX(), r.centerY(), 0))
        h.idle(50)
    }

    private fun clips() = ClipboardDatabase(ctx).getAllClips().map { it.text }

    @Test fun textChipShowsTheFirstWordsAndPastesAll() {
        val h = TypingHarness { clipboardHistoryEnabled = true }
        val text = "Meet me at the north entrance of the station at six"
        copy(text); h.idle(100); h.settle()
        assertEquals(text, h.service.quickPasteForTest())
        assertEquals("Paste “Meet me at the north ent…”", h.strip.pasteLabelForTest())
        // One pill in the middle of the bar, narrower than the bar.
        val r = h.strip.pasteRectForTest()
        assertTrue(r.width() < h.strip.width * 0.9f)
        assertEquals(h.strip.width / 2f, r.centerX(), h.strip.width * 0.05f)
        tapChip(h)
        assertEquals(text, h.text)
        assertNull("not offered again", h.strip.pasteLabelForTest())
        assertTrue(text in clips())
    }

    @Test fun shortTextHasNoEllipsis() {
        val h = TypingHarness()
        copy("hello there"); h.idle(100)
        assertEquals("Paste “hello there”", h.strip.pasteLabelForTest())
    }

    @Test fun codeChipShowsTheCode() {
        val h = TypingHarness()
        copy("482 913"); h.idle(100)
        assertEquals(ClipboardManagerHelper.CODE, h.service.pasteOfferForTest()!!.kind)
        assertEquals("Paste code 482 913", h.strip.pasteLabelForTest())
        tapChip(h)
        assertEquals("482 913", h.text)
        // Longer numbers are ordinary text.
        copy("1234567890123"); h.idle(100)
        assertEquals(ClipboardManagerHelper.TEXT, h.service.pasteOfferForTest()!!.kind)
    }

    @Test fun sensitiveClipIsPastedByTheAppAndNeverSaved() {
        val h = TypingHarness { clipboardHistoryEnabled = true }
        copy("synthetic private text", sensitive = true); h.idle(100); h.settle()
        assertEquals("Paste", h.strip.pasteLabelForTest())
        assertNull("keyboard never holds the text", h.service.quickPasteForTest())
        assertEquals(ClipboardManagerHelper.PRIVATE, h.service.pasteOfferForTest()!!.kind)
        tapChip(h)
        assertEquals("synthetic private text", h.text)
        assertNull(h.strip.pasteLabelForTest())
        assertTrue(clips().none { it.contains("synthetic") })
    }

    @Test fun copyFirstSeenInPasswordFieldStaysPrivate() {
        val h = TypingHarness(EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_PASSWORD)
        copy("hunter2hunter2"); h.idle(100)
        assertEquals("Paste", h.strip.pasteLabelForTest())
        assertNull(h.service.quickPasteForTest())
        // Moving to a normal field doesn't show it.
        h.service.onFinishInputView(true)
        val normal = EditorInfo().apply { inputType = EditorInfo.TYPE_CLASS_TEXT }
        h.service.onStartInputView(normal, false); h.idle(50)
        assertEquals("Paste", h.strip.pasteLabelForTest())
        assertNull(h.service.quickPasteForTest())
    }

    @Test fun offerEndsAfterTwoMinutes() {
        val h = TypingHarness()
        copy("temporary"); h.idle(100)
        assertNotNull(h.strip.pasteLabelForTest())
        h.idle(110_000)
        h.service.onFinishInputView(true); h.service.onStartInputView(h.info, false); h.idle(10)
        assertNotNull("still fresh after reopening", h.strip.pasteLabelForTest())
        h.idle(11_000)
        assertNull(h.strip.pasteLabelForTest())
        h.service.onFinishInputView(true); h.service.onStartInputView(h.info, false); h.idle(10)
        assertNull("expired for good", h.strip.pasteLabelForTest())
        copy("new copy"); h.idle(50)
        assertEquals("new copy", h.service.quickPasteForTest())
    }

    @Test fun noRepeatAfterPasteAcrossReopen() {
        val h = TypingHarness()
        copy("once only"); h.idle(100)
        tapChip(h)
        h.service.onFinishInputView(true); h.service.onStartInputView(h.info, false); h.idle(10)
        assertNull(h.strip.pasteLabelForTest())
    }

    @Test fun copiesWhileHiddenReachTheHistoryButNoChip() {
        val h = TypingHarness { clipboardHistoryEnabled = true }
        h.service.onFinishInputView(true)
        copy("copied in another app"); h.idle(100)
        assertTrue("history still records it", "copied in another app" in clips())
        assertNull("no chip while hidden", h.strip.pasteLabelForTest())
        h.service.onStartInputView(h.info, false); h.idle(10)
        assertEquals("offered when the keyboard comes back", "copied in another app", h.service.quickPasteForTest())
    }

    @Test fun settingOffShowsNoChip() {
        val h = TypingHarness { clipboardAutoSuggest = false }
        copy("nothing to see"); h.idle(100)
        assertNull(h.strip.pasteLabelForTest())
    }
}
