package org.iosclone.keyboard.settings.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import org.iosclone.keyboard.R
import org.iosclone.keyboard.i18n.tr

/**
 * Settings is laid out like iOS Settings: a front page of grouped rows, each opening its own
 * page that slides in with a round glass Back button.
 */
enum class SettingsPage(val label: String, @DrawableRes val icon: Int) {
    HOME("Settings", R.drawable.ic_set_keys),
    LOOK("Appearance", R.drawable.ic_set_look),
    SIZE("Size & Position", R.drawable.ic_set_size),
    SOUND("Key Sounds & Haptics", R.drawable.ic_set_sound),
    TYPING("Typing & Autocorrect", R.drawable.ic_set_typing),
    KEYS("Keys & Popups", R.drawable.ic_set_keys),
    WRITING("Writing Tools", R.drawable.ic_set_writing),
    DICTATION("Dictation", R.drawable.ic_set_mic),
    LANGUAGES("Languages & Layouts", R.drawable.ic_set_languages),
    TRANSLATE("Translate", R.drawable.ic_set_translate),
    CLIPBOARD("Clipboard", R.drawable.ic_set_clipboard),
    TOOLBAR("Toolbar", R.drawable.ic_set_tools),
    EMOJI("Emoji & GIFs", R.drawable.ic_set_emoji),
    PRIVACY("Privacy", R.drawable.ic_set_privacy),
    BACKUP("Backup & Sharing", R.drawable.ic_set_backup),
    UPDATE("Software Update", R.drawable.ic_set_update),
    ABOUT("About", R.drawable.ic_set_about);
}

/** The front page's cards, in order. App Language joins the last one. */
val HOME_GROUPS: List<List<SettingsPage>> = listOf(
    listOf(SettingsPage.LOOK, SettingsPage.SIZE, SettingsPage.SOUND),
    listOf(SettingsPage.TYPING, SettingsPage.KEYS, SettingsPage.WRITING, SettingsPage.DICTATION),
    listOf(SettingsPage.LANGUAGES, SettingsPage.TRANSLATE),
    listOf(SettingsPage.CLIPBOARD, SettingsPage.TOOLBAR, SettingsPage.EMOJI),
    listOf(SettingsPage.PRIVACY, SettingsPage.BACKUP, SettingsPage.UPDATE, SettingsPage.ABOUT)
)

/** The page Settings opens on next (screenshots, links); used once. */
object SettingsStart { @Volatile var page: SettingsPage? = null }

/** The title of the page being shown: a section with the same name doesn't repeat it. */
val LocalPageTitle = staticCompositionLocalOf<String?> { null }

/**
 * One page: the soft backdrop, a large title that gives way to a small one as you scroll,
 * and the round Back button floating above a fading edge.
 */
@Composable
fun GlassPage(title: String, scroll: ScrollState, tag: String, onBack: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    val dark = isSystemInDarkTheme()
    val edge = with(LocalDensity.current) { 44.dp.toPx() }
    val collapsed by remember(scroll) { derivedStateOf { scroll.value > edge } }
    val small by animateFloatAsState(if (collapsed) 1f else 0f, tween(200), label = "smallTitle")
    Box(Modifier.fillMaxSize()) {
        GlassBackdrop(dark)
        CompositionLocalProvider(LocalPageTitle provides title) {
            Column(
                Modifier.fillMaxSize().imePadding().verticalScroll(scroll).statusBarsPadding().testTag(tag),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                    Spacer(Modifier.height(if (onBack != null) 60.dp else 18.dp))
                    Text(
                        tr(title), fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.024).em, lineHeight = 1.15.em, color = iosText(dark),
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp).testTag("largeTitle")
                    )
                    content()
                    Spacer(Modifier.navigationBarsPadding().height(44.dp))
                }
            }
        }
        val bg = if (dark) Color.Black else Color(0xFFF0F0F4)
        Box(Modifier.fillMaxWidth()) {
            Box(Modifier.matchParentSize().alpha(small).background(Brush.verticalGradient(0f to bg, 0.78f to bg.copy(alpha = 0.97f), 1f to bg.copy(alpha = 0f))))
            Box(Modifier.fillMaxWidth().statusBarsPadding().padding(bottom = 18.dp).height(60.dp)) {
                if (onBack != null) GlassIconButton(
                    R.drawable.ic_set_back, "Back", onBack, size = 44.dp,
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 14.dp).testTag("back")
                )
                if (small > 0f) Text(
                    tr(title), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = iosText(dark), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 66.dp).alpha(small).testTag("smallTitle")
                )
            }
        }
    }
}

/** A graphite glass tile with a white symbol, in front of the front page's rows. */
@Composable
fun GlassTile(@DrawableRes icon: Int, size: Dp = 32.dp) {
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(size * 0.29f)
    Box(
        Modifier.size(size)
            .shadow(if (dark) 0.dp else 2.dp, shape, ambientColor = Color(0x33000000), spotColor = Color(0x40000000))
            .clip(shape)
            .background(Brush.verticalGradient(if (dark) listOf(Color(0xFF5A5A61), Color(0xFF37373C)) else listOf(Color(0xFF6A6A71), Color(0xFF38383D))))
            .border(0.7.dp, Brush.verticalGradient(listOf(Color(0x66FFFFFF), Color(0x0AFFFFFF))), shape),
        contentAlignment = Alignment.Center
    ) { Icon(painterResource(icon), null, tint = Color.White, modifier = Modifier.size(size * 0.6f)) }
}

/** A front-page row: tile, name, current value, chevron. */
@Composable
fun GlassNavRow(@DrawableRes icon: Int, title: String, value: String? = null, tag: String, showDivider: Boolean, onClick: () -> Unit) {
    val dark = isSystemInDarkTheme()
    Column(Modifier.fillMaxWidth().testTag(tag).glassRowClick(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 14.dp, end = 14.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassTile(icon)
            Text(tr(title), fontSize = 17.sp, color = iosText(dark), modifier = Modifier.weight(1f).padding(start = 14.dp, end = 8.dp))
            if (value != null) Text(tr(value), fontSize = 16.sp, color = iosSecondary(dark), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp).padding(end = 4.dp))
            RowChevron()
        }
        if (showDivider) GlassDivider(60.dp)
    }
}

@Composable
fun RowChevron() {
    val dark = isSystemInDarkTheme()
    Icon(painterResource(R.drawable.ic_set_chevron), null, tint = iosSecondary(dark).copy(alpha = 0.6f), modifier = Modifier.size(17.dp))
}
