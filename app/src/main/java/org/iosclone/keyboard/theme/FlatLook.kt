package org.iosclone.keyboard.theme

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

object FlatLook {
    private const val ON = "surface_b"
    private const val BEFORE = "surface_b_before"

    private val keys: Map<String, Any> = mapOf(
        "keys_below_keyboard" to false, "show_globe_in_row" to false, "emoji_key_in_row" to true, "emoji_row_v160" to true,
        "show_comma_key" to true, "show_period_key" to true, "gboard_symbols" to true, "long_press_numbers" to true,
        "show_mic_key" to false, "bar_left_button" to "tools", "bar_right_button" to "dictation"
    )

    private fun prefs(context: Context): SharedPreferences = context.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE)

    fun isOn(context: Context): Boolean = prefs(context).getBoolean(ON, false)

    /** Switches over, or back to exactly what was set before. */
    fun toggle(context: Context): Boolean {
        val p = prefs(context)
        val on = !p.getBoolean(ON, false)
        val e = p.edit().putBoolean(ON, on)
        if (on) {
            val before = JSONObject()
            for (k in keys.keys) p.all[k]?.let { before.put(k, it) }
            e.putString(BEFORE, before.toString())
            put(e, keys)
        } else {
            val before = try { JSONObject(p.getString(BEFORE, "{}")!!) } catch (_: Exception) { JSONObject() }
            for (k in keys.keys) if (!before.has(k)) e.remove(k)
            put(e, before.keys().asSequence().associateWith { before.get(it) })
            e.remove(BEFORE)
        }
        e.apply()
        return on
    }

    private fun put(e: SharedPreferences.Editor, values: Map<String, Any>) {
        for ((k, v) in values) if (v is Boolean) e.putBoolean(k, v) else e.putString(k, v.toString())
    }

    val config = AppearanceConfig(glassKeys = false, glassBackground = false, glassBlur = false)

    fun colors(dark: Boolean): ThemeColors {
        fun c(v: Long) = v.toInt()
        val bg = c(if (dark) 0xFF1F2023 else 0xFFE9ECF2)
        val key = c(if (dark) 0xFF383B40 else 0xFFFFFFFF)
        val side = c(if (dark) 0xFF2A2D31 else 0xFFD3D9E4)
        val down = c(if (dark) 0xFF50545B else 0xFFC4CBD8)
        val accent = c(if (dark) 0xFFA8C7FA else 0xFF2B63C6)
        return (if (dark) ThemeColors.Dark else ThemeColors.Light).copy(
            keyboardBackground = bg, keyBackground = key, keyBackgroundPressed = down, keyShadow = 0,
            modifierKeyBackground = side, modifierKeyBackgroundPressed = down,
            textPrimary = c(if (dark) 0xFFE3E5E9 else 0xFF1E1F22), textSecondary = c(if (dark) 0xFF9BA0A8 else 0xFF5F6470),
            accentBlue = accent, returnKeyBlue = accent, returnKeyText = c(if (dark) 0xFF0B2E66 else 0xFFFFFFFF),
            suggestionStripText = c(if (dark) 0xFFE3E5E9 else 0xFF1E1F22), suggestionAutocorrectBackground = side,
            popupBackground = c(if (dark) 0xFF4A4E55 else 0xFFFFFFFF), gestureTrailColor = ColorMath.withAlpha(accent, 0x99),
            panelHighlight = 0, flat = true
        )
    }
}
