package org.iosclone.keyboard.ui

import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import org.iosclone.keyboard.settings.FirstRun
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.SettingsActivity
import org.iosclone.keyboard.settings.ui.SettingsStart
import org.iosclone.keyboard.settings.ui.SettingsPage
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Every Settings page, sheet and alert, whole length, dark and light. Written only with
 *   ./gradlew testDebugUnitTest --tests '*SettingsPagesShots*' -Dshowcase.dir=<folder>
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsPagesShots {
    private val ctx get() = org.robolectric.RuntimeEnvironment.getApplication()

    @Before fun fresh() {
        ctx.getSharedPreferences("ios_keyboard_prefs", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        org.iosclone.keyboard.i18n.I18n.load(ctx, "en")
        KeyboardPreferences(ctx).setupV160 = FirstRun.FRESH_DONE
    }
    @After fun done() { SettingsStart.page = null }

    private fun save(name: String, v: View) {
        repeat(8) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
        assertTrue(bmp.width > 0 && bmp.height > 0)
        val dir = System.getProperty("showcase.dir")?.let { File(it).apply { mkdirs() } } ?: return
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun allPages(suffix: String) {
        for (p in SettingsPage.entries) {
            SettingsStart.page = p
            val a = Robolectric.buildActivity(SettingsActivity::class.java).setup()
            save("${p.ordinal.toString().padStart(2, '0')}_${p.name.lowercase()}_$suffix", a.get().window.decorView)
            a.pause().stop().destroy()
        }
    }

    @Test @Config(sdk = [34], qualifiers = "w393dp-h1700dp-night-xhdpi") fun dark() = allPages("dark")
    @Test @Config(sdk = [34], qualifiers = "w393dp-h1700dp-notnight-xhdpi") fun light() = allPages("light")

    /** Phone-sized pictures for the README, and the front page in languages with long words or right to left. */
    private fun readme(suffix: String) {
        for (p in listOf(SettingsPage.HOME, SettingsPage.LOOK, SettingsPage.WRITING, SettingsPage.DICTATION, SettingsPage.SOUND)) {
            SettingsStart.page = p
            KeyboardPreferences(ctx).also { if (p == SettingsPage.WRITING) it.aiProvider = "ollama" }
            val a = Robolectric.buildActivity(SettingsActivity::class.java).setup()
            save("r_${p.name.lowercase()}_$suffix", a.get().window.decorView)
            a.pause().stop().destroy()
        }
        for (lang in listOf("fr", "de", "ar", "ru")) for (p in listOf(SettingsPage.HOME, SettingsPage.TYPING)) {
            KeyboardPreferences(ctx).appLanguage = lang
            org.iosclone.keyboard.i18n.I18n.load(ctx, lang)
            SettingsStart.page = p
            val a = Robolectric.buildActivity(SettingsActivity::class.java).setup()
            save("l_${lang}_${p.name.lowercase()}_$suffix", a.get().window.decorView)
            a.pause().stop().destroy()
        }
    }
    @Test @Config(sdk = [34], qualifiers = "w393dp-h852dp-night-xxhdpi") fun readmeDark() = readme("dark")
    @Test @Config(sdk = [34], qualifiers = "w393dp-h852dp-notnight-xxhdpi") fun readmeLight() = readme("light")
}

/** Every sheet and alert of Settings, and Customize Keys. Written only with -Dshowcase.dir. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsSheetsShots {
    private val ctx get() = org.robolectric.RuntimeEnvironment.getApplication()
    @get:org.junit.Rule val compose = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun save(name: String) {
        compose.waitForIdle()
        repeat(6) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }
        val v = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
        val dir = System.getProperty("showcase.dir")?.let { File(it).apply { mkdirs() } } ?: return
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun all(suffix: String) {
        ctx.getSharedPreferences("ios_keyboard_prefs", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        org.iosclone.keyboard.i18n.I18n.load(ctx, "en")
        val prefs = KeyboardPreferences(ctx).also { it.setupV160 = FirstRun.FRESH_DONE }
        val which = androidx.compose.runtime.mutableIntStateOf(0)
        val extra = androidx.compose.runtime.mutableStateOf<(@androidx.compose.runtime.Composable () -> Unit)?>(null)
        compose.setContent {
            org.iosclone.keyboard.settings.ui.IOSSettingsTheme {
                androidx.compose.foundation.layout.Box {
                    androidx.compose.runtime.key(which.intValue) { org.iosclone.keyboard.settings.ui.IOSSettingsScreen(prefs) }
                    extra.value?.invoke()
                }
            }
        }
        fun tapRow(text: String) {
            val all = compose.onAllNodes(androidx.compose.ui.test.hasText(text).and(androidx.compose.ui.test.hasClickAction()))
            val n = all[all.fetchSemanticsNodes().size - 1]
            try { n.performScrollTo() } catch (_: Throwable) {}
            n.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); compose.waitForIdle()
        }
        val sheets = listOf(
            listOf("theme", SettingsPage.LOOK, "Theme"), listOf("font", SettingsPage.LOOK, "Key Font"), listOf("colours", SettingsPage.LOOK, "Colour Editor"),
            listOf("colour_picker", SettingsPage.LOOK, "Colour Editor", "Keys"),
            listOf("credits", SettingsPage.ABOUT, "Credits"), listOf("keyboards", SettingsPage.LANGUAGES, "Keyboards"), listOf("move_buttons", SettingsPage.KEYS, "Move Buttons"), listOf("layout_editor", SettingsPage.LANGUAGES, "Layout Editor"),
            listOf("downloads", SettingsPage.LANGUAGES, "Downloaded Languages"), listOf("custom_layouts", SettingsPage.KEYS, "Custom Layouts"),
            listOf("layout_text", SettingsPage.KEYS, "Custom Layouts", "123 Page", "Edit"),
            listOf("toolbar", SettingsPage.TOOLBAR, "Toolbar Tools"), listOf("api_key", SettingsPage.WRITING, "Gemini API Key"), listOf("ai", SettingsPage.WRITING, "AI Service"),
            listOf("reset", SettingsPage.BACKUP, "Reset Keyboard Dictionary"), listOf("share", SettingsPage.BACKUP, "Share My Setup"), listOf("replace", SettingsPage.TYPING, "Text Replacement")
        )
        for (s in sheets) {
            which.intValue++; compose.waitForIdle()
            compose.openPage(s[1] as SettingsPage)
            for (row in s.drop(2)) tapRow(row as String)
            save("s_${s[0]}_$suffix")
        }
        which.intValue++; compose.waitForIdle()
        compose.onNode(androidx.compose.ui.test.hasTestTag("settings_search")).performTextInput("glass"); save("s_search_$suffix")
        extra.value = { org.iosclone.keyboard.settings.ui.UpdateSheet(org.iosclone.keyboard.settings.ui.UpdateState.Available("v1.9.0", 21_000_000L, listOf("New Settings", "Faster start")), {}, {}, {}) }
        save("s_update_$suffix")
        extra.value = { org.iosclone.keyboard.settings.ui.SetupSheet(listOf(org.iosclone.keyboard.settings.ui.SetupChoice("iOS Emoji", "Apple-style emoji inside the keyboard · 12 MB download", true),
            org.iosclone.keyboard.settings.ui.SetupChoice("Translate", "On-device translation; each language downloads when you first use it", false)), {}, {}) }
        save("s_setup_$suffix")
        val a = Robolectric.buildActivity(org.iosclone.keyboard.settings.KeyCustomizationActivity::class.java).setup().get()
        repeat(6) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }
        val v = a.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
        System.getProperty("showcase.dir")?.let { d -> File(d, "s_customize_$suffix.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    @Test @Config(sdk = [34], qualifiers = "w393dp-h852dp-night-xhdpi") fun dark() = all("dark")
    @Test @Config(sdk = [34], qualifiers = "w393dp-h852dp-notnight-xhdpi") fun light() = all("light")
}
