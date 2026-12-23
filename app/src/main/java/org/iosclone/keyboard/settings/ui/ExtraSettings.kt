package org.iosclone.keyboard.settings.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.iosclone.keyboard.dictionary.ImportedDictionaries
import org.iosclone.keyboard.i18n.tr
import org.iosclone.keyboard.layout.CustomLayouts
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.theme.AppearanceConfig
import org.iosclone.keyboard.theme.ColorMath
import org.iosclone.keyboard.theme.KeyboardBackgrounds
import org.iosclone.keyboard.theme.ThemeElements
import org.iosclone.keyboard.theme.ThemeEngine
import org.iosclone.keyboard.theme.ThemeFile
import org.iosclone.keyboard.theme.ThemeMode
import org.iosclone.keyboard.view.ToolCatalog
import kotlinx.coroutines.launch

/**
 * 1.6.3 settings: incognito, link & email keys, the toolbar's editing keys, clipboard
 * clean-up, space bar text, Material You, the colour editor, theme files, background
 * pictures, landscape size, popups, custom layouts and word lists. Every one starts off
 * (or as before), so nothing changes until it's used.
 */
class SettingsDialogs(
    val sheet: (IOSActionSheetSpec) -> Unit,
    val alert: (IOSAlertSpec) -> Unit,
    /** A full-screen sheet over the whole Settings screen (null closes it). */
    val overlay: ((@Composable () -> Unit)?) -> Unit = {}
) {
    fun close() = overlay(null)
}

private fun toast(context: android.content.Context, text: String) =
    Toast.makeText(context, tr(text), Toast.LENGTH_SHORT).show()

// ------------------------------------------------------------------ Keyboard tab

