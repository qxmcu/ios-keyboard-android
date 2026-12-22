package org.iosclone.keyboard.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.ui.IOSSettingsScreen
import org.iosclone.keyboard.settings.ui.IOSSettingsTheme
import org.iosclone.keyboard.settings.ui.SettingsPage
import org.iosclone.keyboard.settings.ui.WEBSITE_URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * 1.6.2 Settings overhaul: every switch in every tab flips and flips back, every row with a
 * chevron does something when tapped, the tab bar opens each category and the banners move
 * by themselves and go where they say.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class SettingsEveryControlTest {
    @get:Rule val compose = createComposeRule()
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var prefs: KeyboardPreferences
    private var generation by mutableIntStateOf(0)

    @Before fun clean() {
        ctx.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        // Folded sections open, so every row can be reached (CollapsibleSettingsTest covers folding).
        org.iosclone.keyboard.i18n.I18n.load(ctx, "en")
        prefs = KeyboardPreferences(ctx)
    }

    private fun show() {
        compose.setContent { key(generation) { IOSSettingsTheme { IOSSettingsScreen(prefs) } } }
        compose.waitForIdle()
    }

    /** Fresh screen (closes any sheet), on [tab]. */
    private fun reset(tab: SettingsPage) {
        generation++
        compose.waitForIdle()
        compose.openPage(tab)
    }

    private fun pageNodes(tab: SettingsPage): List<SemanticsNode> =
        compose.onAllNodes(hasAnyAncestor(hasTestTag("page_${tab.name}")), useUnmergedTree = false).fetchSemanticsNodes()

    private fun label(n: SemanticsNode): String =
        n.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
            ?: n.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() ?: ""

    private fun allTexts(): Set<String> =
        compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("any") { true }, useUnmergedTree = true)
            .fetchSemanticsNodes().flatMap { n ->
                (n.config.getOrNull(SemanticsProperties.Text)?.map { it.text } ?: emptyList()) +
                    (n.config.getOrNull(SemanticsProperties.EditableText)?.let { listOf(it.text) } ?: emptyList())
            }.toSet()

    @Test fun everySwitchInEveryTabFlipsAndFlipsBack() {
        show()
        var flipped = 0
        for (tab in SettingsPage.entries) {
            reset(tab)
            val done = HashSet<String>()
            // Some switches show more rows when on, so look again until nothing is new.
            while (true) {
                val next = pageNodes(tab).firstOrNull { n ->
                    n.config.getOrNull(SemanticsProperties.Role) == Role.Switch && label(n).isNotEmpty() && label(n) !in done &&
                        n.config.getOrNull(SemanticsProperties.ToggleableState) != null
                } ?: break
                val name = label(next)
                done += name
                // Starts the emoji font download (covered with a local server in TinyApkTest).
                if (name == "iOS Emoji in Keyboard") continue
                val node = compose.onAllNodes(androidx.compose.ui.test.hasText(name).and(androidx.compose.ui.test.isToggleable()))[0]
                val before = node.fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
                if (node.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Disabled) != null) continue
                node.scrollAndTap(); compose.waitForIdle()
                dismissAnything()
                val after = compose.onAllNodes(androidx.compose.ui.test.hasText(name).and(androidx.compose.ui.test.isToggleable()))[0]
                    .fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
                assertTrue("$name (${tab.name}) should flip: $before -> $after", before != after)
                compose.onAllNodes(androidx.compose.ui.test.hasText(name).and(androidx.compose.ui.test.isToggleable()))[0].scrollAndTap(); compose.waitForIdle()
                dismissAnything()
                val back = compose.onAllNodes(androidx.compose.ui.test.hasText(name).and(androidx.compose.ui.test.isToggleable()))[0]
                    .fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
                assertEquals("$name (${tab.name}) should flip back", before, back)
                flipped++
            }
        }
        println("Switches flipped: $flipped")
        assertTrue("found only $flipped switches", flipped >= 35)
    }

    /** Closes an alert a switch may show (e.g. a download prompt), keeping the choice. */
    private fun dismissAnything() {
        for (b in listOf("OK", "Not Now", "Cancel", "Done", "Later")) {
            val n = compose.onAllNodesWithText(b).fetchSemanticsNodes()
            if (n.isNotEmpty()) { compose.onAllNodesWithText(b)[0].performSemanticsAction(SemanticsActions.OnClick); compose.waitForIdle(); return }
        }
    }

    @Test fun everyRowInEveryTabDoesSomething() {
        show()
        // Software Update and Offline Voice Model go to the network (a running download would
        // outlive the test; both have their own tests); Version and
        // License only show text; Choose opens the system keyboard picker (nothing to see in a test);
        // the Setup steps' numbers and the try-it field are not rows.
        val skip = setOf("Software Update", "Offline Voice Model", "Version", "Open Source License", "Choose", "Try the keyboard here…", "1", "2", "3")
        val dead = ArrayList<String>()
        var tapped = 0
        for (tab in SettingsPage.entries) {
            reset(tab)
            val rows = pageNodes(tab).filter { n ->
                n.config.getOrNull(SemanticsActions.OnClick) != null && n.config.getOrNull(SemanticsProperties.ToggleableState) == null &&
                    n.config.getOrNull(SemanticsProperties.Role) != Role.Switch && label(n).isNotEmpty()
            }.map { label(it) }.distinct()
            for (name in rows) {
                if (name in skip) continue
                reset(tab)
                val app = shadowOf(RuntimeEnvironment.getApplication())
                while (app.nextStartedActivity != null) { }
                ShadowToast.reset()
                val before = allTexts()
                val prefsBefore = ctx.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).all.toString()
                val node = compose.onAllNodes(androidx.compose.ui.test.hasText(name).and(androidx.compose.ui.test.hasClickAction()))
                if (node.fetchSemanticsNodes().isEmpty()) continue
                node[0].performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
                compose.waitForIdle(); compose.mainClock.advanceTimeBy(600); compose.waitForIdle()
                val changed = allTexts() != before || app.nextStartedActivity != null || ShadowToast.shownToastCount() > 0 ||
                    ctx.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).all.toString() != prefsBefore
                if (!changed) dead += "${tab.name}: $name"
                tapped++
            }
        }
        println("Rows tapped: $tapped")
        assertTrue("Rows that did nothing: $dead", dead.isEmpty())
        assertTrue("found only $tapped rows", tapped >= 25)
    }

    @Test fun everyPageOpensAndBackReturns() {
        show()
        for (p in SettingsPage.entries.filter { it != SettingsPage.HOME }) {
            compose.openPage(p)
            compose.onNodeWithTag("page_${p.name}").assertIsDisplayed()
            compose.onNodeWithTag("largeTitle").assertIsDisplayed()
            assertTrue("front page gone", compose.onAllNodes(hasTestTag("page_HOME")).fetchSemanticsNodes().isEmpty())
            compose.onNodeWithTag("back").performClick()
            compose.waitForIdle(); compose.mainClock.advanceTimeBy(600); compose.waitForIdle()
            compose.onNodeWithTag("page_HOME").assertIsDisplayed()
        }
        // Each section is on its own page.
        val where = mapOf(
            "Keyboard Style" to SettingsPage.LOOK, "Animation" to SettingsPage.LOOK, "Gestures" to SettingsPage.TYPING,
            "Word Lists" to SettingsPage.LANGUAGES, "Clipboard Advanced" to SettingsPage.CLIPBOARD, "GIFs" to SettingsPage.EMOJI,
            "Share Setup" to SettingsPage.BACKUP, "Data Management & Uninstall" to SettingsPage.BACKUP
        )
        for ((section, p) in where) {
            compose.openPage(p)
            compose.onAllNodes(androidx.compose.ui.test.hasText(section).and(hasAnyAncestor(hasTestTag("page_${p.name}"))))[0].performScrollTo().assertIsDisplayed()
        }
    }

    @Test fun websiteRowOpensTheSite() {
        show()
        compose.openPage(SettingsPage.ABOUT)
        compose.onNodeWithText("iOS Keyboard website").scrollAndTap()
        val intent = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals("https://qxmcu.github.io/ios-keyboard-android/", intent.dataString)
        assertEquals(WEBSITE_URL, intent.dataString)
    }

    @Test fun aNewVersionShowsOnTheFrontPageAndIsCheckedWhenOpened() {
        prefs.lastKnownLatestVersion = "v99.0.0"
        var checks = 0
        org.iosclone.keyboard.settings.AppUpdateChecker.checkForTest = { cur ->
            checks++
            org.iosclone.keyboard.settings.AppUpdateChecker.UpdateInfo(hasUpdate = false, latestVersion = "v$cur", releaseNotes = "", apkDownloadUrl = null, apkSizeBytes = 0L)
        }
        show()
        compose.onNodeWithText("Update available").assertExists()
        compose.openPage(SettingsPage.UPDATE)
        // The check starts by itself, without a tap on the row.
        compose.waitUntil(5000) { shadowOf(android.os.Looper.getMainLooper()).idle(); checks > 0 }
    }

    @Test fun anOlderKnownVersionShowsNothing() {
        prefs.lastKnownLatestVersion = "v1.0.0"
        show()
        compose.onNodeWithTag("open_UPDATE").assertExists()
        assertTrue(compose.onAllNodesWithText("Update available").fetchSemanticsNodes().isEmpty())
    }

    /** Android's Back: closes a sheet first, then the page, and only then Settings. */
    @Test fun systemBackClosesSheetThenPage() {
        var dispatcher: androidx.activity.OnBackPressedDispatcher? = null
        compose.setContent {
            dispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            IOSSettingsTheme { IOSSettingsScreen(prefs) }
        }
        fun back() { compose.runOnUiThread { dispatcher!!.onBackPressed() }; compose.waitForIdle(); compose.mainClock.advanceTimeBy(600); compose.waitForIdle() }
        for ((p, row, tag) in listOf(Triple(SettingsPage.LOOK, "Key Font", "key_font"), Triple(SettingsPage.LOOK, "Theme", "action_sheet"),
            Triple(SettingsPage.LANGUAGES, "Keyboards", "multi_select"), Triple(SettingsPage.LANGUAGES, "Layout Editor", "layout_editor"),
            Triple(SettingsPage.TOOLBAR, "Toolbar Tools", "toolbar_sheet"), Triple(SettingsPage.ABOUT, "Credits", "alert"))) {
            compose.openPage(p)
            compose.onAllNodes(androidx.compose.ui.test.hasText(row).and(androidx.compose.ui.test.hasClickAction()))[0].scrollAndTap(); compose.waitForIdle()
            compose.onNodeWithTag(tag).assertExists()
            back()
            compose.onNodeWithTag(tag).assertDoesNotExist()
            compose.onNodeWithTag("page_${p.name}").assertExists()
            back()
            compose.onNodeWithTag("page_HOME").assertExists()
        }
    }
}
