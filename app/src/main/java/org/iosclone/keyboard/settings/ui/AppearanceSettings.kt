package org.iosclone.keyboard.settings.ui

import androidx.lifecycle.repeatOnLifecycle
import android.content.Intent
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.service.LiquidGlassPanelDrawable
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.KeyCustomizationActivity
import org.iosclone.keyboard.theme.AppearanceConfig
import org.iosclone.keyboard.theme.KeyboardTheme
import org.iosclone.keyboard.theme.ThemeEngine
import org.iosclone.keyboard.theme.ThemePreset
import org.iosclone.keyboard.view.IOSKeyboardView

/** Swatches offered for tints and label colours. */
val TintPalette = listOf(
    0xFF007AFF, 0xFF5AC8FA, 0xFF34C759, 0xFF30D158, 0xFFFFCC00, 0xFFFF9500,
    0xFFFF3B30, 0xFFFF2D55, 0xFFAF52DE, 0xFF5856D6, 0xFF8E8E93, 0xFF1C1C1E, 0xFFFFFFFF
).map { it.toInt() }

/**
 * Live keyboard preview (the real key renderer, not a picture). In [pickMode] a tap
 * selects a key for the per-key editor instead of typing.
 */
/** View tag key for the arrangement the preview last drew. */
private val R_ROWS = "preview_rows".hashCode() or 0x7F000000

@Composable
fun KeyboardPreview(
    prefs: KeyboardPreferences,
    config: AppearanceConfig,
    selectedKeyId: String? = null,
    pickMode: Boolean = false,
    /** Changes whenever a size / position setting changes, so the preview redraws. */
    sizeKey: Any? = null,
    onKeyPicked: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val themes = KeyboardTheme(context)
    // Settings outside AppearanceConfig (background picture, space bar text, side padding).
    val tick = PreviewTick.value
    val theme = ThemeEngine.finish(ThemeEngine.apply(themes.resolveBase(prefs.themeMode), config), config, prefs.blueAccents)
    AndroidView(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(30.dp))
            .border(0.8.dp, glassRim(isSystemInDarkTheme()), RoundedCornerShape(30.dp)),
        factory = { ctx ->
            val d = ctx.resources.displayMetrics.density
            val panel = LiquidGlassPanelDrawable(d)
            FrameLayout(ctx).apply {
                background = panel
                setPadding((5 * d).toInt(), (8 * d).toInt(), (5 * d).toInt(), 0)
                tag = panel
                val kv = IOSKeyboardView(ctx).apply {
                    previewMode = true
                    preferences = prefs
                    layout = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE).apply {
                        barLeftKey = KeyType.EMOJI
                        barShowsMic = prefs.dictationEnabled
                    }
                }
                addView(kv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            }
        },
        update = { frame ->
            val panel = frame.tag as LiquidGlassPanelDrawable
            panel.fillColor = if (config.glassBackground) org.iosclone.keyboard.service.IOSInputMethodService.glassFill(theme, config.glassTransparency, blurred = config.glassBlur) else theme.keyboardBackground
            panel.highlightColor = theme.panelHighlight
            panel.topShine = config.glassTopShine
            // Background picture and dimming, as the keyboard draws them (portrait).
            tick.hashCode()
            panel.image = org.iosclone.keyboard.theme.KeyboardBackgrounds.bitmap(frame.context, false)
            panel.imageScrim = org.iosclone.keyboard.theme.ColorMath.withAlpha(
                if (theme.isDark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt(), prefs.backgroundDim * 255 / 100)
            val kv = frame.getChildAt(0) as IOSKeyboardView
            kv.applyTheme(theme)
            kv.appearance = config
            kv.layout?.let { if (it.originalKeySize != prefs.originalKeySize) { it.originalKeySize = prefs.originalKeySize; kv.requestLayout(); kv.invalidate() } }
            kv.highlightedKeyId = selectedKeyId
            kv.onKeyPicked = if (pickMode) { k -> onKeyPicked(org.iosclone.keyboard.theme.KeyIds.idFor(k)) } else null
            // Mirror the Size & Position settings (read sizeKey so Compose re-runs this block).
            sizeKey.hashCode()
            // The key font (built-in or imported) as the keyboard draws it.
            org.iosclone.keyboard.view.Motion.fontDir = org.iosclone.keyboard.settings.CustomFonts.dir(frame.context)
            org.iosclone.keyboard.view.Motion.apply(prefs.animationSpeed, prefs.keyFont)
            kv.invalidate()
            val language = prefs.activeLanguage
            // The bottom row as the keyboard builds it: keys below or in the row, the ⋮ Tools key, moved buttons.
            val spec = listOf(language, prefs.customLetterRows(language), prefs.keysBelowKeyboard, prefs.toolsKey, prefs.emojiKeyInRow, prefs.dictationEnabled,
                prefs.showMicKey, prefs.enabledLanguages.size, prefs.showGlobeInRow, prefs.showCommaKey, prefs.showPeriodKey, prefs.buttonSpots,
                prefs.translateKey, prefs.translationEnabled)
            if (frame.getTag(R_ROWS) != spec) {
                frame.setTag(R_ROWS, spec)
                kv.layout = previewLayout(prefs)
            }
            kv.layout?.let { l ->
                l.widthFraction = prefs.keyboardWidthPercent / 100f
                l.horizontalBias = prefs.keyboardHorizontalBias / 100f
                l.oneHandedMode = prefs.oneHandedMode
                l.spaceText = prefs.spaceLabel(language)
                l.extraSideDp = prefs.sidePaddingDp.toFloat()
                kv.layout = l
            }
            kv.refreshSize()
        }
    )
}