/** Colours & Background: Colour Editor, theme files and background pictures. */
@Composable
fun LookExtrasSection(prefs: KeyboardPreferences, config: AppearanceConfig, dialogs: SettingsDialogs, onChange: (AppearanceConfig) -> Unit) {
    val context = LocalContext.current
    var hasPortrait by remember { mutableStateOf(KeyboardBackgrounds.has(context, false)) }
    var hasLandscape by remember { mutableStateOf(KeyboardBackgrounds.has(context, true)) }
    var dim by remember { mutableIntStateOf(prefs.backgroundDim) }
    var pickLandscape by remember { mutableStateOf(false) }
    val imageLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (KeyboardBackgrounds.save(context, uri, pickLandscape)) {
            if (pickLandscape) hasLandscape = true else hasPortrait = true
            prefs.backgroundStamp = System.currentTimeMillis(); PreviewTick.bump()
        } else dialogs.alert(IOSAlertSpec(title = "Couldn't Use This Picture", message = "Pick a JPG, PNG or WebP picture.", confirmText = "OK"))
    }
    val saveLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            context.contentResolver.openOutputStream(uri)?.use { it.write(ThemeFile.export(config, prefs.themeMode.name, prefs.blueAccents).toByteArray()) }
            toast(context, "Theme saved")
        } catch (_: Exception) { toast(context, "Couldn't save the theme") }
    }
    val loadLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = try { context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } } catch (_: Exception) { null }
        val loaded = text?.let { ThemeFile.import(it, config) }
        if (loaded == null) dialogs.alert(IOSAlertSpec(title = "Not a Theme File", message = "Pick a theme saved with Save Theme to File.", confirmText = "OK"))
        else {
            loaded.themeMode?.let { m -> runCatching { ThemeMode.valueOf(m) }.getOrNull()?.let { prefs.themeMode = it } }
            loaded.blueAccents?.let { prefs.blueAccents = it }
            onChange(loaded.config)
            toast(context, "Theme loaded")
        }
    }

    IOSSectionHeader(title = "Colours & Background")
    run {
    IOSGroupedCard {
        val count = config.colorsLight.size + config.colorsDark.size
        IOSSettingsActionRow(
            title = "Colour Editor",
            subtitle = "Pick any colour, with transparency, for each part of the keyboard, separately for light and dark",
            trailingText = if (count > 0) "$count" else null,
            onClick = { dialogs.overlay { ColorEditorSheet(prefs, config, onChange) { dialogs.close() } } }
        )
        IOSSettingsActionRow(
            title = "Background Picture",
            subtitle = "Your own picture behind the keys",
            trailingText = if (hasPortrait) "On" else "None",
            onClick = {
                pickLandscape = false
                if (!hasPortrait) imageLauncher.launch(arrayOf("image/*"))
                else dialogs.sheet(IOSActionSheetSpec("Background Picture", listOf("Choose Another Picture", "Remove Picture")) { which ->
                    if (which == 0) imageLauncher.launch(arrayOf("image/*"))
                    else { KeyboardBackgrounds.remove(context, false); hasPortrait = false; prefs.backgroundStamp = System.currentTimeMillis(); PreviewTick.bump() }
                })
            }
        )
        IOSSettingsActionRow(
            title = "Landscape Picture",
            subtitle = "Used when the phone is sideways. None: the background picture is used",
            trailingText = if (hasLandscape) "On" else "None",
            onClick = {
                pickLandscape = true
                if (!hasLandscape) imageLauncher.launch(arrayOf("image/*"))
                else dialogs.sheet(IOSActionSheetSpec("Landscape Picture", listOf("Choose Another Picture", "Remove Picture")) { which ->
                    if (which == 0) imageLauncher.launch(arrayOf("image/*"))
                    else { KeyboardBackgrounds.remove(context, true); hasLandscape = false; prefs.backgroundStamp = System.currentTimeMillis(); PreviewTick.bump() }
                })
            }
        )
        if (hasPortrait || hasLandscape) IOSSettingsSliderRow(
            title = "Picture Dimming",
            value = dim.toFloat(),
            valueRange = 0f..80f,
            onValueChange = { dim = it.toInt(); prefs.backgroundDim = dim; PreviewTick.bump() },
            valueDisplay = "$dim%"
        )
        IOSSettingsActionRow(title = "Save Theme to File", subtitle = "Colours, glass and key styles as a .json file", onClick = { saveLauncher.launch("keyboard-theme.json") })
        IOSSettingsActionRow(title = "Load Theme from File", onClick = { loadLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) })
        IOSSettingsActionRow(
            title = "Share Theme",
            onClick = {
                try {
                    val dir = java.io.File(context.cacheDir, "share").apply { mkdirs() }
                    val f = java.io.File(dir, "keyboard-theme.json")
                    f.writeText(ThemeFile.export(config, prefs.themeMode.name, prefs.blueAccents))
                    val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", f)
                    val send = Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(Intent.createChooser(send, tr("Share Theme")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, ThemeFile.export(config, prefs.themeMode.name, prefs.blueAccents))
                    try { context.startActivity(Intent.createChooser(send, tr("Share Theme")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                }
            },
            showDivider = false
        )
    }
    }
}

/** Landscape size and side padding (Size & Position). */
@Composable
fun SizeExtrasSection(prefs: KeyboardPreferences) {
    var landHeight by remember { mutableFloatStateOf(prefs.landscapeHeightFactor) }
    var side by remember { mutableIntStateOf(prefs.sidePaddingDp) }
    var landSide by remember { mutableIntStateOf(prefs.landscapeSidePaddingDp) }
    IOSGroupedCard {
        IOSSettingsSliderRow(
            title = "Landscape Height",
            value = if (landHeight <= 0f) 45f else landHeight * 100f,
            valueRange = 45f..140f,
            onValueChange = { v -> landHeight = if (v < 50f) 0f else v / 100f; prefs.landscapeHeightFactor = landHeight },
            valueDisplay = if (landHeight <= 0f) "Same as Portrait" else "${(landHeight * 100).toInt()}%"
        )
        IOSSettingsSliderRow(
            title = "Side Padding",
            value = side.toFloat(),
            valueRange = 0f..60f,
            onValueChange = { side = it.toInt(); prefs.sidePaddingDp = side; PreviewTick.bump() },
            valueDisplay = "${side}dp"
        )
        IOSSettingsSliderRow(
            title = "Landscape Side Padding",
            value = if (landSide < 0) -10f else landSide.toFloat(),
            valueRange = -10f..160f,
            onValueChange = { v -> landSide = if (v < 0f) -1 else v.toInt(); prefs.landscapeSidePaddingDp = landSide },
            valueDisplay = if (landSide < 0) "Same as Portrait" else "${landSide}dp",
            showDivider = false
        )
    }
}

// ------------------------------------------------------------------ Colour editor

/** Every part of the keyboard with its colour; tap one to change it. Light and dark are separate. */
@Composable
fun ColorEditorSheet(prefs: KeyboardPreferences, config: AppearanceConfig, onChange: (AppearanceConfig) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    var editDark by remember { mutableStateOf(dark) }
    var cfg by remember { mutableStateOf(config) }
    var editing by remember { mutableStateOf<ThemeElements.Element?>(null) }
    val base = remember(cfg, editDark) {
        val b = if (editDark) org.iosclone.keyboard.theme.ThemeColors.Dark else org.iosclone.keyboard.theme.ThemeColors.Light
        ThemeEngine.finish(ThemeEngine.apply(b, cfg.copy(colorsLight = emptyMap(), colorsDark = emptyMap())), cfg.copy(colorsLight = emptyMap(), colorsDark = emptyMap()), prefs.blueAccents)
    }
    val map = if (editDark) cfg.colorsDark else cfg.colorsLight
    fun update(m: Map<String, Int>) {
        // Colours only show with Custom Look on (an untouched iOS look otherwise).
        cfg = if (editDark) cfg.copy(colorsDark = m, customEnabled = true) else cfg.copy(colorsLight = m, customEnabled = true)
        onChange(cfg)
    }
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    GlassSheet("Colour Editor", onDone, tag = "color_editor", actions = {
        GlassCapsuleButton("Done", onDone, prominent = true)
    }) {
            GlassSegmented(listOf("Light", "Dark"), if (editDark) 1 else 0, { editDark = it == 1 })
            Text(
                "Turns on Custom Look. Light colours show with a light keyboard, dark ones with a dark keyboard.",
                fontSize = 13.sp, color = sub, modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp)
            )
            Column(Modifier.fillMaxWidth().glassInset().heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.55f).dp).verticalScroll(rememberScrollState())) {
                for (el in ThemeElements.ALL) {
                    val mine = map[el.id]
                    val c = mine ?: ThemeElements.get(base, el.id)
                    Row(
                        Modifier.fillMaxWidth().glassRowClick { editing = el }.padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Swatch(c, 28.dp)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(el.label, fontSize = 16.sp, color = text)
                            Text(if (mine != null) hex(c) else if (el.id in ThemeElements.BAR_FILLS) tr("See-through") else tr("Theme colour"), fontSize = 12.sp, color = sub)
                        }
                        if (el.id in ThemeElements.BAR_FILLS) {
                            // The bars are see-through until given a colour: match the keys, or clear it.
                            GlassCapsuleButton("Same as Keys", {
                                update(map + (el.id to (map["keyBackground"] ?: ThemeElements.get(base, "keyBackground"))))
                            }, Modifier.testTag("same_as_keys_${el.id}"), compact = true)
                            if (mine != null) GlassIconButton(org.iosclone.keyboard.R.drawable.ic_set_close, "Clear", { update(map - el.id) }, Modifier.padding(start = 6.dp), size = 32.dp)
                        } else if (mine != null) GlassCapsuleButton("Reset", { update(map - el.id) }, compact = true)
                    }
                }
                if (map.isNotEmpty()) GlassWideButton("Reset All", { update(emptyMap()) }, Modifier.fillMaxWidth().padding(14.dp), GlassTone.RED)
            }
    }
    editing?.let { el ->
        ColorPickerDialog(
            title = el.label,
            initial = map[el.id] ?: ThemeElements.get(base, el.id),
            onCancel = { editing = null },
            onPick = { picked -> update(map + (el.id to picked)); editing = null }
        )
    }
}

@Composable
private fun Swatch(c: Int, size: androidx.compose.ui.unit.Dp) {
    // A checkerboard under the colour shows its transparency.
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(0xFFCCCCCC), Color.White, Color(0xFFCCCCCC))))
            .border(1.dp, Color(0x33000000), CircleShape)
    ) { Box(Modifier.fillMaxSize().background(Color(c))) }
}

private fun hex(c: Int) = "#" + String.format("%08X", c)

