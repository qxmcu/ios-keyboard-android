package org.iosclone.keyboard.ui

import android.view.MotionEvent
import android.view.View
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardMode
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Swipe Down to Close (Settings › Gestures). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DismissKeyboardTest {

    private class Pull(val h: TypingHarness) {
        var closed = 0
        val frame = h.service.dismissFrameForTest()!!
        val dp = h.root.resources.displayMetrics.density
        init { frame.onClose = { closed++ } }

        /** Top-left of [v] in the frame's coordinates. */
        fun origin(v: View): Pair<Float, Float> {
            var x = 0f; var y = 0f; var c: View? = v
            while (c != null && c !== frame) { x += c.left - c.scrollX + c.translationX; y += c.top - c.scrollY; c = c.parent as? View }
            return x to y
        }

        fun drag(x: Float, y: Float, dxDp: Float, dyDp: Float, steps: Int = 8, ms: Long = 160) {
            frame.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0))
            for (i in 1..steps) {
                frame.dispatchTouchEvent(MotionEvent.obtain(0, ms * i / steps, MotionEvent.ACTION_MOVE,
                    x + dxDp * dp * i / steps, y + dyDp * dp * i / steps, 0))
            }
            frame.dispatchTouchEvent(MotionEvent.obtain(0, ms + 10, MotionEvent.ACTION_UP, x + dxDp * dp, y + dyDp * dp, 0))
            h.idle(400)
        }

        fun fromBar(dyDp: Float, dxDp: Float = 0f) {
            val (x, y) = origin(h.strip)
            drag(x + h.strip.width / 2f, y + h.strip.height / 2f, dxDp, dyDp)
        }

        fun fromKey(label: String? = null, type: KeyType? = null, dyDp: Float, ms: Long = 160) {
            val k = h.keyboard.layout!!.rows.flatten().first { if (type != null) it.keyType == type else it.label.equals(label, true) }
            val (x, y) = origin(h.keyboard)
            drag(x + k.bounds.centerX(), y + k.bounds.centerY(), 0f, dyDp, ms = ms)
        }
    }

    private fun harness(glide: Boolean, on: Boolean = true) = TypingHarness {
        gestureTypingEnabled = glide; swipeDownToClose = on
    }.also { it.service.onModeChange(KeyboardMode.LOWERCASE); it.settle() }

    @Test fun pullFromTheBarCloses() {
        val p = Pull(harness(glide = true))
        p.fromBar(60f)
        assertEquals(1, p.closed)
        assertEquals("keyboard back in place", 0f, p.h.root.let { (it as android.view.ViewGroup).getChildAt(0).translationY }, 0.5f)
    }

    @Test fun shortOrSidewaysPullDoesNotClose() {
        val p = Pull(harness(glide = true))
        p.fromBar(30f)
        assertEquals(0, p.closed)
        p.fromBar(60f, dxDp = 50f)
        assertEquals(0, p.closed)
    }

    @Test fun settingOffNeverCloses() {
        val p = Pull(harness(glide = false, on = false))
        p.fromBar(80f)
        p.fromKey("e", dyDp = 140f)
        assertEquals(0, p.closed)
    }

    @Test fun pullFromALetterClosesOnlyWithGlideOff() {
        val off = Pull(harness(glide = false))
        off.fromKey("e", dyDp = 130f)
        assertEquals(1, off.closed)
        assertEquals("the key typed nothing", "", off.h.text)

        val on = Pull(harness(glide = true))
        on.fromKey("e", dyDp = 130f)
        assertEquals("glide typing on: never from the keys", 0, on.closed)
    }

    @Test fun slowPullFromALetterIsALongPressNotAClose() {
        val p = Pull(harness(glide = false))
        p.fromKey("e", dyDp = 130f, ms = 2000)
        assertEquals(0, p.closed)
    }

    @Test fun spaceAndDeleteNeverClose() {
        val p = Pull(harness(glide = false))
        p.fromKey(type = KeyType.SPACE, dyDp = 130f)
        p.fromKey(type = KeyType.DELETE, dyDp = 130f)
        assertEquals(0, p.closed)
    }

    @Test fun aShortTapStillTypes() {
        val p = Pull(harness(glide = false))
        p.fromKey("e", dyDp = 4f, ms = 60)
        assertEquals(0, p.closed)
        assertEquals("e", p.h.text)
    }
}
