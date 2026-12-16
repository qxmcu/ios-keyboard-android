package org.iosclone.keyboard.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.clipboard.ClipboardDatabase
import org.iosclone.keyboard.clipboard.ClipboardManagerHelper
import org.iosclone.keyboard.view.InlineAutofillBar
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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

    @Test fun epochTimestampDoesNotRestartTheTimerOnReopen() {
        val now = 1_800_000_000_000L
        val offer = ClipboardManagerHelper.Offer(now, null)
        assertEquals(120000L, offer.remaining(now))
        assertEquals(1500L, offer.remaining(now + 118500))
        assertEquals(0L, offer.remaining(now + 120000))
        assertEquals(0L, offer.remaining(now - 1))
        val realTime = ClipboardManagerHelper.Offer(System.currentTimeMillis() - 60000L, null)
        assertTrue(realTime.remaining() in 55000L..60000L)
    }

    @Test fun copyBeforeOpeningAndRecopyAfterPasteKeepWhitespace() {
        val text = "  primeira linha\nsegunda  "
        copy(text)
        val h = TypingHarness { clipboardHistoryEnabled = false }
        assertEquals(text, h.service.quickPasteForTest())
        h.strip.onQuickPasteSelected!!.invoke()
        assertEquals(text, h.text)
        h.service.onFinishInputView(true)
        h.service.onStartInputView(h.info, false)
        assertNull(h.strip.pasteLabel)
        h.service.onFinishInputView(true)
        h.idle(100)
        copy(text)
        h.service.onStartInputView(h.info, false)
        assertEquals(text, h.service.quickPasteForTest())
        cm.clearPrimaryClip()
        h.idle(50)
        assertNull(h.strip.pasteLabel)
        assertTrue(ClipboardDatabase(ctx).getAllClips().isEmpty())
    }

    @Test fun sensitiveTextUsesSystemPasteOnlyOnTapAndIsNeverSaved() {
        val h = TypingHarness { clipboardHistoryEnabled = true }
        copy("synthetic private text", sensitive = true)
        h.idle(100)
        assertNotNull(h.strip.pasteLabel)
        assertFalse(h.strip.pasteLabel!!.contains("synthetic"))
        assertNull(h.service.quickPasteForTest())
        assertEquals("", h.text)
        h.strip.onQuickPasteSelected!!.invoke()
        assertEquals("synthetic private text", h.text)
        assertNull(h.strip.pasteLabel)
        assertTrue(ClipboardDatabase(ctx).getAllClips().isEmpty())
    }

    @Test fun numericCopiesStayOutOfPreviewAndHistoryEvenWithInlineProvider() {
        val h = TypingHarness { clipboardHistoryEnabled = true }
        fun capture(name: String) {
            h.settle()
            val bmp = android.graphics.Bitmap.createBitmap(h.root.width, h.root.height, android.graphics.Bitmap.Config.ARGB_8888)
            h.root.draw(android.graphics.Canvas(bmp))
            Shots.save(name, bmp)
        }
        capture("inline_before")
        copy("123456")
        h.idle(100)
        assertNotNull(h.strip.pasteLabel)
        assertFalse(h.strip.pasteLabel!!.contains("123456"))
        val inline = h.find(InlineAutofillBar::class.java)!!
        val action = inline.getChildAt(0) as TextView
        assertEquals(View.VISIBLE, action.visibility)
        assertFalse(inline.hasSuggestions)
        assertFalse(action.text.contains("123456"))
        // Stand-in for an opaque pin supplied by the Android autofill renderer.
        val pin = TextView(h.activity).apply {
            text = "Example provider"
            gravity = android.view.Gravity.CENTER
            setTextColor(android.graphics.Color.BLACK)
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 48f
                setColor(android.graphics.Color.WHITE)
            }
        }
        (inline.getChildAt(2) as ViewGroup).addView(pin, (156 * h.root.resources.displayMetrics.density).toInt(), 96)
        inline.onContentChanged!!.invoke()
        h.settle()
        assertTrue(inline.isShown && h.strip.autofillActive)
        assertTrue(action.width > 0 && pin.width > 0)
        assertTrue(action.right <= (pin.parent as View).left)
        capture("inline_paste")
        assertTrue(action.performClick())
        assertEquals("123456", h.text)
        assertEquals(View.GONE, action.visibility)
        assertTrue(inline.hasSuggestions)
        assertTrue(ClipboardDatabase(ctx).getAllClips().isEmpty())
    }

    @Test fun expiredActionCannotPasteAndNewCopyWorks() {
        val h = TypingHarness()
        copy("temporario")
        h.idle(110000)
        h.service.onStartInputView(h.info, true)
        assertNotNull(h.strip.pasteLabel)
        h.idle(11000)
        assertNull(h.strip.pasteLabel)
        h.strip.onQuickPasteSelected!!.invoke()
        assertEquals("", h.text)
        copy("novo")
        h.idle(50)
        assertEquals("novo", h.service.quickPasteForTest())
    }

    @Test fun numericEditorGetsPrivatePasteAndRespectsDisabledSuggestions() {
        val h = TypingHarness(EditorInfo.TYPE_CLASS_NUMBER) { clipboardHistoryEnabled = true }
        copy("345678")
        h.idle(100)
        assertNotNull(h.strip.pasteLabel)
        assertNull(h.service.quickPasteForTest())
        h.strip.onQuickPasteSelected!!.invoke()
        assertEquals("345678", h.text)
        h.prefs.clipboardAutoSuggest = false
        copy("456789")
        h.idle(200)
        assertNull(h.strip.pasteLabel)
        assertTrue(ClipboardDatabase(ctx).getAllClips().isEmpty())
    }
}
