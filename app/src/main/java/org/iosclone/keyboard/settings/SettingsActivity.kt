package org.iosclone.keyboard.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import org.iosclone.keyboard.settings.ui.IOSSettingsScreen
import org.iosclone.keyboard.settings.ui.IOSSettingsTheme

/** The glass goes all the way up and down: no coloured status bar, no strip behind the gesture handle. */
internal fun ComponentActivity.drawBehindSystemBars() {
    val clear = android.graphics.Color.TRANSPARENT
    // Before the first frame: the colour of the theme picked in Settings (else the phone's, from the theme).
    when (KeyboardPreferences(this).themeMode) {
        org.iosclone.keyboard.theme.ThemeMode.DARK -> window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF000000.toInt()))
        org.iosclone.keyboard.theme.ThemeMode.LIGHT -> window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFFF0F0F4.toInt()))
        else -> Unit
    }
    enableEdgeToEdge(SystemBarStyle.auto(clear, clear), SystemBarStyle.auto(clear, clear))
    if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
}

class SettingsActivity : ComponentActivity() {

    private lateinit var preferences: KeyboardPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        drawBehindSystemBars()
        preferences = KeyboardPreferences(this)
        org.iosclone.keyboard.view.Motion.fontDir = CustomFonts.dir(this)
        // Before anything writes settings: new install or update (tiny APK, 1.6.0).
        FirstRun.decide(this, preferences)
        preferences.setUpKeyboardLanguageOnce()
        org.iosclone.keyboard.i18n.I18n.init(this)
        FirstRun.restoreAfterUpdate(this, preferences)
        if (intent?.getBooleanExtra("apply_ios_emoji", false) == true) org.iosclone.keyboard.settings.ui.IosEmojiStart.pending = true
        sharedSetupFrom(intent)?.let { org.iosclone.keyboard.settings.ui.SharedSetupStart.pendingCode = it }
        UpdateJobService.sync(this)
        if (preferences.autoUpdateEnabled) requestNotificationPermissionIfNeeded()

        setContent {
            IOSSettingsTheme {
                var setup by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(FirstRun.needsSetup(preferences)) }
                androidx.compose.foundation.layout.Box {
                    IOSSettingsScreen(
                        prefs = preferences,
                        onAutoUpdateChanged = { enabled ->
                            UpdateJobService.sync(this@SettingsActivity)
                            if (enabled) requestNotificationPermissionIfNeeded()
                        }
                    )
                    if (setup) org.iosclone.keyboard.settings.ui.SetupSheet(
                        choices = setupChoices(),
                        onContinue = { v ->
                            setup = false
                            FirstRun.applySetup(this@SettingsActivity, preferences, iosEmoji = v[0], wordLists = false, translate = v[1]) { ok ->
                                if (!ok) android.widget.Toast.makeText(this@SettingsActivity,
                                    org.iosclone.keyboard.i18n.tr("Some downloads didn't finish. They'll retry from Settings."), android.widget.Toast.LENGTH_LONG).show()
                            }
                        },
                        onSkip = {
                            setup = false
                            FirstRun.applySetup(this@SettingsActivity, preferences, iosEmoji = false, wordLists = false, translate = false)
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        // From the keyboard while Settings was open: run the flow now (recreate keeps it simple).
        if (intent.getBooleanExtra("apply_ios_emoji", false)) { org.iosclone.keyboard.settings.ui.IosEmojiStart.pending = true; recreate() }
        sharedSetupFrom(intent)?.let { org.iosclone.keyboard.settings.ui.SharedSetupStart.pendingCode = it; recreate() }
    }

    /** A setup link opened (ioskeyboard://setup?d=…) or a message with one shared to the app. */
    private fun sharedSetupFrom(intent: android.content.Intent?): String? = when (intent?.action) {
        android.content.Intent.ACTION_VIEW -> ShareSetup.findCode(intent.dataString)
        android.content.Intent.ACTION_SEND -> ShareSetup.findCode(intent.getStringExtra(android.content.Intent.EXTRA_TEXT))
        else -> null
    }

    private fun setupChoices(): List<org.iosclone.keyboard.settings.ui.SetupChoice> {
        val mb = org.iosclone.keyboard.i18n.tr("{0} MB download")
        return listOf(
            org.iosclone.keyboard.settings.ui.SetupChoice("iOS Emoji",
                org.iosclone.keyboard.i18n.tr("Apple-style emoji inside the keyboard") + " · " + mb.replace("{0}", Packs.sizeMb(this, Packs.EMOJI_FONT).toString()), true),
            org.iosclone.keyboard.settings.ui.SetupChoice("Translate",
                org.iosclone.keyboard.i18n.tr("On-device translation; each language downloads when you first use it"), false)
        )
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 42)
        }
    }
}