/** "#RRGGBB" or "#AARRGGBB" (with or without #), or null. */
fun parseHexColor(s: String): Int? {
    val h = s.trim().removePrefix("#")
    if (!h.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
    return when (h.length) {
        6 -> (0xFF000000 or h.toLong(16)).toInt()
        8 -> h.toLong(16).toInt()
        3 -> (0xFF000000 or h.map { "$it$it" }.joinToString("").toLong(16)).toInt()
        else -> null
    }
}

/** Hue, saturation, brightness and transparency sliders plus a hex field. */
@Composable
fun ColorPickerDialog(title: String, initial: Int, onCancel: () -> Unit, onPick: (Int) -> Unit) = CompactDialogText {
    val dark = isSystemInDarkTheme()
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) } }
    var h by remember { mutableFloatStateOf(hsv[0]) }
    var s by remember { mutableFloatStateOf(hsv[1]) }
    var v by remember { mutableFloatStateOf(hsv[2]) }
    var a by remember { mutableFloatStateOf(ColorMath.alpha(initial) / 255f) }
    val color = ColorMath.withAlpha(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)), (a * 255).toInt())
    var hexText by remember { mutableStateOf(hex(initial)) }
    var hexFocusedEdit by remember { mutableStateOf(false) }
    if (!hexFocusedEdit) hexText = hex(color)
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    androidx.activity.compose.BackHandler { onCancel() }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (dark) 0.55f else 0.32f)).tapOutsideToClose(onCancel),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.systemBarsPadding().imePadding().padding(20.dp).widthIn(max = 380.dp).fillMaxWidth()
                .glassPanel(dark, RoundedCornerShape(34.dp))
                .keepTapsInside().padding(20.dp).testTag("color_picker")
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Swatch(color, 44.dp)
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = text, modifier = Modifier.padding(start = 12.dp).weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            @Composable
            fun slider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, shown: String, onV: (Float) -> Unit) {
                Row { Text(label, fontSize = 13.sp, color = sub, modifier = Modifier.weight(1f)); Text(shown, fontSize = 13.sp, color = sub) }
                IOSSlider(value = value, valueRange = range, onValueChange = { hexFocusedEdit = false; onV(it) }, dark = dark)
            }
            slider("Hue", h, 0f..360f, "${h.toInt()}°") { h = it }
            slider("Saturation", s * 100f, 0f..100f, "${(s * 100).toInt()}%") { s = it / 100f }
            slider("Brightness", v * 100f, 0f..100f, "${(v * 100).toInt()}%") { v = it / 100f }
            slider("Opacity", a * 100f, 0f..100f, "${(a * 100).toInt()}%") { a = it / 100f }
            Spacer(Modifier.height(8.dp))
            BasicTextField(
                value = hexText,
                onValueChange = { t ->
                    hexFocusedEdit = true
                    hexText = t.take(9)
                    parseHexColor(t)?.let { c ->
                        val x = FloatArray(3); android.graphics.Color.colorToHSV(c, x)
                        h = x[0]; s = x[1]; v = x[2]; a = ColorMath.alpha(c) / 255f
                    }
                },
                singleLine = true,
                textStyle = TextStyle(color = text, fontSize = 15.sp, fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth().glassField().padding(horizontal = 14.dp, vertical = 12.dp).testTag("hex_field")
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassWideButton("Cancel", onCancel, Modifier.weight(1f))
                GlassWideButton("Use Colour", { onPick(color) }, Modifier.weight(1f), GlassTone.PROMINENT)
            }
        }
    }
}

// ------------------------------------------------------------------ Typing tab

/** Privacy: Incognito and private fields. */
@Composable
fun PrivacySection(prefs: KeyboardPreferences) {
    var incognito by remember { mutableStateOf(prefs.incognitoMode) }
    var auto by remember { mutableStateOf(prefs.autoIncognito) }
    IOSSectionHeader(title = "Incognito")
    IOSGroupedCard {
        IOSSettingsToggleRow(
            title = "Incognito Mode",
            subtitle = "Learns nothing you type: no new words, no word history, no recent emoji. Also in the ⋮ toolbar",
            checked = incognito,
            onCheckedChange = { incognito = it; prefs.incognitoMode = it }
        )
        IOSSettingsToggleRow(
            title = "Private Fields Go Incognito",
            subtitle = "Turns Incognito on by itself in apps that ask for it, like private browser tabs",
            checked = auto,
            onCheckedChange = { auto = it; prefs.autoIncognito = it },
            showDivider = false
        )
    }
}

// ------------------------------------------------------------------ Tools tab

/** Toolbar: which tools the ⋮ bar shows (editing keys too), and a ⋮ in the prediction bar. */
@Composable
fun ToolbarSection(prefs: KeyboardPreferences, dialogs: SettingsDialogs) {
    var tools by remember { mutableStateOf(prefs.toolbarTools) }
    var inBar by remember { mutableStateOf(prefs.toolsButtonInBar) }
    var left by remember { mutableStateOf(prefs.barLeftButton) }
    var right by remember { mutableStateOf(prefs.barRightButton) }
    IOSSectionHeader(title = "Toolbar")
    IOSGroupedCard {
        fun pick(title: String, current: String, set: (String) -> Unit) {
            val names = BAR_BUTTON_CHOICES.map { it.second }
            dialogs.sheet(IOSActionSheetSpec(title, names, BAR_BUTTON_CHOICES.indexOfFirst { it.first == current }) { which ->
                set(BAR_BUTTON_CHOICES[which].first)
            })
        }
        IOSSettingsActionRow(
            title = "Left of Predictions",
            trailingText = barButtonName(left),
            onClick = { pick("Left of Predictions", left) { left = it; prefs.barLeftButton = it } }
        )
        IOSSettingsActionRow(
            title = "Right of Predictions",
            subtitle = "Writing Tools shows only while Writing Tools is on",
            trailingText = barButtonName(right),
            onClick = { pick("Right of Predictions", right) { right = it; prefs.barRightButton = it } }
        )
        IOSSettingsActionRow(
            title = "Toolbar Tools",
            subtitle = "Pick and order the ⋮ bar's tools: cut, copy, paste, select, arrows, word and page jumps, undo, autocorrect and more",
            trailingText = "${tools.size}",
            onClick = { dialogs.overlay { ToolbarToolsSheet(tools, onDone = { picked -> tools = picked; prefs.toolbarTools = picked; dialogs.close() }) } }
        )
        IOSSettingsToggleRow(
            title = "⋮ in the Prediction Bar",
            subtitle = "A ⋮ button next to the clipboard opens the toolbar, with or without the Tools key",
            checked = inBar,
            onCheckedChange = { inBar = it; prefs.toolsButtonInBar = it },
            showDivider = false
        )
    }
}

/** Settings › Toolbar › Left / Right of Predictions: what can sit beside the predictions. */
val BAR_BUTTON_CHOICES = listOf(
    "none" to "None",
    "writing_tools" to "Writing Tools",
    "tools" to "⋮ Toolbar",
    "emoji" to "Emoji",
    "dictation" to "Dictation",
    "translate" to "Translate",
    "clipboard" to "Clipboard",
    "globe" to "Next Keyboard",
    "undo" to "Undo",
    "redo" to "Redo",
    "paste" to "Paste",
    "select_all" to "Select All",
    "left" to "Cursor Left",
    "right" to "Cursor Right",
    "incognito" to "Incognito",
    "float" to "Floating Keyboard",
    "settings" to "Keyboard Settings…",
)

