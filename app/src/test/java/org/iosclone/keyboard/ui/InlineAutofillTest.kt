package org.iosclone.keyboard.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.iosclone.keyboard.layout.KeyboardMode
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Password-manager accounts in the bar. Robolectric can't make real inline suggestions,
 * so plain views stand in for the provider's chips.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InlineAutofillTest {

    private fun chip(h: TypingHarness, text: String, wDp: Int) = TextView(h.activity).apply {
        this.text = text
        layoutParams = ViewGroup.LayoutParams((wDp * h.root.resources.displayMetrics.density).toInt(), (36 * h.root.resources.displayMetrics.density).toInt())
    }

    private fun harness() = TypingHarness().also { it.service.onModeChange(KeyboardMode.LOWERCASE); it.settle() }

    @Test fun accountsCoverThePredictions() {
        val h = harness()
        h.tapType("hel"); h.settle()
        val bar = h.service.autofillBarForTest()!!
        bar.setChips(listOf(chip(h, "jo@example.com", 150), chip(h, "work", 100)), listOf(chip(h, "P", 32)), 36)
        h.settle()
        assertEquals(View.VISIBLE, bar.visibility)
        assertTrue(h.strip.autofillActive)
        assertEquals("bar covers the strip", h.strip.width, bar.width)
        // The pinned icon sits at the right end.
        val pinned = bar.getChildAt(2) as ViewGroup
        assertTrue(pinned.right >= bar.width - (12 * h.root.resources.displayMetrics.density))
    }

    @Test fun pinnedIconAloneKeepsThePredictions() {
        val h = harness()
        h.tapType("hel"); h.settle()
        val bar = h.service.autofillBarForTest()!!
        bar.setChips(emptyList(), listOf(chip(h, "P", 32)), 36)
        h.settle()
        assertEquals(View.VISIBLE, bar.visibility)
        assertFalse(h.strip.autofillActive)
        assertTrue("narrow, at the end", bar.width < h.strip.width / 4)
        assertEquals(h.strip.width, bar.right)
        assertTrue(h.strip.reservedRight > 0)
        assertTrue(h.suggestions.any { it.isNotBlank() })
    }

    @Test fun accentBarHidesAutofillAndBringsItBack() {
        val h = harness()
        val bar = h.service.autofillBarForTest()!!
        bar.setChips(listOf(chip(h, "jo@example.com", 150)), emptyList(), 36)
        h.settle()
        assertEquals(View.VISIBLE, bar.visibility)
        h.strip.showAccentBar(listOf("é", "è"), 0)
        assertEquals(View.GONE, bar.visibility)
        assertFalse(h.strip.autofillActive)
        h.strip.showAccentBar(null, -1)
        assertEquals(View.VISIBLE, bar.visibility)
        assertTrue(h.strip.autofillActive)
    }

    @Test fun clearedWhenTheKeyboardCloses() {
        val h = harness()
        val bar = h.service.autofillBarForTest()!!
        bar.setChips(listOf(chip(h, "jo@example.com", 150)), emptyList(), 36)
        h.service.onFinishInputView(true)
        assertEquals(View.GONE, bar.visibility)
        assertFalse(bar.hasAccounts)
        assertFalse(h.strip.autofillActive)
    }

    @Test fun pasteChipSitsBesideAccounts() {
        val h = harness()
        val bar = h.service.autofillBarForTest()!!
        bar.setChips(listOf(chip(h, "jo@example.com", 150)), emptyList(), 36)
        val cm = h.service.getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText("t", "482913")); h.idle(100); h.settle()
        val paste = bar.getChildAt(0) as TextView
        assertEquals(View.VISIBLE, paste.visibility)
        assertEquals("Paste code 482913", paste.text.toString())
        assertTrue(paste.performClick())
        assertEquals("482913", h.text)
        assertEquals(View.GONE, paste.visibility)
    }
}
