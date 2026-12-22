package org.iosclone.keyboard.settings.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.res.painterResource
import org.iosclone.keyboard.R
import org.iosclone.keyboard.i18n.tr

/** Rows of Settings matching [query] (title or section, in English or the app language). */
fun searchSettings(query: String): List<SettingsEntry> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return emptyList()
    fun has(s: String) = s.lowercase().contains(q) || tr(s).lowercase().contains(q)
    val byTitle = SETTINGS_INDEX.filter { has(it.title) }
    val bySection = SETTINGS_INDEX.filter { it !in byTitle && has(it.section) }
    return byTitle + bySection
}

/** The iOS search field at the top of Settings. */
@Composable
fun SettingsSearchField(query: String, side: androidx.compose.ui.unit.Dp = 16.dp, onChange: (String) -> Unit) {
    val dark = isSystemInDarkTheme()
    val hint = iosSecondary(dark)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = side, vertical = 4.dp)
            .glassButtonFace(dark, RoundedCornerShape(50)).padding(start = 14.dp, end = 8.dp).heightIn(min = 46.dp)
    ) {
        Icon(painterResource(R.drawable.ic_set_search), contentDescription = null, tint = hint, modifier = Modifier.size(19.dp))
        Box(Modifier.weight(1f).padding(horizontal = 9.dp)) {
            if (query.isEmpty()) Text(tr("Search"), color = hint, fontSize = 17.sp)
            BasicTextField(
                value = query, onValueChange = onChange, singleLine = true,
                textStyle = TextStyle(fontFamily = SettingsFont, color = iosText(dark), fontSize = 17.sp), cursorBrush = SolidColor(glassAccent(dark)),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth().testTag("settings_search")
            )
        }
        if (query.isNotEmpty()) GlassIconButton(R.drawable.ic_set_close, "Clear", { onChange("") }, Modifier.testTag("settings_search_clear"), size = 30.dp)
    }
}

/** What matches [query], each opening its row's place in Settings. */
@Composable
fun SettingsSearchResults(query: String, onOpen: (SettingsEntry) -> Unit) {
    val dark = isSystemInDarkTheme()
    val found = searchSettings(query).take(40)
    if (found.isEmpty()) {
        Text(tr("No Results"), color = iosSecondary(dark), fontSize = 17.sp,
            modifier = Modifier.fillMaxWidth().padding(top = 56.dp).testTag("settings_search_none"), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        return
    }
    Spacer(Modifier.height(14.dp))
    IOSGroupedCard {
        found.forEachIndexed { i, e ->
            Column(Modifier.fillMaxWidth().glassRowClick { onOpen(e) }) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlassTile(if (e.page == SettingsPage.HOME) R.drawable.ic_set_applang else e.page.icon)
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(withoutLeadingEmoji(tr(e.title)), fontSize = 17.sp, color = iosText(dark))
                        Text(listOf(tr(e.page.label), tr(e.section)).distinct().joinToString(" › "), fontSize = 13.sp, color = iosSecondary(dark))
                    }
                    RowChevron()
                }
                if (i < found.lastIndex) GlassDivider(60.dp)
            }
        }
    }
}