private fun barButtonName(id: String) = BAR_BUTTON_CHOICES.firstOrNull { it.first == id }?.second ?: "None"

/** Every tool with a check mark; the picked ones can be moved up and down. */
@Composable
fun ToolbarToolsSheet(current: List<String>, onDone: (List<String>) -> Unit) {
    val dark = isSystemInDarkTheme()
    var picked by remember { mutableStateOf(current.filter { ToolCatalog.byId(it) != null }) }
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val context = LocalContext.current
    GlassSheet("Toolbar Tools", { onDone(picked) }, tag = "toolbar_sheet", actions = {
        GlassCapsuleButton("Reset", { picked = KeyboardPreferences.DEFAULT_TOOLS }); GlassCapsuleButton("Done", { onDone(picked) }, prominent = true)
    }) {
            Text("Tap to add or remove. ↑ ↓ change the order. Editing tools keep the bar open.", fontSize = 13.sp, color = sub,
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 10.dp))
            Column(Modifier.fillMaxWidth().glassInset().heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.6f).dp).verticalScroll(rememberScrollState())) {
                val ordered = picked.mapNotNull { ToolCatalog.byId(it) } + ToolCatalog.ALL.filter { it.id !in picked }
                for (item in ordered) {
                    val on = item.id in picked
                    val idx = picked.indexOf(item.id)
                    Row(
                        Modifier.fillMaxWidth().glassRowClick { picked = if (on) picked - item.id else picked + item.id }
                            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val res = context.resources.getIdentifier(item.icon, "drawable", context.packageName)
                        if (res != 0) androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(res), null,
                            tint = if (on) text else sub, modifier = Modifier.size(22.dp))
                        Text(item.label, fontSize = 16.sp, color = if (on) text else sub, modifier = Modifier.padding(start = 12.dp).weight(1f))
                        if (on) {
                            GlassIconButton(org.iosclone.keyboard.R.drawable.ic_set_up, "Move Up", {
                                picked = picked.toMutableList().also { java.util.Collections.swap(it, idx, idx - 1) }
                            }, size = 32.dp, enabled = idx > 0)
                            GlassIconButton(org.iosclone.keyboard.R.drawable.ic_set_down, "Move Down", {
                                picked = picked.toMutableList().also { java.util.Collections.swap(it, idx, idx + 1) }
                            }, Modifier.padding(horizontal = 8.dp), size = 32.dp, enabled = idx < picked.lastIndex)
                        }
                        GlassCheck(on, Modifier.padding(end = 6.dp))
                    }
                }
            }
    }
}

/** Clipboard › Keep Up To: how many unpinned clips the history keeps. */
@Composable
fun ClipboardKeepRow(prefs: KeyboardPreferences, dialogs: SettingsDialogs, showDivider: Boolean = true) {
    var max by remember { mutableIntStateOf(prefs.clipboardMaxItems) }
    val choices = org.iosclone.keyboard.clipboard.ClipboardDatabase.KEEP_CHOICES
    IOSSettingsActionRow(
        title = "Keep Up To",
        subtitle = "Unpinned clips kept in the history. Photos: up to 30",
        trailingText = "$max",
        onClick = {
            dialogs.sheet(IOSActionSheetSpec("Keep Up To", choices.map { "$it" }, choices.indexOf(max)) { which ->
                max = choices[which]; prefs.clipboardMaxItems = max
            })
        },
        showDivider = showDivider
    )
}

/** Clipboard › Delete Old Items. */
@Composable
fun ClipboardExpiryRow(prefs: KeyboardPreferences, dialogs: SettingsDialogs) {
    var minutes by remember { mutableIntStateOf(prefs.clipboardExpiryMinutes) }
    val choices = listOf(0 to "Never", 5 to "After 5 Minutes", 15 to "After 15 Minutes", 60 to "After 1 Hour", 1440 to "After 1 Day", 10080 to "After 1 Week")
    IOSSettingsActionRow(
        title = "Delete Old Clipboard Items",
        subtitle = "Pinned items always stay",
        trailingText = choices.firstOrNull { it.first == minutes }?.second ?: "${minutes} min",
        onClick = {
            dialogs.sheet(IOSActionSheetSpec("Delete Old Clipboard Items", choices.map { it.second }, choices.indexOfFirst { it.first == minutes }) { which ->
                minutes = choices[which].first; prefs.clipboardExpiryMinutes = minutes
            })
        }
    )
}

// ------------------------------------------------------------------ Languages tab

