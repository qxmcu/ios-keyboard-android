package org.iosclone.keyboard.ui

import android.graphics.drawable.LayerDrawable
import org.iosclone.keyboard.theme.AppearanceConfig
import org.iosclone.keyboard.theme.AppearanceStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.7.0 (Reddit): with blur on, the strip under the keys gets the keyboard colour, not black. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
@Suppress("DEPRECATION")
class BlurGapTest {
    @Test fun blurBackgroundKeepsTheBottomFill() {
        val h = TypingHarness()
        val s = h.service
        s.crossWindowBlurForTest = true
        AppearanceStore(s).save(AppearanceConfig(glassBackground = true, glassBlur = true))
        h.idle(300); h.settle()
        assertTrue("blur mode", s.blurModeForTest() == "window")
        val bg = s.windowBackgroundForTest()
        assertTrue("layered background, got $bg", bg is LayerDrawable)
        val layers = bg as LayerDrawable
        assertSame("bottom fill drawn on top of the blur shape", s.bottomGapDrawableForTest(), layers.getDrawable(layers.numberOfLayers - 1))
    }

    /** 1.7.0: the strip is the keyboard's own colour, painted once (two coats of glass read darker). */
    @Test fun theStripMatchesTheKeys() {
        val h = TypingHarness()
        val s = h.service
        val config = AppearanceStore(s)
        for (blur in listOf(false, true)) {
            s.crossWindowBlurForTest = blur
            config.save(AppearanceConfig(glassBackground = true, glassBlur = true))
            h.idle(300); h.settle()
            assertEquals("blur $blur", s.panelFillForTest(), s.bottomGapColorForTest())
        }
        s.navAreaForTest(true)
        assertEquals("filled already, so no second coat", 0, s.window!!.window!!.navigationBarColor)
        s.navAreaForTest(false)
        assertEquals("drawn by the system, so tinted", s.panelFillForTest(), s.window!!.window!!.navigationBarColor)
        config.save(AppearanceConfig(glassBackground = false)); h.idle(300); h.settle()
        s.navAreaForTest(true)
        assertEquals("solid keyboards stay opaque", 255, s.window!!.window!!.navigationBarColor ushr 24)
    }

    @Test fun noBlurUsesThePlainFill() {
        val h = TypingHarness()
        assertSame(h.service.bottomGapDrawableForTest(), h.service.windowBackgroundForTest())
    }
}