/** Bump to redraw the Settings previews after a setting they show but don't observe changed. */
object PreviewTick {
    private val state = androidx.compose.runtime.mutableIntStateOf(0)
    val value: Int get() = state.intValue
    fun bump() { state.intValue++ }
}

@Composable
fun ColorSwatches(selected: Int?, allowNone: Boolean = false, onPick: (Int?) -> Unit) {
    val dark = isSystemInDarkTheme()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (allowNone) {
            val sel = selected == null
            SwatchRing(sel, onClick = { onPick(null) }) {
                Box(Modifier.fillMaxSize().glassButtonFace(dark, CircleShape), contentAlignment = Alignment.Center) {
                    androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(org.iosclone.keyboard.R.drawable.ic_set_close), null,
                        tint = iosSecondary(dark), modifier = Modifier.size(15.dp))
                }
            }
        }
        for (c in TintPalette) SwatchRing(selected == c, onClick = { onPick(c) }) {
            Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(c)).glassGloss(CircleShape))
        }
    }
}

/** A round swatch; the picked one sits inside a ring. */
@Composable
private fun SwatchRing(on: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    Box(Modifier.size(42.dp).glassPress(onClick = onClick).border(if (on) 2.5.dp else 0.dp, if (on) glassAccent(dark) else Color.Transparent, CircleShape).padding(5.dp)) { content() }
}

@Composable
fun PresetPicker(selected: ThemePreset, dynamic: Pair<Int, Int> = 0 to 0, onPick: (ThemePreset) -> Unit) {
    val dark = isSystemInDarkTheme()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Material You only where the phone has wallpaper colours (Android 12+).
        for (p in ThemePreset.entries.filter { it != ThemePreset.DYNAMIC || dynamic.first != 0 }) {
            val sel = p == selected
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.glassPress { onPick(p) }) {
                val brush = when (p) {
                    ThemePreset.STOCK -> Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFD1D3D9)))
                    ThemePreset.CUSTOM -> Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red))
                    ThemePreset.DYNAMIC -> Brush.linearGradient(listOf(Color(dynamic.first), Color(dynamic.second)))
                    else -> Brush.linearGradient(listOf(Color(p.keyTint), Color(p.panelTint)))
                }
                Box(
                    Modifier.size(62.dp).border(if (sel) 2.5.dp else 0.dp, if (sel) glassAccent(dark) else Color.Transparent, RoundedCornerShape(21.dp)).padding(5.dp)
                        .clip(RoundedCornerShape(16.dp)).background(brush).glassGloss(RoundedCornerShape(16.dp))
                )
                Text(
                    p.title, fontSize = 13.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (sel) iosText(dark) else iosSecondary(dark),
                    modifier = Modifier.padding(top = 5.dp)
                )
            }
        }
    }
}

/** A light sheen from above and a thin rim, over a colour or picture. */
fun Modifier.glassGloss(shape: androidx.compose.ui.graphics.Shape): Modifier = this
    .background(Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color(0x00FFFFFF))))
    .border(0.8.dp, Brush.verticalGradient(listOf(Color(0x80FFFFFF), Color(0x26000000))), shape)