/** Keys & Popups: space bar text, link & email keys, symbol hints, popup order, custom layouts. */
@Composable
fun KeysPopupsSection(
    prefs: KeyboardPreferences, dialogs: SettingsDialogs,
    popupDelay: Int = prefs.longPressDelayMs, onPopupDelay: (Int) -> Unit = { prefs.longPressDelayMs = it },
    onQuickSymbols: () -> Unit = {}
) {
    var spaceText by remember { mutableStateOf(prefs.spaceBarText) }
    var webKeys by remember { mutableStateOf(prefs.webKeys) }
    var numberPad by remember { mutableStateOf(prefs.numberPad) }
    var hints by remember { mutableStateOf(prefs.symbolHints) }
    var order by remember { mutableStateOf(prefs.popupOrder) }
    var layoutsTick by remember { mutableIntStateOf(0) }
    val orders = listOf("hint" to "Hint First", "accents" to "Accents First", "mine" to "Yours First")
    val context = LocalContext.current
    IOSSectionHeader(title = "Keys & Popups")
    run {
    IOSGroupedCard {
        // Fewer taps (Reddit): numbers and symbols one hold away on the letters, with quick popups.
        IOSSettingsActionRow(
            title = "Numbers & Symbols on Letters",
            subtitle = "One tap: hold q–p for 1–0 and the other letters for symbols like @ # & ( ) ! ?, with popups after 200 ms",
            showChevron = false,
            onClick = {
                prefs.longPressNumbers = true
                prefs.symbolHints = true
                prefs.longPressDelayMs = 200
                hints = true
                onPopupDelay(200)
                onQuickSymbols()
                toast(context, "Numbers and symbols are now on the letter keys")
            }
        )
        IOSSettingsSliderRow(
            title = "Popup Delay",
            value = popupDelay.toFloat(),
            valueRange = 100f..900f,
            onValueChange = { onPopupDelay((it / 25f).toInt() * 25) },
            valueDisplay = "$popupDelay ms"
        )
        IOSSettingsActionRow(
            title = "Space Bar Text",
            subtitle = spaceText.ifBlank { "Your own word on the space bar (empty like iOS)" },
            onClick = {
                dialogs.alert(IOSAlertSpec(title = "Space Bar Text", message = "Up to 24 characters. Leave empty for a plain space bar.",
                    inputInitial = spaceText, inputHint = "space", confirmText = "Save", dismissText = "Cancel") { v ->
                    prefs.spaceBarText = v.trim(); spaceText = prefs.spaceBarText; PreviewTick.bump()
                })
            }
        )
        IOSSettingsToggleRow(
            title = "Link & Email Keys",
            subtitle = "Address fields get / and . next to the space bar, email fields @ and . (like iOS). Hold . for .com, .org, .net…",
            checked = webKeys,
            onCheckedChange = { webKeys = it; prefs.webKeys = it }
        )
        IOSSettingsToggleRow(
            title = "Number Pad",
            subtitle = "Fields that only take numbers get big number keys (like iOS). ABC goes back to the letters",
            checked = numberPad,
            onCheckedChange = { numberPad = it; prefs.numberPad = it }
        )
        IOSSettingsToggleRow(
            title = "Symbol Hints",
            subtitle = "Small symbols on the letter keys; hold a key for its symbol (Gboard style)",
            checked = hints,
            onCheckedChange = { hints = it; prefs.symbolHints = it }
        )
        IOSSettingsActionRow(
            title = "Popup Order",
            subtitle = "What comes first when you hold a key. Set a key's own hint in Customize Keys",
            trailingText = orders.firstOrNull { it.first == order }?.second,
            onClick = {
                dialogs.sheet(IOSActionSheetSpec("Popup Order", orders.map { it.second }, orders.indexOfFirst { it.first == order }) { which ->
                    order = orders[which].first; prefs.popupOrder = order
                })
            }
        )
        IOSSettingsActionRow(
            title = "Custom Layouts",
            subtitle = "Your own letters, 123 and #+= pages from text or a JSON file",
            trailingText = if (layoutsTick >= 0 && customPages(prefs).isNotEmpty()) "Custom" else "Standard",
            onClick = { dialogs.overlay { CustomLayoutsSheet(prefs, dialogs) { dialogs.close(); layoutsTick++ } } },
            showDivider = false
        )
    }
    }
}

private fun customPages(prefs: KeyboardPreferences): List<String> =
    (listOf("numbers", "symbols") + LanguageLayout.entries.map { "letters_" + it.name }).filter { prefs.customPage(it) != null }

/** The three pages of the current keyboard, each editable, importable, exportable and resettable. */
@Composable
fun CustomLayoutsSheet(prefs: KeyboardPreferences, dialogs: SettingsDialogs, onDone: () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val lang = prefs.activeLanguage
    var tick by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<String?>(null) }
    var target by remember { mutableStateOf("numbers") }
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val t = try { context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } } catch (_: Exception) { null }
        val problem = t?.let { CustomLayouts.problem(it) } ?: "Couldn't open that file."
        if (t != null && CustomLayouts.problem(t) == null) { prefs.setCustomPage(target, t); tick++; toast(context, "Layout imported") }
        else dialogs.alert(IOSAlertSpec(title = "Couldn't Use This Layout", message = problem, confirmText = "OK"))
    }
    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val body = prefs.customPage(target) ?: CustomLayouts.defaultText(target.substringBefore('_'), lang)
        try { context.contentResolver.openOutputStream(uri)?.use { it.write(body.toByteArray()) }; toast(context, "Layout saved") } catch (_: Exception) {}
    }
    val pages = listOf("letters_" + lang.name to tr("Letters ({0})").replace("{0}", lang.shortName), "numbers" to tr("123 Page"), "symbols" to tr("#+= Page"))
    GlassSheet("Custom Layouts", onDone, tag = "custom_layouts", actions = {
        GlassCapsuleButton("Done", onDone, prominent = true)
    }) {
            Text(
                "One row per line, keys split by spaces. Add a key's hold popup after a bar: e|é,è,ê. Shift, delete and the bottom row are added for you. JSON works too.",
                fontSize = 13.sp, color = sub, modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp)
            )
            tick.hashCode()
            Column(Modifier.fillMaxWidth().glassInset()) {
            for ((page, name) in pages) {
                val custom = prefs.customPage(page) != null
                IOSSettingsActionRow(title = name, trailingText = if (custom) "Custom" else "Standard", showDivider = page != pages.last().first, onClick = {
                        target = page
                        val opts = listOf("Edit", "Import from File", "Save to File") + if (custom) listOf("Use Standard Layout") else emptyList()
                        dialogs.sheet(IOSActionSheetSpec(name, opts) { which ->
                            when (which) {
                                0 -> editing = page
                                1 -> importLauncher.launch(arrayOf("text/plain", "application/json", "application/octet-stream", "*/*"))
                                2 -> exportLauncher.launch("$page.txt")
                                3 -> { prefs.setCustomPage(page, null); tick++ }
                            }
                        })
                })
            }
            }
            Spacer(Modifier.height(8.dp))
    }
    editing?.let { page ->
        LayoutTextEditor(
            title = pages.firstOrNull { it.first == page }?.second ?: page,
            initial = prefs.customPage(page) ?: CustomLayouts.defaultText(page.substringBefore('_'), lang),
            onCancel = { editing = null },
            onSave = { t -> prefs.setCustomPage(page, t); editing = null; tick++ }
        )
    }
}

/** A text box for a layout, checked as you type. */
@Composable
fun LayoutTextEditor(title: String, initial: String, onCancel: () -> Unit, onSave: (String) -> Unit) = CompactDialogText {
    val dark = isSystemInDarkTheme()
    var value by remember { mutableStateOf(initial) }
    val problem = CustomLayouts.problem(value)
    val text = if (dark) IOSDarkText else IOSLightText
    androidx.activity.compose.BackHandler { onCancel() }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (dark) 0.55f else 0.32f)).tapOutsideToClose(onCancel),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.systemBarsPadding().imePadding().padding(16.dp).widthIn(max = 460.dp).fillMaxWidth()
                .glassPanel(dark, RoundedCornerShape(34.dp))
                .keepTapsInside().padding(20.dp).testTag("layout_editor_text")
        ) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = text)
            Spacer(Modifier.height(10.dp))
            BasicTextField(
                value = value,
                onValueChange = { value = it },
                textStyle = TextStyle(color = text, fontSize = 15.sp, fontFamily = FontFamily.Monospace, lineHeight = 22.sp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 260.dp).glassField().padding(horizontal = 14.dp, vertical = 12.dp).testTag("layout_text")
            )
            Text(problem ?: tr("Looks good."), fontSize = 12.sp, color = if (problem != null) Color(0xFFFF3B30) else Color(0xFF34C759),
                modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassWideButton("Cancel", onCancel, Modifier.weight(1f))
                GlassWideButton("Save", { onSave(value) }, Modifier.weight(1f), GlassTone.PROMINENT, enabled = problem == null)
            }
        }
    }
}

