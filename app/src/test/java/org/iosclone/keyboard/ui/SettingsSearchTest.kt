package org.iosclone.keyboard.ui

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.ui.IOSSettingsScreen
import org.iosclone.keyboard.settings.ui.IOSSettingsTheme
import org.iosclone.keyboard.settings.ui.SETTINGS_INDEX
import org.iosclone.keyboard.settings.ui.SettingsPage
import org.iosclone.keyboard.settings.ui.searchSettings
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 1.7.0: Settings search finds rows in every tab and opens them, folded sections included. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class SettingsSearchTest {
    @get:Rule val compose = createComposeRule()
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    private fun show() {
        ctx.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        org.iosclone.keyboard.i18n.I18n.load(ctx, "en")
        val prefs = KeyboardPreferences(ctx)
        compose.setContent { IOSSettingsTheme { IOSSettingsScreen(prefs) } }
        compose.waitForIdle()
    }

    /** Rows that only show in some setups (a language, a service or a look turned on). */
    private val conditional = setOf("Keys", "Gentle correction (PT-BR)", "Server Address", "Model", "API Key", "Gemini Model", "Gemini API Key",
        "Region", "Notification Access", "Typing Method", "Tone Placement", "English Words Stay as Typed", "Persian Digits",
        "Glass Transparency", "Tint Strength", "Blur Behind Keyboard", "Shine at the Top", "Custom Look", "Key Tint Strength",
        "Background Tint Strength", "Liquid Glass Keys", "Customize Individual Keys", "Content Rating", "Test Key",
        "Floating Width", "Landscape Side Padding", "Pulse Length", "Animation Speed", "Sound", "Sound Volume", "Haptic Intensity",
        "Vibration Pattern", "Picture Dimming", "Landscape Picture", "High-Accuracy Model", "Offline Voice Model", "Engine",
        "Dictation Commands", "🌐  App Language", "Automatic Width", "Horizontal Position", "Language switch key", "GIF Service", "Translate From", "Translate To", "Translate Button", "Download on Wi-Fi Only", "Show Swipe Trail",
        "Hide System Buttons", "Kazakh Letter Row", "Test Connection", "Custom Headers", "Temperature", "Maximum Output Tokens",
        "Reasoning Effort", "Provider JSON Fields", "Connect Timeout", "Read Timeout")

    @Test fun indexMatchesTheScreens() {
        show()
        val missing = ArrayList<String>()
        for (t in SettingsPage.entries.filter { it != SettingsPage.HOME }) {
            compose.openPage(t)
            for (e in SETTINGS_INDEX.filter { it.page == t && it.title !in conditional })
                if (compose.onAllNodesWithText(e.title).fetchSemanticsNodes().isEmpty()) missing += "${t.name}: ${e.title}"
        }
        assertTrue("index rows not on their tab (run tools/settings_index.py): $missing", missing.isEmpty())
        assertTrue(SETTINGS_INDEX.size >= 120)
    }

    @Test fun searchFindsAndOpensARow() {
        show()
        assertEquals("Keep Up To", searchSettings("keep up").first().title)
        assertTrue(searchSettings("haptic").any { it.title == "Haptic Feedback" })
        compose.onNodeWithTag("settings_search").performTextInput("keep up")
        compose.waitForIdle()
        compose.onNodeWithText("Clipboard › Clipboard Advanced").assertExists()
        compose.onNodeWithText("Keep Up To").scrollAndTap()
        compose.waitForIdle(); compose.mainClock.advanceTimeBy(600); compose.waitForIdle()
        compose.onNodeWithTag("page_CLIPBOARD").assertExists()
        compose.mainClock.advanceTimeBy(2000); compose.waitForIdle()
        compose.onNodeWithText("Keep Up To").assertIsDisplayed()
        compose.onNodeWithText("Clipboard › Clipboard Advanced").assertDoesNotExist()
    }

    @Test fun nothingFoundSaysSo() {
        show()
        compose.onNodeWithTag("settings_search").performTextInput("zzqx")
        compose.waitForIdle()
        compose.onNodeWithTag("settings_search_none").assertExists()
        compose.onNodeWithTag("settings_search_clear").performClick(); compose.waitForIdle()
        compose.onNodeWithTag("settings_search_none").assertDoesNotExist()
    }
}
