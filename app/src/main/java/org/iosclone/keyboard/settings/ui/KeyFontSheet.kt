package org.iosclone.keyboard.settings.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.iosclone.keyboard.i18n.tr

/** One font in the picker: its choice value, name, and whether it can be deleted (imported). */
data class FontOption(val id: String, val name: String, val typeface: android.graphics.Typeface, val imported: Boolean)

/**
 * Key Font (1.6.0): a Liquid Glass sheet; every font shows the key lettering in itself.
 * Imported fonts can be deleted; Import Font… adds a .ttf / .otf file.
 */
@Composable
fun KeyFontSheet(
    fonts: List<FontOption>,
    selected: String,
    onPick: (FontOption) -> Unit,
    onDelete: (FontOption) -> Unit,
    onImport: () -> Unit,
    onDone: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val listScroll = rememberScrollState()
    // A newly imported font goes to the end of the list: glide down to it.
    var knownCount by remember { mutableStateOf(fonts.size) }
    LaunchedEffect(fonts.size) {
        if (fonts.size > knownCount) { kotlinx.coroutines.delay(60); listScroll.animateScrollTo(listScroll.maxValue) }
        knownCount = fonts.size
    }
    GlassSheet("Key Font", onDone, subtitle = "The lettering on the keys. Import your own .ttf or .otf font too.", tag = "key_font") {
            Column(
                Modifier.glassInset()
                    .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.52f).dp)
                    .verticalScroll(listScroll)
                    .testTag("fontList")
            ) {
                fonts.forEachIndexed { i, f ->
                    val on = f.id == selected
                    val family = remember(f.id) { FontFamily(f.typeface) }
                    Row(
                        Modifier.fillMaxWidth().testTag("font_" + f.id).glassRowClick { onPick(f) }
                            .padding(start = 18.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(if (f.imported) f.name else tr(f.name), fontSize = 13.sp, color = sub, maxLines = 1)
                            Text("Aa Bb Cc  qwerty 123", fontSize = 22.sp, fontFamily = family, color = text, maxLines = 1)
                        }
                        if (f.imported) GlassCapsuleButton("Delete", { onDelete(f) }, Modifier.padding(end = 10.dp).testTag("deleteFont_" + f.id), tone = GlassTone.RED, compact = true)
                        GlassCheck(on)
                    }
                    if (i < fonts.lastIndex) GlassDivider()
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassWideButton("Import Font…", onImport, Modifier.weight(1f))
                GlassWideButton("Done", onDone, Modifier.weight(1f), GlassTone.PROMINENT)
            }
    }
}
