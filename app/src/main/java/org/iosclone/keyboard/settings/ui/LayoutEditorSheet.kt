package org.iosclone.keyboard.settings.ui

import android.widget.FrameLayout
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.iosclone.keyboard.i18n.tr
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.layout.LayoutPresets
import org.iosclone.keyboard.service.LiquidGlassPanelDrawable
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.theme.AppearanceConfig
import org.iosclone.keyboard.theme.KeyboardTheme
import org.iosclone.keyboard.theme.ThemeEngine
import org.iosclone.keyboard.view.IOSKeyboardView

/**
 * Layout Editor (1.6.0): the real keyboard, live. Hold a letter and drag it onto another
 * to swap them, or pick a ready-made arrangement. Every change is saved and used by the
 * keyboard right away; Standard puts the iOS layout back.
 */
@Composable
fun LayoutEditorSheet(prefs: KeyboardPreferences, config: AppearanceConfig, onDone: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val languages = remember { prefs.enabledLanguages.filter { KeyboardLayoutFactory.isEditable(it) }.ifEmpty { listOf(LanguageLayout.QWERTY) } }
    var language by remember { mutableStateOf(prefs.activeLanguage.takeIf { it in languages } ?: languages.first()) }
    var rows by remember(language) { mutableStateOf(prefs.customLetterRows(language)?.takeIf { KeyboardLayoutFactory.isValidArrangement(language, it) }) }
    val presets = remember(language) { LayoutPresets.forLanguage(language) }
    fun save(newRows: List<String>?) {
        val standard = newRows == null || newRows == KeyboardLayoutFactory.baseLetterRows(language)
        rows = if (standard) null else newRows
        prefs.setCustomLetterRows(language, rows)
    }
    val theme = ThemeEngine.finish(ThemeEngine.apply(KeyboardTheme(context).resolveBase(prefs.themeMode), config), config, prefs.blueAccents)

    GlassSheet("Layout Editor", onDone, subtitle = "Hold a key and drag it onto another to swap them. Changes are used right away.", tag = "layout_editor") {
            if (languages.size > 1) {
                Spacer(Modifier.height(12.dp))
                ChipRow(languages.map { it.shortName }, languages.indexOf(language)) { language = languages[it] }
            }
            Spacer(Modifier.height(14.dp))
            // The real keyboard, live; drag letters on it.
            AndroidView(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).testTag("layoutPreview"),
                factory = { ctx ->
                    val panel = LiquidGlassPanelDrawable(ctx.resources.displayMetrics.density)
                    FrameLayout(ctx).apply {
                        background = panel; tag = panel
                        addView(IOSKeyboardView(ctx).apply { previewMode = true; preferences = prefs },
                            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
                    }
                },
                update = { frame ->
                    val panel = frame.tag as LiquidGlassPanelDrawable
                    panel.fillColor = if (config.glassBackground) org.iosclone.keyboard.service.IOSInputMethodService.glassFill(theme, config.glassTransparency, blurred = config.glassBlur) else theme.keyboardBackground; panel.highlightColor = theme.panelHighlight; panel.topShine = config.glassTopShine
                    val kv = frame.getChildAt(0) as IOSKeyboardView
                    kv.applyTheme(theme)
                    kv.appearance = config
                    val current = rows
                    kv.layout = KeyboardLayoutFactory.createLayout(language, KeyboardMode.LOWERCASE,
                        showNumberRow = prefs.showNumberRow, showCommaKey = prefs.showCommaKey, showPeriodKey = prefs.showPeriodKey,
                        customRows = current).apply { barLeftKey = KeyType.EMOJI; barShowsMic = prefs.dictationEnabled }
                    kv.onKeySwap = { a, b ->
                        val base = current ?: KeyboardLayoutFactory.baseLetterRows(language)
                        val ca = a.label.lowercase().firstOrNull(); val cb = b.label.lowercase().firstOrNull()
                        if (ca != null && cb != null) save(LayoutPresets.swap(base, ca, cb))
                    }
                    kv.requestLayout(); kv.invalidate()
                }
            )
            Spacer(Modifier.height(14.dp))
            Text(tr("Ready-Made Layouts"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = sub,
                modifier = Modifier.padding(start = 8.dp, bottom = 3.dp))
            Spacer(Modifier.height(6.dp))
            val selected = presets.indexOfFirst { it.rows == rows }.let { if (it < 0 && rows != null) -1 else it.coerceAtLeast(0) }
            ChipRow(presets.map { if (it.rows == null) tr("Standard") else it.name } + if (selected == -1) listOf(tr("Custom")) else emptyList(),
                if (selected == -1) presets.size else selected) { i -> if (i < presets.size) save(presets[i].rows) }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassWideButton("Reset", { save(null) }, Modifier.weight(1f))
                GlassWideButton("Done", onDone, Modifier.weight(1f), GlassTone.PROMINENT)
            }
    }
}

/** A row of glass capsules; [selected] is filled. */
@Composable
private fun ChipRow(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    val dark = isSystemInDarkTheme()
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        labels.forEachIndexed { i, label ->
            GlassCapsuleButton(label, { onPick(i) }, Modifier.testTag("chip_$label"), prominent = i == selected)
        }
    }
}
