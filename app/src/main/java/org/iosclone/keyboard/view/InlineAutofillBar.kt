package org.iosclone.keyboard.view

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.Size
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InlineSuggestion
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.RequiresApi
import org.iosclone.keyboard.theme.ThemeColors

/**
 * Password-manager accounts (Bitwarden, Google Password Manager…) in the prediction bar,
 * like iOS (Android 11+). The chips are drawn by the autofill service: tapping one fills
 * the field without the keyboard ever seeing the credential.
 *
 * Left to right: the Paste chip (when there is a fresh copy), the accounts (they scroll),
 * then the provider's pinned icon at the right end. With no accounts only the pinned icon
 * shows ([pinnedOnly]): the service then narrows this bar to the icon so the predictions stay.
 */
class InlineAutofillBar(context: Context) : LinearLayout(context) {

    private val d = resources.displayMetrics.density
    private var theme: ThemeColors = ThemeColors.Light

    private val paste = TextView(context).apply {
        gravity = Gravity.CENTER
        setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
        maxWidth = (200 * d).toInt()
        visibility = GONE
        setOnClickListener { onPaste?.invoke() }
    }
    private var pasteLabel: String? = null
    private var pastePrivate = false

    private val row = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val scroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }
    private val pinned = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    /** Bumped on every new response so late inflations of an old one are dropped. */
    private var generation = 0

    /** Accounts or the pinned icon arrived or went away. */
    var onContentChanged: (() -> Unit)? = null
    var onPaste: (() -> Unit)? = null

    val hasAccounts: Boolean get() = row.childCount > 0
    val hasPinned: Boolean get() = pinned.childCount > 0
    val pinnedOnly: Boolean get() = !hasAccounts && hasPinned

    /** Width the pinned icon needs at the right end of the bar (with its margins). */
    val pinnedWidth: Int get() = if (!hasPinned) 0 else
        (0 until pinned.childCount).sumOf { i ->
            val v = pinned.getChildAt(i)
            val lp = v.layoutParams as? MarginLayoutParams
            (lp?.width?.takeIf { it > 0 } ?: (32 * d).toInt()) + (lp?.marginStart ?: 0) + (lp?.marginEnd ?: 0)
        } + (8 * d).toInt()

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0)
        addView(paste, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            topMargin = (5 * d).toInt(); bottomMargin = (5 * d).toInt(); marginEnd = (6 * d).toInt()
        })
        addView(scroll, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        addView(pinned, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        visibility = GONE
    }

    fun applyTheme(t: ThemeColors) {
        theme = t
        paste.setTextColor(t.suggestionStripText)
        paste.background = GlassFace(t.suggestionAutocorrectBackground, t.isDark, d)
        updatePaste()
    }

    /** The Paste chip beside the accounts ([label] null hides it). */
    fun setPasteChip(label: String?, private: Boolean) {
        pasteLabel = label
        pastePrivate = private
        updatePaste()
    }

    private fun updatePaste() {
        val label = pasteLabel
        // Pinned-only: the strip draws its own Paste chip; this bar is just the icon.
        paste.visibility = if (label == null || pinnedOnly) GONE else VISIBLE
        paste.text = label
        val icon = drawable(if (pastePrivate) "ic_paste_lock" else "ic_clipboard")?.apply {
            val s = (16 * d).toInt(); setBounds(0, 0, s, s); setTint(theme.suggestionStripText)
        }
        paste.setCompoundDrawables(icon, null, null, null)
        paste.compoundDrawablePadding = (6 * d).toInt()
    }

    private fun drawable(name: String) = resources.getIdentifier(name, "drawable", context.packageName)
        .takeIf { it != 0 }?.let { androidx.core.content.ContextCompat.getDrawable(context, it)?.mutate() }

    /** Tests and the inflater: puts the chips in place ([accounts] scroll, [pinnedViews] at the end). */
    fun setChips(accounts: List<View>, pinnedViews: List<View>, chipHeight: Int) {
        removeChips()
        val gap = (3 * d).toInt()
        fun params(v: View): LayoutParams {
            // An inline view doesn't measure its content: WRAP_CONTENT collapses to 0 wide.
            // The renderer's size comes on its params.
            val rendered = v.layoutParams
            val w = rendered?.width?.takeIf { it > 0 } ?: ViewGroup.LayoutParams.WRAP_CONTENT
            val h = rendered?.height?.takeIf { it > 0 } ?: chipHeight
            return LayoutParams(w, h).apply { marginStart = gap; marginEnd = gap }
        }
        for (v in accounts) row.addView(v, params(v))
        for (v in pinnedViews) pinned.addView(v, params(v))
        scroll.visibility = if (hasAccounts) VISIBLE else GONE
        scroll.scrollTo(0, 0)
        updatePaste()
        onContentChanged?.invoke()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun show(suggestions: List<InlineSuggestion>, chipHeight: Int) {
        val gen = ++generation
        if (suggestions.isEmpty()) { clear(); return }
        val views = arrayOfNulls<View>(suggestions.size)
        var pending = suggestions.size
        suggestions.forEachIndexed { i, suggestion ->
            try {
                suggestion.inflate(context, Size(ViewGroup.LayoutParams.WRAP_CONTENT, chipHeight), context.mainExecutor) { view ->
                    if (gen != generation) return@inflate
                    views[i] = view
                    if (--pending == 0) {
                        val acc = ArrayList<View>(); val pin = ArrayList<View>()
                        views.forEachIndexed { j, v -> if (v != null) (if (suggestions[j].info.isPinned) pin else acc).add(v) }
                        setChips(acc, pin, chipHeight)
                    }
                }
            } catch (_: RuntimeException) {
                if (--pending == 0 && gen == generation) clear()
            }
        }
    }

    fun clear() {
        generation++
        if (row.childCount + pinned.childCount == 0) return
        removeChips()
        updatePaste()
        onContentChanged?.invoke()
    }

    private fun removeChips() {
        row.removeAllViews()
        pinned.removeAllViews()
    }
}
