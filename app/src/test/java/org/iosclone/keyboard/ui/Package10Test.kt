package org.iosclone.keyboard.ui

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.settings.ui.SettingsPage
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.ui.IOSSettingsScreen
import org.iosclone.keyboard.settings.ui.IOSSettingsTheme
import org.iosclone.keyboard.view.IOSContextMenu
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.7.0 package 10: folding settings, hold-and-slide menus, English (UK). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Package10Test {
    @get:Rule val compose = createComposeRule()
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    /** Every group of a page is open: nothing to unfold before you can find a setting. */
    @Test fun nothingIsHiddenBehindAFold() {
        ctx.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        org.iosclone.keyboard.i18n.I18n.load(ctx, "en")
        val prefs = KeyboardPreferences(ctx)
        compose.setContent { IOSSettingsTheme { IOSSettingsScreen(prefs) } }
        compose.waitForIdle()
        for ((page, rows) in listOf(
            SettingsPage.KEYS to listOf("Symbol Hints", "Dedicated Number Row"),
            SettingsPage.TYPING to listOf("Auto-Correction", "Swipe to Undo and Redo", "Remap Keys"),
            SettingsPage.CLIPBOARD to listOf("Clipboard History", "Keep Up To"),
            SettingsPage.LOOK to listOf("Liquid Glass", "Shine at the Top", "Colour Editor"),
        )) {
            compose.openPage(page)
            for (r in rows) compose.onNodeWithText(r).assertExists()
        }
    }

    /** 10b.4: with Period Key on, holding . and sliding along the accent bar still picks a mark. */
    @Test fun periodKeyHoldAndSlideStillPicks() {
        val h = TypingHarness { showPeriodKey = true }
        val dot = h.keyboard.layout!!.rows.flatten().first { it.label == "." && it.code == 46 }
        h.tapKey(dot)
        assertEquals(".", h.text)
        h.service.onDelete(); h.settle()
        assertEquals("", h.text)
        h.gesture(dot, listOf(10f to 0f, 25f to 0f, 40f to 0f), holdMs = 700)
        h.settle()
        println("period slide typed: '${h.text}'")
        assertEquals(1, h.text.length)
        assertTrue(h.text in org.iosclone.keyboard.layout.KeyboardLayoutFactory.PERIOD_PUNCT)
        assertNotEquals("sliding picks another mark, not the dot", ".", h.text)
        assertFalse(h.text[0].isLetterOrDigit())
    }

    @Test fun englishUkPutsPoundOnTheNumberPage() {
        fun keys(region: String, mode: KeyboardMode) = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, mode, region = region).rows.flatten()
        val us = keys("", KeyboardMode.NUMERIC).first { it.label == "$" }
        assertEquals("€", us.accents.first())
        val gb = keys("gb", KeyboardMode.NUMERIC)
        assertTrue(gb.none { it.label == "$" })
        assertEquals("$", gb.first { it.label == "£" }.accents.first())
        val sym = keys("gb", KeyboardMode.SYMBOL).map { it.label }
        assertTrue("$" in sym && "£" !in sym)
        // Only English: other keyboards ignore the region.
        assertTrue(KeyboardLayoutFactory.createLayout(LanguageLayout.SPANISH, KeyboardMode.NUMERIC, region = "gb").rows.flatten().any { it.label == "$" })
        // In the keyboard: the setting picks it.
        val h = TypingHarness { englishRegion = "gb" }
        h.service.onModeChange(KeyboardMode.NUMERIC); h.settle()
        assertTrue(h.keyboard.layout!!.rows.flatten().any { it.label == "£" })
    }

    @Test fun holdOnGlobeSlideAndLiftPicksTheItem() {
        IOSContextMenu.dismissAll()
        val h = TypingHarness { enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.SPANISH) }
        val kv = h.keyboard
        h.service.onGlobeLongPress(android.graphics.RectF(20f, kv.height - 60f, 120f, kv.height - 10f)); h.settle()
        val menu = kv.menuDrag!!
        assertTrue(menu.isShowing)
        val views = menu.targetViewsForTest()
        val spanishRow = views[menu.titlesForTest().indexOfFirst { it.startsWith("Spanish") }]
        val loc = IntArray(2); spanishRow.getLocationOnScreen(loc)
        assertTrue(menu.highlightAt(loc[0] + 5f, loc[1] + 5f))
        assertEquals(menu.titlesForTest().indexOfFirst { it.startsWith("Spanish") }, menu.highlightedIndexForTest())
        assertTrue(menu.commitHighlighted()); h.settle()
        assertFalse(menu.isShowing)
        assertEquals(LanguageLayout.SPANISH, KeyboardPreferences(ctx).activeLanguage)
    }
}