/** "Keyboard Style" group of the main settings screen. */
@Composable
fun KeyboardStyleSection(prefs: KeyboardPreferences, config: AppearanceConfig, onChange: (AppearanceConfig) -> Unit) {
    val context = LocalContext.current
    IOSSectionHeader(title = "Keyboard Style")
    IOSGroupedCard {
        IOSSettingsToggleRow(
            title = "Liquid Glass",
            subtitle = if (config.glassBackground) "See-through, blurred glass like iOS 26" else "Off: solid keyboard background",
            checked = config.glassBackground,
            onCheckedChange = { onChange(config.copy(glassBackground = it)) },
            showDivider = false
        )
    }
    if (config.glassBackground) {
    IOSSectionHeader(title = "Liquid Glass Details")
    IOSGroupedCard {
            IOSSettingsSliderRow(
                title = "Glass Transparency",
                value = config.glassTransparency * 100f,
                valueRange = 0f..100f,
                onValueChange = { onChange(config.copy(glassTransparency = it / 100f)) },
                valueDisplay = "${(config.glassTransparency * 100).toInt()}%"
            )
            GlassLabel("Glass Tint")
            ColorSwatches(config.glassTint.takeIf { it != 0 }, allowNone = true) { c -> onChange(config.copy(glassTint = c ?: 0)) }
            if (config.glassTint != 0) {
                IOSSettingsSliderRow(
                    title = "Tint Strength",
                    value = config.glassTintStrength * 100f,
                    valueRange = 5f..90f,
                    onValueChange = { onChange(config.copy(glassTintStrength = it / 100f)) },
                    valueDisplay = "${(config.glassTintStrength * 100).toInt()}%"
                )
            }
            IOSSettingsToggleRow(
                title = "Blur Behind Keyboard",
                subtitle = if (android.os.Build.VERSION.SDK_INT >= 31) "Frosts the app behind the glass (Android 12+). Turn off to save a little battery."
                else "Needs Android 12 or newer; the glass stays frosted instead",
                checked = config.glassBlur,
                onCheckedChange = { onChange(config.copy(glassBlur = it)) },
                showDivider = !config.glassBlur
            )
            if (config.glassBlur) { BlurStatusLine(); GlassDivider() }
            IOSSettingsToggleRow(
                title = "Shine at the Top",
                subtitle = "A light fade behind the prediction bar",
                checked = config.glassTopShine,
                onCheckedChange = { onChange(config.copy(glassTopShine = it)) },
                showDivider = false
            )
    }
    }
    androidx.compose.foundation.layout.Spacer(Modifier.height(16.dp))
    IOSGroupedCard {
        IOSSettingsToggleRow(
            title = "Custom Look",
            subtitle = if (config.customEnabled) "Themes, tints and per-key styles are on"
            else "Off: the keyboard looks exactly like iOS",
            checked = config.customEnabled,
            onCheckedChange = { onChange(config.copy(customEnabled = it, preset = if (it && config.preset == ThemePreset.STOCK) ThemePreset.OCEAN else config.preset)) },
            showDivider = config.customEnabled
        )
        if (config.customEnabled) {
            GlassLabel("Theme")
            PresetPicker(config.preset, config.dynamicKey to config.dynamicPanel) { onChange(config.copy(preset = it)) }
            if (config.preset == ThemePreset.CUSTOM) {
                GlassLabel("Key Tint")
                ColorSwatches(config.keyTint) { c -> c?.let { onChange(config.copy(keyTint = it)) } }
                IOSSettingsSliderRow(
                    title = "Key Tint Strength",
                    value = config.keyTintStrength * 100f,
                    valueRange = 0f..90f,
                    onValueChange = { onChange(config.copy(keyTintStrength = it / 100f)) },
                    valueDisplay = "${(config.keyTintStrength * 100).toInt()}%"
                )
                GlassLabel("Background Tint")
                ColorSwatches(config.panelTint) { c -> c?.let { onChange(config.copy(panelTint = it)) } }
                IOSSettingsSliderRow(
                    title = "Background Tint Strength",
                    value = config.panelTintStrength * 100f,
                    valueRange = 0f..90f,
                    onValueChange = { onChange(config.copy(panelTintStrength = it / 100f)) },
                    valueDisplay = "${(config.panelTintStrength * 100).toInt()}%"
                )
            }
            IOSSettingsToggleRow(
                title = "Liquid Glass Keys",
                subtitle = "Glossy sheen and light rim on every key",
                checked = config.glassKeys,
                onCheckedChange = { onChange(config.copy(glassKeys = it)) }
            )
            IOSSettingsActionRow(
                title = "Customize Individual Keys",
                subtitle = "Tint, label colour or your own PNG on any key",
                trailingText = if (config.perKey.isEmpty()) null else "${config.perKey.size}",
                onClick = { context.startActivity(Intent(context, KeyCustomizationActivity::class.java)) },
                showDivider = false
            )
        }
    }
}

