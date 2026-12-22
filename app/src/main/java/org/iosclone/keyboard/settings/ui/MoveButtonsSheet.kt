package org.iosclone.keyboard.settings.ui

import android.widget.FrameLayout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.iosclone.keyboard.i18n.tr
import org.iosclone.keyboard.layout.ButtonDrop
import org.iosclone.keyboard.layout.ButtonPlan
import org.iosclone.keyboard.layout.ButtonSpots
import org.iosclone.keyboard.layout.KeyboardLayout
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.service.LiquidGlassPanelDrawable
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.theme.AppearanceConfig
import org.iosclone.keyboard.theme.KeyboardTheme
import org.iosclone.keyboard.theme.ThemeEngine
import org.iosclone.keyboard.view.IOSKeyboardView

/** The letters page as the keyboard builds it right now, for the previews in Settings. */
internal fun previewLayout(prefs: KeyboardPreferences, spots: ButtonSpots = prefs.buttonSpots, numberRow: Boolean = false): KeyboardLayout {
    val language = prefs.activeLanguage
    val below = prefs.keysBelowKeyboard
    val tools = prefs.toolsKey && !below
    val translate = prefs.translateKey && prefs.translationEnabled
    val plan = ButtonPlan.of(spots, below, prefs.emojiKeyInRow, prefs.showGlobeInRow, tools,
        mic = translate || prefs.dictationEnabled && prefs.showMicKey, multi = prefs.enabledLanguages.size > 1)
    return KeyboardLayoutFactory.createLayout(language, KeyboardMode.LOWERCASE,
        customRows = prefs.customLetterRows(language)?.takeIf { KeyboardLayoutFactory.isValidArrangement(language, it) },
        showNumberRow = numberRow, showCommaKey = prefs.showCommaKey, showPeriodKey = prefs.showPeriodKey, globeInRow = plan.globeInRow,
        emojiInRow = plan.emojiInRow, dictationInRow = plan.micInRow, spots = spots, barUsable = below).apply {
        barLeftKey = plan.barLeft
        barShowsMic = plan.barMic
        useSpots(spots)
        micIsTools = tools
        micIsTranslate = !tools && translate
        if (!below) barHeightDp = 0f
        originalKeySize = prefs.originalKeySize
    }
}

/** The new places; a button already sitting in that place of the bar changes places with the dragged one. */
internal fun dropped(spots: ButtonSpots, layout: KeyboardLayout?, id: String, drop: ButtonDrop): ButtonSpots {
    val moved = spots.move(id, drop)
    val l = layout ?: return moved
    if (drop !is ButtonDrop.Bar) return moved
    val bar = buildMap {
        l.barLeftKey?.let { put(l.barLeftKeyDefinition.slotId!!, l.barLeftSlot) }
        if (l.barShowsMic) put(ButtonSpots.MIC, l.barMicSlot)
        l.barKeys.forEach { (slot, k) -> put(k.slotId!!, slot) }
    }
    val other = bar.entries.firstOrNull { it.key != id && it.value == drop.slot }?.key ?: return moved
    val free = bar[id] ?: (0..4).sortedBy { kotlin.math.abs(it - drop.slot) }.firstOrNull { it !in bar.values } ?: return moved
    return moved.move(other, ButtonDrop.Bar(free))
}

/**
 * Move Buttons (1.7.0): the real keyboard, live. Hold comma, period, emoji, mic, globe, 123,
 * space or return and drop it where you want it: in the bottom row, between letters or in the
 * bar under the keys. Saved right away; Reset puts the iOS places back.
 */
@Composable
fun MoveButtonsSheet(prefs: KeyboardPreferences, config: AppearanceConfig, onDone: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    var spots by remember { mutableStateOf(prefs.buttonSpots) }
    fun save(s: ButtonSpots) { spots = s; prefs.buttonSpots = s; PreviewTick.bump() }
    val theme = ThemeEngine.finish(ThemeEngine.apply(KeyboardTheme(context).resolveBase(prefs.themeMode), config), config, prefs.blueAccents)

    GlassSheet("Move Buttons", onDone, subtitle = "Hold a button and drag it where you want it. Changes are used right away.", tag = "move_buttons") {
        Spacer(Modifier.height(8.dp))
        AndroidView(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).testTag("buttonsPreview"),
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
                val current = spots
                kv.layout = previewLayout(prefs, current, prefs.showNumberRow)
                kv.onButtonMove = { id, drop -> save(dropped(current, kv.layout, id, drop)) }
                kv.requestLayout(); kv.invalidate()
            }
        )
        Text(tr("Comma, period, emoji, mic and globe go anywhere: beside the space bar, between letters or in the bar below. 123, space and return move within their row. Turn buttons on or off in Keys & Popups."),
            fontSize = 13.sp, lineHeight = 17.sp, color = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary,
            modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 12.dp))
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassWideButton("Reset", { save(ButtonSpots()) }, Modifier.weight(1f))
            GlassWideButton("Done", onDone, Modifier.weight(1f), GlassTone.PROMINENT)
        }
    }
}
