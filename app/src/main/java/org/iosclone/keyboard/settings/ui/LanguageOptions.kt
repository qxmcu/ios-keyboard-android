package org.iosclone.keyboard.settings.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.settings.KeyboardPreferences

/** Settings › Keyboards › Vietnamese / Kazakh / Persian (1.7.0): shown only when that keyboard is added. */
@Composable
fun LanguageOptionsSection(prefs: KeyboardPreferences, enabled: List<LanguageLayout>, dialogs: SettingsDialogs) {
    if (LanguageLayout.QWERTY in enabled) {
        var region by remember { mutableStateOf(prefs.englishRegion) }
        IOSSectionHeader(title = "English")
        IOSGroupedCard {
            IOSSettingsActionRow(
                title = "Region",
                subtitle = "UK puts £ on the 123 page, with \$ on long-press",
                trailingText = if (region == "gb") "UK (£)" else "US (\$)",
                showDivider = false,
                onClick = {
                    dialogs.sheet(IOSActionSheetSpec("Region", listOf("US (\$)", "UK (£)"), if (region == "gb") 1 else 0) { which ->
                        region = if (which == 1) "gb" else "us"; prefs.englishRegion = region
                    })
                }
            )
        }
    }
    if (LanguageLayout.VIETNAMESE in enabled) {
        var method by remember { mutableStateOf(prefs.viMethod) }
        var style by remember { mutableStateOf(prefs.viToneStyle) }
        var english by remember { mutableStateOf(prefs.viEnglishPassthrough) }
        IOSSectionHeader(title = "Vietnamese")
        IOSGroupedCard {
            IOSSettingsActionRow(
                title = "Typing Method",
                subtitle = "Telex: aa → â, dd → đ, s f r x j for tones. VNI: numbers 1–9.",
                trailingText = if (method == "vni") "VNI" else "Telex",
                onClick = {
                    dialogs.sheet(IOSActionSheetSpec("Typing Method", listOf("Telex", "VNI"), if (method == "vni") 1 else 0) { which ->
                        method = if (which == 1) "vni" else "telex"; prefs.viMethod = method
                    })
                }
            )
            IOSSettingsActionRow(
                title = "Tone Placement",
                trailingText = if (style == "classic") "Classic (hòa)" else "Modern (hoà)",
                onClick = {
                    dialogs.sheet(IOSActionSheetSpec("Tone Placement", listOf("Modern (hoà)", "Classic (hòa)"), if (style == "classic") 1 else 0) { which ->
                        style = if (which == 1) "classic" else "modern"; prefs.viToneStyle = style
                    })
                }
            )
            IOSSettingsToggleRow(
                title = "English Words Stay as Typed",
                subtitle = "pass, test and boss stay English when you finish the word",
                checked = english,
                onCheckedChange = { english = it; prefs.viEnglishPassthrough = it },
                showDivider = false
            )
        }
    }
    if (LanguageLayout.JAPANESE in enabled) {
        var method by remember { mutableStateOf(prefs.jaMethod) }
        IOSSectionHeader(title = "Japanese")
        IOSGroupedCard {
            IOSSettingsActionRow(
                title = "Keys",
                subtitle = "Kana: twelve big keys. Tap あ, or flick it left, up, right or down for い う え お.",
                trailingText = if (method == "kana") "Kana" else "Romaji",
                showDivider = false,
                onClick = {
                    dialogs.sheet(IOSActionSheetSpec("Keys", listOf("Romaji", "Kana"), if (method == "kana") 1 else 0) { which ->
                        method = if (which == 1) "kana" else "romaji"; prefs.jaMethod = method
                    })
                }
            )
        }
    }
    if (LanguageLayout.KAZAKH in enabled) {
        var compact by remember { mutableStateOf(prefs.customLetterRows(LanguageLayout.KAZAKH) == KeyboardLayoutFactory.KAZAKH_COMPACT) }
        IOSSectionHeader(title = "Kazakh")
        IOSGroupedCard {
            IOSSettingsToggleRow(
                title = "Kazakh Letter Row",
                subtitle = "ә і ң ғ ү ұ қ ө һ in a row of their own. Off: hold а, ы, н, г, у, к, о or х.",
                checked = !compact,
                onCheckedChange = { compact = !it; prefs.setCustomLetterRows(LanguageLayout.KAZAKH, if (it) null else KeyboardLayoutFactory.KAZAKH_COMPACT) },
                showDivider = false
            )
        }
    }
    if (LanguageLayout.PERSIAN in enabled) {
        var digits by remember { mutableStateOf(prefs.faPersianDigits) }
        IOSSectionHeader(title = "Persian")
        IOSGroupedCard {
            IOSSettingsToggleRow(
                title = "Persian Digits",
                subtitle = "۱۲۳ on the number page, with 123 on long-press",
                checked = digits,
                onCheckedChange = { digits = it; prefs.faPersianDigits = it },
                showDivider = false
            )
        }
    }
}