/** iOS-style list with checkmarks (several can be on) and a Done button. */
@Composable
fun IOSMultiSelectSheet(title: String, options: List<String>, selected: Set<Int>, onDone: (Set<Int>) -> Unit) {
    val dark = isSystemInDarkTheme()
    var picked by remember { mutableStateOf(selected) }
    // The ones already on come first, so they're easy to find in a long list.
    val order = remember { options.indices.sortedBy { if (it in selected) 0 else 1 } }
    var query by remember { mutableStateOf("") }
    GlassSheet(title, { onDone(picked) }, tag = "multi_select",
        actions = { GlassCapsuleButton("Done", { onDone(picked) }, prominent = true) }) {
        if (options.size > 12) {
            SettingsSearchField(query, side = 0.dp) { query = it }
            androidx.compose.foundation.layout.Spacer(Modifier.height(10.dp))
        }
        val shown = order.filter { query.isBlank() || options[it].contains(query.trim(), ignoreCase = true) }
        Column(Modifier.fillMaxWidth().glassInset().heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.6f).dp).verticalScroll(rememberScrollState())) {
            shown.forEachIndexed { n, i ->
                val on = i in picked
                Row(
                    Modifier.fillMaxWidth()
                        .glassRowClick { picked = if (on) picked - i else picked + i }
                        .heightIn(min = 50.dp)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(options[i], fontSize = 17.sp, color = iosText(dark), modifier = Modifier.weight(1f).padding(end = 10.dp))
                    GlassCheck(on)
                }
                if (n < shown.lastIndex) GlassDivider()
            }
        }
    }
}


/**
 * Whether the blur really works on this phone right now, in plain words, so a see-through
 * keyboard is never a mystery: Android (or the phone maker) can switch window blur off.
 */
@Composable
private fun BlurStatusLine() {
    val context = LocalContext.current
    var status by remember { mutableStateOf(blurStatusNow(context)) }
    // Only while the screen is showing (no polling in the background).
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) {
                status = blurStatusNow(context)
                kotlinx.coroutines.delay(1000)
            }
        }
    }
    val (dot, text) = when (status) {
        org.iosclone.keyboard.service.IOSInputMethodService.BlurStatus.WORKING ->
            Color(0xFF34C759) to "Blur is on behind the keyboard."
        org.iosclone.keyboard.service.IOSInputMethodService.BlurStatus.WAITING ->
            Color(0xFFFF9F0A) to "Open the keyboard to check blur. Until it starts, the glass stays frosted."
        org.iosclone.keyboard.service.IOSInputMethodService.BlurStatus.OFF_BY_ANDROID ->
            Color(0xFFFF453A) to "Android has blur turned off right now, so the glass is frosted instead. Usually it's Power Saving, Reduce Transparency / Reduce Blur in Accessibility, or \"Allow window-level blurs\" in Developer options. Some phones don't allow it at all."
        org.iosclone.keyboard.service.IOSInputMethodService.BlurStatus.WARM ->
            Color(0xFFFF9F0A) to "Blur is paused because the phone is warm. It comes back once the phone has cooled down."
        org.iosclone.keyboard.service.IOSInputMethodService.BlurStatus.UNSUPPORTED ->
            Color(0xFF8E8E93) to "Blur needs Android 12 or newer. The glass stays frosted."
        org.iosclone.keyboard.service.IOSInputMethodService.BlurStatus.OFF_IN_SETTINGS ->
            Color(0xFF8E8E93) to "Blur is off."
    }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 5.dp).size(8.dp).clip(CircleShape).background(dot))
        Column(Modifier.padding(start = 8.dp)) {
            Text(text, fontSize = 13.sp, color = IOSLightTextSecondary)
        }
    }
}

private fun blurStatusNow(context: android.content.Context): org.iosclone.keyboard.service.IOSInputMethodService.BlurStatus {
    if (android.os.Build.VERSION.SDK_INT < 31) return org.iosclone.keyboard.service.IOSInputMethodService.BlurStatus.UNSUPPORTED
    // The keyboard knows best what it's doing (HyperOS can report cross-window blur as off to
    // this screen while the keyboard is blurring fine).
    org.iosclone.keyboard.service.IOSInputMethodService.running?.get()?.blurStatus()?.let { st ->
        if (st == org.iosclone.keyboard.service.IOSInputMethodService.BlurStatus.WORKING ||
            st == org.iosclone.keyboard.service.IOSInputMethodService.BlurStatus.WARM ||
            st == org.iosclone.keyboard.service.IOSInputMethodService.BlurStatus.OFF_IN_SETTINGS) return st
    }
    val wm = context.getSystemService(android.view.WindowManager::class.java)
    val allowed = try { wm?.isCrossWindowBlurEnabled == true } catch (_: Throwable) { false }
    if (!allowed) return org.iosclone.keyboard.service.IOSInputMethodService.BlurStatus.OFF_BY_ANDROID
    val ime = org.iosclone.keyboard.service.IOSInputMethodService.running?.get() ?: return org.iosclone.keyboard.service.IOSInputMethodService.BlurStatus.WAITING
    return ime.blurStatus()
}
