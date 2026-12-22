package org.iosclone.keyboard.ui

import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.view.KeyPopupOverlayView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.7.0: the first letter never stays drawn as pressed (cold start, Shift switching off). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class FirstKeyPressTest {

    private fun harness(anim: String) = TypingHarness(EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES) {
        autoCapitalizationEnabled = true
        keyPressAnimation = anim
    }

    private fun assertLifted(h: TypingHarness) {
        assertNull("no key drawn pressed", h.keyboard.pressedKeyForTest())
        assertNull("no letter bubble", h.find(KeyPopupOverlayView::class.java)?.activeKeyForTest())
    }

    private fun firstLetter(anim: String) {
        val h = harness(anim)
        assertEquals("sentence start opens upper case", org.iosclone.keyboard.layout.KeyboardMode.UPPERCASE, h.keyboard.layout!!.mode)
        h.tapKey(h.keyLabeled("h"))
        assertEquals("H", h.text)
        // Shift went off: the layout changed under the key.
        assertEquals(org.iosclone.keyboard.layout.KeyboardMode.LOWERCASE, h.keyboard.layout!!.mode)
        assertLifted(h)
    }

    @Test fun firstLetterLiftsIos() = firstLetter("ios")
    @Test fun firstLetterLiftsBounce() = firstLetter("bounce")
    @Test fun firstLetterLiftsGlow() = firstLetter("glow")

    @Test fun layoutChangeBetweenDownAndUp() {
        val h = harness("bounce")
        val k = h.keyLabeled("h")
        val x = k.bounds.centerX(); val y = k.bounds.centerY()
        h.keyboard.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0))
        h.idle(30)
        // Auto-capitalisation rebuilding the layout while the finger is still down.
        h.service.onShiftToggle(); h.idle(10)
        h.keyboard.dispatchTouchEvent(MotionEvent.obtain(0, 60, MotionEvent.ACTION_UP, x, y, 0))
        h.idle(120)
        assertEquals(1, h.text.length)
        assertLifted(h)
    }

    @Test fun reopeningClearsAStalePress() {
        val h = harness("ios")
        val k = h.keyLabeled("h")
        h.keyboard.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, k.bounds.centerX(), k.bounds.centerY(), 0))
        h.idle(20)
        // The keyboard closes and opens again without an UP (the app took focus).
        h.service.onStartInputView(h.info, false); h.idle(50)
        assertLifted(h)
        assertEquals(false, h.keyboard.isFingerDown())
    }
}
