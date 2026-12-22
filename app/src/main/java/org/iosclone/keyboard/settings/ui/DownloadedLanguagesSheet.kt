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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.iosclone.keyboard.i18n.tr
import org.iosclone.keyboard.settings.DownloadedPacks

/**
 * Settings › Downloaded Languages (1.6.0): a Liquid Glass sheet listing what was downloaded
 * (each language's autocorrect and predictions, the iOS emoji font) with its size and a
 * Delete button. Deleting asks first ([onDelete] shows the confirm dialog).
 */
@Composable
fun DownloadedLanguagesSheet(
    items: List<DownloadedPacks.Item>,
    onDelete: (DownloadedPacks.Item) -> Unit,
    onDone: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary

    GlassSheet("Downloaded Languages", onDone, subtitle = if (items.isEmpty()) tr("Nothing downloaded yet. English is built in; other languages download when you switch to them.")
        else tr("{0} on this phone. English is built in and stays.").replace("{0}", DownloadedPacks.size(DownloadedPacks.totalBytes(items))), tag = "downloads") {
            if (items.isNotEmpty()) {
                Column(
                    Modifier.glassInset()
                        .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.5f).dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    items.forEachIndexed { i, item ->
                        Row(
                            Modifier.fillMaxWidth().padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(34.dp).glassButtonFace(dark, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(if (item.isEmojiFont) "😀" else badge(item), fontSize = if (item.isEmojiFont) 17.sp else 13.sp,
                                    fontWeight = FontWeight.SemiBold, color = text)
                            }
                            Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
                                Text(item.language?.shortName ?: tr("iOS Emoji"), fontSize = 17.sp, color = text, maxLines = 2)
                                Text(
                                    DownloadedPacks.size(item.bytes) + " · " + tr(when {
                                        item.isEmojiFont -> "Emoji font"
                                        item.language?.name == "JAPANESE" || item.language?.name == "CHINESE_PINYIN" -> "Word converter"
                                        else -> "Autocorrect and predictions"
                                    }),
                                    fontSize = 13.sp, color = sub, maxLines = 2
                                )
                            }
                            GlassCapsuleButton("Delete", { onDelete(item) }, Modifier.testTag("delete_" + (item.language?.name ?: "emoji")), tone = GlassTone.RED, compact = true)
                        }
                        if (i < items.lastIndex) GlassDivider(62.dp)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                GlassWideButton("Done", onDone, Modifier.fillMaxWidth(), GlassTone.PROMINENT)
            }
    }
}

/** Two letters for the language's round badge (e.g. "DE", "日"). */
private fun badge(item: DownloadedPacks.Item): String {
    val l = item.language ?: return ""
    return when (l.name) {
        "JAPANESE" -> "あ"
        "CHINESE_PINYIN" -> "中"
        else -> l.localeCode.substringBefore('_').uppercase()
    }
}
