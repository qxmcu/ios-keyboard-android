package org.iosclone.keyboard.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.test.junit4.createComposeRule
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.ui.IOSSettingsTheme
import org.iosclone.keyboard.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 1.7.0: Appearance › Theme changes Settings too, right away; Match System follows the phone. */
@RunWith(RobolectricTestRunner::class)
class SettingsThemeTest {
    @get:Rule val compose = createComposeRule()

    private fun check(phoneIsDark: Boolean) {
        val prefs = KeyboardPreferences(RuntimeEnvironment.getApplication()).apply { themeMode = ThemeMode.SYSTEM }
        var dark: Boolean? = null
        compose.setContent { IOSSettingsTheme { dark = isSystemInDarkTheme() } }
        fun pick(m: ThemeMode): Boolean? { compose.runOnUiThread { prefs.themeMode = m; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }; compose.waitForIdle(); return dark }
        compose.waitForIdle()
        assertEquals(phoneIsDark, dark)
        assertEquals(true, pick(ThemeMode.DARK))
        assertEquals(false, pick(ThemeMode.LIGHT))
        assertEquals(phoneIsDark, pick(ThemeMode.SYSTEM))
    }

    @Test @Config(sdk = [34], qualifiers = "notnight") fun lightPhone() = check(false)
    @Test @Config(sdk = [34], qualifiers = "night") fun darkPhone() = check(true)
}