/** Word Lists: import a list of words for a keyboard language (with a preview), edit, export or delete it. */
@Composable
fun WordListsSection(prefs: KeyboardPreferences, dialogs: SettingsDialogs) {
    val context = LocalContext.current
    var lists by remember { mutableStateOf(ImportedDictionaries.list(context)) }
    var target by remember { mutableStateOf(prefs.activeLanguage) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun reload(lang: LanguageLayout) {
        lists = ImportedDictionaries.list(context)
        org.iosclone.keyboard.dictionary.DictionaryEngine.shared(context).reloadLanguage(lang)
    }
    fun save(lang: LanguageLayout, parsed: ImportedDictionaries.Parsed, merge: Boolean) {
        scope.launch {
            val n = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val count = ImportedDictionaries.save(context, lang, parsed.words, merge)
                if (parsed.shortcuts.isNotEmpty()) {
                    val repl = org.iosclone.keyboard.dictionary.TextReplacementManager(context)
                    for ((k, v) in parsed.shortcuts) repl.addOrUpdateShortcut(k, v)
                }
                count
            }
            reload(lang)
            dialogs.alert(IOSAlertSpec(title = "Word List Added", message = tr("{0} words for {1}.").replace("{0}", "%,d".format(n)).replace("{1}", lang.shortName), confirmText = "OK"))
        }
    }
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val lang = target
        scope.launch {
            val parsed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }?.let { ImportedDictionaries.parse(it) }
                } catch (_: Exception) { null }
            }
            if (parsed == null || parsed.words.isEmpty()) {
                dialogs.alert(IOSAlertSpec(title = "No Words Found", message = "Use a text file with one word per line (a number after each word is fine), or an Android dictionary .txt file.", confirmText = "OK"))
                return@launch
            }
            val newCount = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val engine = org.iosclone.keyboard.dictionary.DictionaryEngine.shared(context)
                parsed.words.keys.count { w -> try { !engine.isKnownWord(w) } catch (_: Exception) { true } }
            }
            dialogs.alert(importPreview(parsed, newCount, lang, ImportedDictionaries.has(context, lang),
                onAdd = { save(lang, parsed, merge = true) }, onReplace = { save(lang, parsed, merge = false) }))
        }
    }
    IOSSectionHeader(title = "Word Lists")
    IOSGroupedCard {
        IOSSettingsActionRow(
            title = "Import Word List",
            subtitle = "Add your own words to a keyboard: a text file, one word per line",
            onClick = {
                val langs = prefs.enabledLanguages.filter { ImportedDictionaries.canImport(it) }.ifEmpty { LanguageLayout.entries.filter { ImportedDictionaries.canImport(it) } }
                dialogs.sheet(IOSActionSheetSpec("Import Word List", langs.map { it.localName }) { which ->
                    target = langs[which]
                    launcher.launch(arrayOf("text/plain", "text/*", "text/csv", "application/zip", "application/json", "application/octet-stream", "*/*"))
                })
            },
        )
        IOSSettingsActionRow(
            title = "Add Word…",
            subtitle = "One word for a keyboard: it is suggested and never corrected",
            onClick = {
                val langs = prefs.enabledLanguages.filter { ImportedDictionaries.canImport(it) }
                fun ask(lang: LanguageLayout) = dialogs.alert(IOSAlertSpec(title = "Add Word…", inputInitial = "", inputHint = "Word", confirmText = "Add", dismissText = "Cancel") { w ->
                    if (ImportedDictionaries.addWord(context, lang, w)) {
                        org.iosclone.keyboard.dictionary.DictionaryEngine.shared(context).unblockWord(w)
                        reload(lang)
                    }
                })
                if (langs.size > 1) dialogs.sheet(IOSActionSheetSpec("Add Word…", langs.map { it.localName }) { which -> ask(langs[which]) })
                else langs.firstOrNull()?.let { ask(it) }
            }
        )
        IOSSettingsActionRow(
            title = "Blocked Words",
            subtitle = "Words you asked never to be suggested",
            onClick = { dialogs.overlay { BlockedWordsSheet { dialogs.close() } } },
            showDivider = lists.isNotEmpty()
        )
        lists.forEachIndexed { i, (lang, n) ->
            IOSSettingsActionRow(
                title = lang.localName,
                subtitle = tr("{0} words").replace("{0}", "%,d".format(n)),
                onClick = {
                    dialogs.sheet(IOSActionSheetSpec(lang.localName, listOf("Edit Words…", "Export…", "Delete List")) { which ->
                        when (which) {
                            0 -> dialogs.overlay { WordListEditorSheet(lang, dialogs) { dialogs.close(); reload(lang) } }
                            1 -> shareWordList(context, lang)
                            else -> dialogs.alert(IOSAlertSpec(title = tr("Delete {0}?").replace("{0}", lang.shortName), confirmText = "Delete", dismissText = "Cancel", destructive = true) {
                                ImportedDictionaries.delete(context, lang)
                                reload(lang)
                            })
                        }
                    })
                },
                showDivider = i < lists.lastIndex
            )
        }
    }
}

/** The preview before a word list is saved: how many words, the first ones, what was left out. */
internal fun importPreview(parsed: ImportedDictionaries.Parsed, newCount: Int, lang: LanguageLayout, hasList: Boolean,
                           onAdd: () -> Unit, onReplace: () -> Unit): IOSAlertSpec {
    val first = parsed.words.keys.take(20).joinToString(", ")
    val reasons = listOf("empty" to "empty", "comment" to "comments or headers", "too long" to "too long", "not letters" to "not words")
    val skipped = reasons.mapNotNull { (k, label) -> parsed.skipped[k]?.let { "$it ${tr(label)}" } }
    val msg = buildString {
        append(tr("{0} words for {1}.").replace("{0}", "%,d".format(parsed.words.size)).replace("{1}", lang.shortName))
        append("\n").append(tr("New to the keyboard: {0}").replace("{0}", "%,d".format(newCount)))
        if (skipped.isNotEmpty()) append("\n").append(tr("Lines left out: {0}").replace("{0}", skipped.joinToString(", ")))
        if (parsed.shortcuts.isNotEmpty()) append("\n").append(tr("{0} shortcuts go to Text Replacement").replace("{0}", "${parsed.shortcuts.size}"))
        append("\n\n").append(first).append(if (parsed.words.size > 20) "…" else "")
    }
    return if (hasList) IOSAlertSpec(title = "Import Word List", message = msg, confirmText = "Add to Your List", dismissText = "Cancel",
        neutralText = "Replace Your List", onNeutral = onReplace) { onAdd() }
    else IOSAlertSpec(title = "Import Word List", message = msg, confirmText = "Import", dismissText = "Cancel") { onAdd() }
}

