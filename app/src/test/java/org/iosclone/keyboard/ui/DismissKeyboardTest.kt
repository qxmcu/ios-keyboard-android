package org.iosclone.keyboard.ui

import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.theme.ThemeColors
import org.iosclone.keyboard.view.DismissibleKeyboardFrame
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class DismissKeyboardTest {
    private lateinit var scene: KeyboardScene
    private lateinit var frame: DismissibleKeyboardFrame
    private var hides = 0

    @Before fun setUp() {
        scene = KeyboardScene(ApplicationProvider.getApplicationContext(), ThemeColors.Light,
            KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE))
        scene.keyboard.preferences.keyPopupsEnabled = false
        scene.layoutAt(1179)
        scene.root.removeView(scene.panel)
        frame = DismissibleKeyboardFrame(scene.context) { hides++ }.apply {
            strip = scene.strip
            keys = scene.keyboard
            addView(scene.panel)
            fun exact(n: Int) = View.MeasureSpec.makeMeasureSpec(n, View.MeasureSpec.EXACTLY)
            measure(exact(scene.root.width), exact(scene.root.height))
            layout(0, 0, measuredWidth, measuredHeight)
        }
    }

    private fun gesture(key: String?, vararg offsets: Pair<Int, Int>) {
        val (x, y) = if (key == null) frame.width / 2f to scene.strip.height / 2f
            else scene.keyCenter(key).let { it.first to (it.second + scene.keyboard.top) }
        var t = 0L
        fun send(action: Int, offset: Pair<Int, Int>) {
            val e = MotionEvent.obtain(0, t, action, x + offset.first * scene.d,
                scene.panel.top + y + offset.second * scene.d, 0)
            frame.dispatchTouchEvent(e)
            e.recycle()
            t += 25
        }
        send(MotionEvent.ACTION_DOWN, 0 to 0)
        offsets.forEach { send(MotionEvent.ACTION_MOVE, it) }
        send(MotionEvent.ACTION_UP, offsets.lastOrNull() ?: (0 to 0))
    }

    @Test fun emptyStripAndQuickPasteBothAllowDismissal() {
        gesture(null, 3 to 52)
        scene.strip.showQuickPaste("https://example.org")
        scene.strip.onQuickPasteSelected = { fail("drag must not paste") }
        gesture(null, 2 to 60)
        assertEquals(2, hides)
    }

    @Test fun straightPullCancelsTypingButNextTapWorks() {
        gesture("e", 1 to 50, 3 to 110, 4 to 142)
        assertEquals(1, hides)
        assertFalse(scene.listener.events.any { it.startsWith("text:") || it.startsWith("glide") })
        gesture("a")
        assertTrue(scene.listener.events.contains("text:a"))
    }

    @Test fun horizontalSwipeShortSlideAndSpaceAreNotDismissals() {
        var undo = 0
        scene.strip.onSwipe = { undo = it }
        gesture(null, -80 to 4)
        assertEquals(-1, undo)
        gesture("q", 0 to 14)
        gesture("e", 65 to 3, 2 to 111)
        gesture("space", 0 to 115)
        assertEquals(0, hides)
    }

    @Test fun outsideNotificationsAreLimitedToTheEditorWithThePastedLink() {
        val h = TypingHarness()
        fun watching() = h.service.window.window!!.attributes.flags and
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH != 0
        fun paste(text: String) {
            h.service.getSystemService(android.content.ClipboardManager::class.java)
                .setPrimaryClip(android.content.ClipData.newPlainText("test", text))
            h.idle(50)
            h.strip.onQuickPasteSelected!!.invoke()
        }
        paste("ordinary text")
        assertFalse(watching())
        paste("https://example.org")
        assertTrue(watching())
        h.service.onStartInput(h.info, false)
        assertFalse(watching())
    }
}
