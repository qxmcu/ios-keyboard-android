package org.iosclone.keyboard.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.service.LiquidGlassPanelDrawable
import org.iosclone.keyboard.settings.FirstRun
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.theme.AppearanceConfig
import org.iosclone.keyboard.theme.AppearanceStore
import org.iosclone.keyboard.theme.ThemeFile
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/** 1.7.0: pick the bar's left and right buttons; the glass top shine is optional. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BarLookTest {
    private val ctx: android.content.Context = ApplicationProvider.getApplicationContext()

    private fun panel(shine: Boolean): Bitmap {
        val d = 2f
        val p = LiquidGlassPanelDrawable(d).apply {
            fillColor = Color.rgb(25, 25, 27)
            highlightColor = 0x4DFFFFFF
            topShine = shine
            setBounds(0, 0, 1080, 400)
        }
        return Bitmap.createBitmap(1080, 400, Bitmap.Config.ARGB_8888).also { p.draw(Canvas(it)) }
    }

    private fun near(a: Int, b: Int, tol: Int) =
        abs(Color.red(a) - Color.red(b)) <= tol && abs(Color.green(a) - Color.green(b)) <= tol && abs(Color.blue(a) - Color.blue(b)) <= tol

    @Test fun barIsFlatWithoutTheShine() {
        val d = 2f
        val flat = panel(false)
        assertTrue(near(flat.getPixel(540, (20 * d).toInt()), flat.getPixel(540, (150 * d).toInt()), 2))
        val shiny = panel(true)
        assertTrue("the shine lightens the top",
            Color.red(shiny.getPixel(540, (20 * d).toInt())) - Color.red(flat.getPixel(540, (20 * d).toInt())) >= 20)
    }

    @Test fun shineSettingRoundTrips() {
        val store = AppearanceStore(ctx)
        assertFalse("off by default", store.load().glassTopShine)
        store.save(store.load().copy(glassTopShine = true))
        assertTrue(store.load().glassTopShine)
        val json = ThemeFile.export(AppearanceConfig(glassTopShine = true), "dark", false)
        assertTrue(ThemeFile.import(json, AppearanceConfig())!!.config.glassTopShine)
        // A theme file without the key keeps the current value.
        assertTrue(ThemeFile.import("{}", AppearanceConfig(glassTopShine = true))?.config?.glassTopShine ?: true)
    }

    @Test fun migrationMapsTheOldSwitches() {
        val prefs = KeyboardPreferences(ctx)
        prefs.writingToolsEnabled = false; prefs.showClipboardButton = true
        FirstRun.migrateBarButtons(prefs)
        assertEquals("none", prefs.barLeftButton)
        assertEquals("clipboard", prefs.barRightButton)
        // Written once: later runs leave the choice alone.
        prefs.barLeftButton = "emoji"
        FirstRun.migrateBarButtons(prefs)
        assertEquals("emoji", prefs.barLeftButton)
    }

    @Test fun leftEmojiOpensTheEmojiPage() {
        val h = TypingHarness { barLeftButton = "emoji"; barRightButton = "clipboard" }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        assertEquals("emoji" to "clipboard", h.service.barButtonsForTest())
        val (l, _) = h.strip.barButtonRectsForTest()
        h.strip.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, l.centerX(), l.centerY(), 0))
        h.strip.dispatchTouchEvent(MotionEvent.obtain(0, 40, MotionEvent.ACTION_UP, l.centerX(), l.centerY(), 0))
        h.idle(300)
        assertEquals(android.view.View.VISIBLE, h.service.emojiPickerForTest()?.visibility)
    }

    @Test fun noneLeavesRoomForTheWords() {
        val h = TypingHarness { barLeftButton = "none"; barRightButton = "none" }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        val (l, r) = h.strip.barButtonRectsForTest()
        assertTrue(l.isEmpty && r.isEmpty)
        assertFalse(h.strip.showOrb)
    }

    @Test fun writingToolsOffHidesTheOrbButKeepsTheChoice() {
        val h = TypingHarness { barLeftButton = "writing_tools"; barRightButton = "clipboard"; writingToolsEnabled = false }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        assertFalse(h.strip.showOrb)
        assertEquals("writing_tools", h.prefs.barLeftButton)
    }

    @Test fun oldClipboardSwitchStillWorks() {
        val prefs = KeyboardPreferences(ctx)
        prefs.barRightButton = "clipboard"
        prefs.showClipboardButton = false
        assertEquals("none", prefs.barRightButton)
        prefs.showClipboardButton = true
        assertEquals("clipboard", prefs.barRightButton)
    }
}
