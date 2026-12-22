package org.iosclone.keyboard.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import org.iosclone.keyboard.settings.ui.SettingsPage

/** Settings is a front page plus one page per topic (1.7.0): opens the page that holds [text] and returns that node. */
fun ComposeContentTestRule.onSomePage(text: String, substring: Boolean = false): SemanticsNodeInteraction {
    waitForIdle()
    if (onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isEmpty()) {
        for (p in SettingsPage.entries) {
            openPage(p)
            if (onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()) break
        }
    }
    return onNodeWithText(text, substring = substring)
}

/** Goes back to the front page if needed, then opens [p] by tapping its row. */
fun ComposeContentTestRule.openPage(p: SettingsPage) {
    fun settle() { waitForIdle(); mainClock.advanceTimeBy(600); waitForIdle() }
    if (onAllNodesWithTag("page_" + p.name).fetchSemanticsNodes().isNotEmpty()) return
    if (onAllNodesWithTag("page_HOME").fetchSemanticsNodes().isEmpty()) {
        onNodeWithTag("back").performSemanticsAction(SemanticsActions.OnClick); settle()
    }
    if (p == SettingsPage.HOME) return
    onNodeWithTag("open_" + p.name).scrollAndTap(); settle()
}

/** Scrolls to the row and taps it through its click action (the page's title bar floats over the top). */
fun SemanticsNodeInteraction.scrollAndTap(): SemanticsNodeInteraction =
    performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
