package org.iosclone.keyboard.settings.ui

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowInsetsControllerCompat
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.theme.ThemeMode
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import org.iosclone.keyboard.R

val IOSGreen = Color(0xFF34C759)
/**
 * The app's accent: graphite, not blue (Liquid Glass look: neutral greys and glass).
 * Kept under the old names so every screen follows: near-black in light mode, soft
 * white in dark mode.
 */
val IOSBlue = Color(0xFF1C1C1E)
val IOSBlueDark = Color(0xFFF2F2F7)

/** Accent for the current mode (text buttons, checkmarks, selection rings, sliders). */
fun glassAccent(dark: Boolean): Color = if (dark) IOSBlueDark else IOSBlue
/** Text and symbols on top of [glassAccent]. */
fun onGlassAccent(dark: Boolean): Color = if (dark) Color(0xFF1C1C1E) else Color.White
fun glassRed(dark: Boolean): Color = if (dark) Color(0xFFFF453A) else Color(0xFFE5372C)

/** Liquid Glass surfaces: card fill, its bright top edge, and the grey fill of buttons and fields. */
fun glassCard(dark: Boolean): Color = if (dark) Color(0xFF1D1D1F) else Color(0xFFFFFFFF)
fun glassEdge(dark: Boolean): Color = if (dark) Color(0x24FFFFFF) else Color(0xE6FFFFFF)
fun glassCapsule(dark: Boolean): Color = if (dark) Color(0x3D787880) else Color(0x1A787880)

/** A card's body: a touch lighter at the top, as if lit from above. */
fun glassCardBrush(dark: Boolean): Brush =
    if (dark) Brush.verticalGradient(listOf(Color(0xFF242427), Color(0xFF1B1B1D)))
    else Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFFBFBFD)))
/** The thin light rim around glass: bright above, fading out below. */
fun glassRim(dark: Boolean): Brush =
    if (dark) Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x0FFFFFFF)))
    else Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0x14000000)))

val IOSLightBackground = Color(0xFFF2F2F7)
val IOSLightCardBackground = Color(0xFFFFFFFF)
val IOSLightSeparator = Color(0xFFC6C6C8)
val IOSLightText = Color(0xFF111113)
val IOSLightTextSecondary = Color(0xFF75757C)

val IOSDarkBackground = Color(0xFF000000)
val IOSDarkCardBackground = Color(0xFF1C1C1E)
val IOSDarkSeparator = Color(0xFF3F3F43)
val IOSDarkText = Color(0xFFFFFFFF)
val IOSDarkTextSecondary = Color(0xFF98989F)

fun iosText(dark: Boolean): Color = if (dark) IOSDarkText else IOSLightText
fun iosSecondary(dark: Boolean): Color = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary

/** Inter (SIL OFL): the open typeface closest to Apple's; other scripts use the phone's own font. */
@OptIn(ExperimentalTextApi::class)
val SettingsFont: FontFamily = FontFamily(
    listOf(400, 500, 600, 700).map { w ->
        Font(R.font.inter, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
    }
)

private val base = TextStyle(fontFamily = SettingsFont, letterSpacing = (-0.012).em, lineHeight = 1.3.em)

private val LightColorScheme = lightColorScheme(
    primary = IOSBlue,
    background = IOSLightBackground,
    surface = IOSLightCardBackground,
    onPrimary = Color.White,
    onBackground = IOSLightText,
    onSurface = IOSLightText
)

private val DarkColorScheme = darkColorScheme(
    primary = IOSBlueDark,
    background = IOSDarkBackground,
    surface = IOSDarkCardBackground,
    onPrimary = Color(0xFF1C1C1E),
    onBackground = IOSDarkText,
    onSurface = IOSDarkText
)

/** Settings follows Appearance › Theme, live: Light and Dark hold here too, Match System goes with the phone. */
@Composable
fun IOSSettingsTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    var mode by remember { mutableStateOf(KeyboardPreferences(context).themeMode) }
    DisposableEffect(context) {
        val prefs = context.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == "theme_mode") mode = KeyboardPreferences(context).themeMode
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        mode = KeyboardPreferences(context).themeMode
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val system = LocalConfiguration.current
    val dark = if (mode == ThemeMode.SYSTEM) isSystemInDarkTheme() else mode == ThemeMode.DARK
    val configuration = remember(system, dark) {
        Configuration(system).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
    }
    // The clock and battery stay readable on it.
    (context as? Activity)?.window?.let { w ->
        SideEffect {
            WindowInsetsControllerCompat(w, w.decorView).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
        }
    }
    CompositionLocalProvider(LocalConfiguration provides configuration) {
        MaterialTheme(
            colorScheme = if (dark) DarkColorScheme else LightColorScheme,
            typography = Typography(bodyLarge = base),
            content = content
        )
    }
}
