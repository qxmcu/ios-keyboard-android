package org.iosclone.keyboard.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.theme.ThemeColors
import org.iosclone.keyboard.theme.ThemeElements
import org.iosclone.keyboard.view.SuggestionStripView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.7.0 Colour Editor: Prediction Bar and Bar Below Keys colours (see-through by default). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BarColoursTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun render(v: View, w: Int, h: Int): Bitmap {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
    }

    @Test fun predictionBarColourFillsTheStrip() {
        val strip = SuggestionStripView(ctx)
        strip.applyTheme(ThemeColors.Dark)
        assertEquals("see-through by default", 0, Color.alpha(render(strip, 1080, 130).getPixel(540, 120)))
        strip.applyTheme(ThemeElements.applyAll(ThemeColors.Dark, mapOf("suggestionStripBackground" to 0xFF3A3A3C.toInt())))
        val bmp = render(strip, 1080, 130)
        assertEquals(0xFF3A3A3C.toInt(), bmp.getPixel(540, 120))
        assertEquals("top corners are rounded", 0, Color.alpha(bmp.getPixel(1, 1)))
    }

    @Test fun barBelowKeysColourFillsTheBar() {
        val h = TypingHarness { keysBelowKeyboard = true }
        val kv = h.keyboard
        val area = kv.layout!!.barArea
        assertFalse(area.isEmpty)
        val x = (area.centerX()).toInt(); val y = (area.bottom - 4).toInt()
        val before = render(kv, kv.width, kv.height).getPixel(x, y)
        kv.applyTheme(ThemeElements.applyAll(ThemeColors.Dark, mapOf("bottomBarBackground" to 0xFFFF0000.toInt())))
        val after = render(kv, kv.width, kv.height).getPixel(x, y)
        assertNotEquals(before, after)
        assertEquals(0xFFFF0000.toInt(), after)
    }

    @Test fun barColoursAreEditorItemsAndRoundTrip() {
        assertTrue(ThemeElements.ALL.any { it.id == "suggestionStripBackground" })
        assertTrue(ThemeElements.ALL.any { it.id == "bottomBarBackground" })
        val parsed = ThemeElements.parse("""{"suggestionStripBackground":${0xFF101010.toInt()},"bottomBarBackground":${0xFF202020.toInt()}}""")
        assertEquals(0xFF101010.toInt(), parsed["suggestionStripBackground"])
        assertEquals(0xFF202020.toInt(), parsed["bottomBarBackground"])
    }
}