/** Export…: the list as a .txt through the share sheet. */
private fun shareWordList(context: android.content.Context, lang: LanguageLayout) {
    try {
        val dir = java.io.File(context.cacheDir, "share").apply { mkdirs() }
        val f = java.io.File(dir, "word-list-${lang.name.lowercase()}.txt")
        f.writeText(ImportedDictionaries.exportText(context, lang))
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, tr("Export…")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        Toast.makeText(context, tr("Couldn't open that file."), Toast.LENGTH_SHORT).show()
    }
}

/** Blocked Words: the words the bar leaves out; × suggests one again. */
@Composable
fun BlockedWordsSheet(onDone: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    var words by remember { mutableStateOf(org.iosclone.keyboard.dictionary.UserDictionaryDb.getInstance(context).getAllBlockedWords()) }
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    GlassSheet("Blocked Words", onDone, tag = "blocked_words", actions = { GlassCapsuleButton("Done", onDone, prominent = true) }) {
        if (words.isEmpty()) Text(tr("Hold a word in the prediction bar and choose Don’t Suggest to block it."), fontSize = 15.sp, color = sub,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp))
        else androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().glassInset().heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.55f).dp)) {
            items(words.size) { i ->
                val w = words[i]
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(w, fontSize = 16.sp, color = text, modifier = Modifier.weight(1f))
                    GlassIconButton(org.iosclone.keyboard.R.drawable.ic_set_trash, "Delete", {
                        org.iosclone.keyboard.dictionary.DictionaryEngine.shared(context).unblockWord(w)
                        words = words - w
                    }, size = 34.dp, tone = GlassTone.RED)
                }
            }
        }
    }
}

/** Word List editor: search, delete with ×, Add Word…. */
@Composable
fun WordListEditorSheet(lang: LanguageLayout, dialogs: SettingsDialogs, onDone: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    var words by remember { mutableStateOf(ImportedDictionaries.wordList(context, lang)) }
    var query by remember { mutableStateOf("") }
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    GlassSheet(lang.localName, onDone, tag = "word_list_editor", actions = {
        GlassCapsuleButton("Add Word…", {
            dialogs.alert(IOSAlertSpec(title = "Add Word…", inputInitial = "", inputHint = "Word", confirmText = "Add", dismissText = "Cancel") { w ->
                if (ImportedDictionaries.addWord(context, lang, w)) words = ImportedDictionaries.wordList(context, lang)
            })
        })
        GlassCapsuleButton("Done", onDone, prominent = true)
    }) {
            BasicTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                textStyle = TextStyle(fontFamily = SettingsFont, fontSize = 16.sp, color = text),
                modifier = Modifier.fillMaxWidth().glassField().padding(horizontal = 14.dp, vertical = 12.dp).testTag("word_list_search"),
                decorationBox = { inner -> Box { if (query.isEmpty()) Text("Search", fontSize = 16.sp, color = sub); inner() } }
            )
            val shown = remember(words, query) { (if (query.isBlank()) words else words.filter { it.contains(query.trim(), ignoreCase = true) }).take(500) }
            Text(tr("{0} words").replace("{0}", "%,d".format(words.size)), fontSize = 13.sp, color = sub, modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp))
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().glassInset().heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.55f).dp)) {
                items(shown.size) { i ->
                    val w = shown[i]
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(w, fontSize = 16.sp, color = text, modifier = Modifier.weight(1f))
                        GlassIconButton(org.iosclone.keyboard.R.drawable.ic_set_trash, "Delete", {
                            ImportedDictionaries.removeWord(context, lang, w)
                            words = words - w
                        }, size = 34.dp, tone = GlassTone.RED)
                    }
                }
            }
    }
}

/**
 * Settings › GIFs: off by default, and only with the user's own free GIPHY key (kept in
 * its own preferences file, which backups and Share My Setup leave out).
 */
