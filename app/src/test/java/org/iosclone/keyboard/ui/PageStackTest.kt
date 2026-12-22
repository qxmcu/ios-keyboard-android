package org.iosclone.keyboard.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import org.iosclone.keyboard.settings.ui.PageStack
import org.iosclone.keyboard.settings.ui.SettingsPage
import org.iosclone.keyboard.view.Motion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.7.0: pages in Settings slide over each other like on iOS. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class PageStackTest {
    @get:Rule val compose = createComposeRule()
    private var page by mutableStateOf(SettingsPage.HOME)
    private var homeBuilt = 0
    @After fun motionBack() = Motion.apply("normal", "system")

    private fun start() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            PageStack(page, { page = SettingsPage.HOME },
                home = { androidx.compose.runtime.remember { homeBuilt++ }; Box(Modifier.fillMaxSize().testTag("home")) },
                detail = { Box(Modifier.fillMaxSize().testTag(it.name)) })
        }
        compose.mainClock.advanceTimeByFrame()
    }
    private fun x(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().positionInRoot.x
    private fun there(tag: String) = compose.onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    private fun go(p: SettingsPage) { compose.runOnUiThread { page = p; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() } }

    @Test fun push_slidesInFromTheRight_withoutJumps_andPopReturns() {
        start()
        val w = compose.onNodeWithTag("home").fetchSemanticsNode().size.width
        go(SettingsPage.LOOK)
        var last = w.toFloat() + 1; var moving = 0
        repeat(45) {
            compose.mainClock.advanceTimeByFrame()
            if (there("LOOK")) { val now = x("LOOK"); assertTrue("never backwards: $last → $now", now <= last + 0.5f); if (now < last && now > 0) moving++; last = now
                if (there("home") && now in 1f..w - 1f) assertTrue(x("home") <= 0f) }
        }
        assertEquals(0f, last, 0.5f)
        assertTrue("a slide, not a jump ($moving frames)", moving > 15)
        assertTrue("the covered page is out of reach", !there("home"))
        go(SettingsPage.HOME)
        compose.mainClock.advanceTimeBy(100)
        assertTrue("still sliding away", there("LOOK") && x("LOOK") > 0f)
        compose.mainClock.advanceTimeBy(600)
        assertTrue(!there("LOOK")); compose.onNodeWithTag("home").assertIsDisplayed(); assertEquals(0f, x("home"), 0.5f)
        assertEquals("the front page is built once", 1, homeBuilt)
    }

    @Test fun anotherPageWhileOneIsLeaving() {
        start()
        go(SettingsPage.LOOK); compose.mainClock.advanceTimeBy(700)
        go(SettingsPage.HOME); compose.mainClock.advanceTimeBy(120)
        go(SettingsPage.KEYS); compose.mainClock.advanceTimeBy(700)
        assertTrue(there("KEYS") && !there("LOOK")); assertEquals(0f, x("KEYS"), 0.5f)
    }

    @Test fun animationsOff_isInstant() {
        Motion.apply("off", "system")
        start()
        go(SettingsPage.LOOK); repeat(3) { compose.mainClock.advanceTimeByFrame() }
        assertEquals(0f, x("LOOK"), 0.5f)
        go(SettingsPage.HOME); repeat(3) { compose.mainClock.advanceTimeByFrame() }
        assertTrue(there("home") && !there("LOOK"))
    }
}