@Composable
fun GifsSection(prefs: KeyboardPreferences, dialogs: SettingsDialogs) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(prefs.gifsEnabled) }
    var service by remember { mutableStateOf(prefs.gifProvider) }
    var hasKey by remember { mutableStateOf(org.iosclone.keyboard.gif.GifSecrets.apiKey(context, prefs.gifProvider).isNotBlank()) }
    var rating by remember { mutableStateOf(prefs.gifRating) }
    val ratings = listOf("g" to "G", "pg" to "PG", "pg-13" to "PG-13")
    val services = listOf("giphy" to "GIPHY", "klipy" to "KLIPY")
    fun keySheet() {
        if (service == "klipy") {
            dialogs.alert(IOSAlertSpec(
                title = "Get a free KLIPY key",
                message = "1. Tap Open KLIPY Partner Panel and sign up (it’s free).\n2. Go to API Keys and create a platform for Android.\n3. Copy the key, come back and paste it below.\n\nTesting keys allow 100 requests an hour. Your searches go straight from your phone to KLIPY.",
                inputInitial = org.iosclone.keyboard.gif.GifSecrets.apiKey(context, "klipy"),
                inputHint = "Paste your KLIPY key",
                inputPassword = true,
                confirmText = "Save",
                dismissText = "Cancel",
                neutralText = "Open KLIPY Partner Panel",
                onNeutral = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://partner.klipy.com/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {}
                },
                onConfirm = { key ->
                    org.iosclone.keyboard.gif.GifSecrets.setApiKey(context, key, "klipy")
                    hasKey = key.isNotBlank()
                    if (hasKey) Toast.makeText(context, tr("API Key saved"), Toast.LENGTH_SHORT).show()
                }
            ))
            return
        }
        dialogs.alert(IOSAlertSpec(
            title = "Get a free GIPHY key",
            message = "1. Tap Open GIPHY Developers and sign up (it’s free).\n2. Tap Create an API Key, choose API, give it any name (for example “My Keyboard”) and pick Android.\n3. Copy the key, come back and paste it below.\n\nFree keys allow 100 searches an hour. Your searches go straight from your phone to GIPHY.",
            inputInitial = org.iosclone.keyboard.gif.GifSecrets.apiKey(context),
            inputHint = "Paste your GIPHY key",
            inputPassword = true,
            confirmText = "Save",
            dismissText = "Cancel",
            neutralText = "Open GIPHY Developers",
            onNeutral = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://developers.giphy.com/dashboard/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {}
            },
            onConfirm = { key ->
                org.iosclone.keyboard.gif.GifSecrets.setApiKey(context, key)
                hasKey = key.isNotBlank()
                if (hasKey) Toast.makeText(context, tr("API Key saved"), Toast.LENGTH_SHORT).show()
            }
        ))
    }
    IOSSectionHeader(title = "GIFs")
    IOSGroupedCard {
        IOSSettingsToggleRow(
            title = "GIFs",
            subtitle = "Search GIPHY or KLIPY from the emoji page, with your own free key",
            checked = enabled,
            onCheckedChange = {
                enabled = it
                prefs.gifsEnabled = it
                if (it && !hasKey) keySheet()
            }
        )
        if (enabled) {
            IOSSettingsActionRow(
                title = "GIF Service",
                trailingText = services.firstOrNull { it.first == service }?.second ?: "GIPHY",
                onClick = {
                    dialogs.sheet(IOSActionSheetSpec("GIF Service", services.map { it.second }, services.indexOfFirst { it.first == service }) { which ->
                        service = services[which].first; prefs.gifProvider = service
                        hasKey = org.iosclone.keyboard.gif.GifSecrets.apiKey(context, service).isNotBlank()
                    })
                }
            )
            IOSSettingsActionRow(
                title = "API Key",
                trailingText = if (hasKey) "Configured" else "Not Set",
                onClick = { keySheet() }
            )
            IOSSettingsActionRow(
                title = "Test Key",
                showChevron = false,
                onClick = {
                    val provider = org.iosclone.keyboard.gif.GifSecrets.provider(context, true, prefs.gifRating, "en", service = service)
                    if (provider == null) keySheet() else {
                        val main = android.os.Handler(android.os.Looper.getMainLooper())
                        Thread {
                            val msg = try {
                                provider.trending(0); tr("Key works")
                            } catch (e: Exception) { org.iosclone.keyboard.view.GifPanelView.errorText(e) }
                            main.post { Toast.makeText(context, msg, Toast.LENGTH_LONG).show() }
                        }.start()
                    }
                }
            )
            IOSSettingsActionRow(
                title = "Content Rating",
                trailingText = ratings.firstOrNull { it.first == rating }?.second ?: "PG",
                showDivider = false,
                onClick = {
                    dialogs.sheet(IOSActionSheetSpec("Content Rating", ratings.map { it.second }, ratings.indexOfFirst { it.first == rating }) { which ->
                        rating = ratings[which].first; prefs.gifRating = rating
                    })
                }
            )
        }
    }
}


/**
 * Settings › Text Replacement › My Email Addresses (1.7.0): the addresses the keyboard learned
 * (typed twice) or that were added here. Tap one to delete it.
 */
@Composable
internal fun MyEmailAddressesRow(onSheet: (IOSActionSheetSpec) -> Unit, onAlert: (IOSAlertSpec) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val memory = remember { org.iosclone.keyboard.dictionary.EmailMemory(context) }
    var known by remember { mutableStateOf(memory.known()) }
    IOSSettingsActionRow(
        title = "My Email Addresses",
        subtitle = "Offered in the bar when you type them. Learned after you type one twice.",
        trailingText = "${known.size}",
        onClick = {
            known = memory.known()
            onSheet(IOSActionSheetSpec("My Email Addresses", listOf(tr("Add Email Address…")) + known) { which ->
                if (which == 0) {
                    onAlert(IOSAlertSpec(
                        title = "Add Email Address",
                        inputHint = "name@example.com",
                        inputInitial = "",
                        confirmText = "Add",
                        dismissText = "Cancel",
                        onConfirm = { raw ->
                            val a = raw.trim()
                            if (org.iosclone.keyboard.dictionary.EmailMemory.PATTERN.matches(a)) {
                                memory.add(a); known = memory.known()
                            } else android.widget.Toast.makeText(context, tr("That isn’t an email address"), android.widget.Toast.LENGTH_SHORT).show()
                        }
                    ))
                } else {
                    val a = known[which - 1]
                    onAlert(IOSAlertSpec(
                        title = tr("Delete “{0}”?").replace("{0}", a),
                        confirmText = "Delete",
                        dismissText = "Cancel",
                        destructive = true,
                        onConfirm = { memory.remove(a); known = memory.known() }
                    ))
                }
            })
        },
        showDivider = false
    )
}

/** Clipboard page: login codes from notifications, offered in the bar. Off until turned on and allowed. */
@Composable
fun CodesFromNotificationsRow(prefs: KeyboardPreferences, dialogs: SettingsDialogs) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(prefs.codesFromNotifications) }
    var allowed by remember { mutableStateOf(org.iosclone.keyboard.codes.CodeNotificationService.allowed(context)) }
    // Back from Android's page: the row says at once whether it works now.
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        allowed = org.iosclone.keyboard.codes.CodeNotificationService.allowed(context)
        onPauseOrDispose { }
    }
    fun ask() = dialogs.alert(IOSAlertSpec(
        title = "Allow Notification Access",
        message = "Turn on iOS Keyboard on the next screen. If Android says the setting is restricted, open the phone's Settings › Apps › iOS Keyboard, tap ⋮ and choose Allow restricted settings, then try again.\n\nNotifications are read on your phone only, to find a code. Nothing is saved or sent.",
        confirmText = "Open Settings", dismissText = "Cancel"
    ) { org.iosclone.keyboard.codes.CodeNotificationService.openAccess(context) })
    IOSSettingsToggleRow(
        title = "Codes from Notifications",
        subtitle = when {
            on && !allowed -> "Waiting for notification access. Tap the row below to allow it"
            android.os.Build.VERSION.SDK_INT >= 35 -> "When a login code arrives, the bar offers to paste it. Android 15 and newer hide some codes from apps, so it may miss a few"
            else -> "When a login code arrives in a notification, the bar offers to paste it"
        },
        checked = on,
        onCheckedChange = {
            on = it; prefs.codesFromNotifications = it
            if (!it) org.iosclone.keyboard.codes.CodeBox.clear()
            else if (allowed) org.iosclone.keyboard.codes.CodeNotificationService.wake(context) else ask()
        }
    )
    if (on) IOSSettingsActionRow(
        title = "Notification Access",
        trailingText = if (allowed) "Allowed" else "Not allowed",
        onClick = { if (allowed) org.iosclone.keyboard.codes.CodeNotificationService.openAccess(context) else ask() }
    )
}
