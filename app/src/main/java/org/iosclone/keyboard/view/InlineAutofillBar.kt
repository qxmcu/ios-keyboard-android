package org.iosclone.keyboard.view

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.Size
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.InlineSuggestion
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.inline.InlineContentView
import androidx.annotation.RequiresApi
import org.iosclone.keyboard.theme.ThemeColors

/**
 * Autofill suggestions from a password manager (1Password, Bitwarden…) shown in place
 * of the prediction bar, like iOS. The chips are rendered by the autofill service;
 * tapping one fills the field without the keyboard ever seeing the credential.
 * Pinned chips (the provider's own entry point) stay at the end, the rest scroll.
 */
@RequiresApi(Build.VERSION_CODES.R)
class InlineAutofillBar(context: Context) : LinearLayout(context) {

    private val d = resources.displayMetrics.density
    // Keep both actions available even when the provider sends only a pinned icon.
    private val paste = TextView(context).apply {
        gravity = Gravity.CENTER
        setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
        textSize = 14f
        isSingleLine = true
        visibility = GONE
    }

    fun setPasteAction(label: String?, theme: ThemeColors, onTap: () -> Unit) {
        paste.visibility = if (label == null) GONE else VISIBLE
        if (label == null) {
            paste.setOnClickListener(null)
            return
        }
        paste.text = label
        paste.setTextColor(theme.suggestionStripText)
        paste.background = GradientDrawable().apply {
            cornerRadius = 18 * d
            setColor(theme.suggestionAutocorrectBackground)
        }
        paste.setOnClickListener { onTap() }
    }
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

    var onContentChanged: (() -> Unit)? = null

    val hasSuggestions: Boolean get() = row.childCount + pinned.childCount > 0

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0)
        addView(paste, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (36 * d).toInt()).apply {
            marginEnd = (4 * d).toInt()
        })
        addView(scroll, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        addView(pinned, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        visibility = GONE
    }

    fun show(suggestions: List<InlineSuggestion>, chipHeight: Int) {
        val gen = ++generation
        removeChips()
        if (suggestions.isEmpty()) {
            onContentChanged?.invoke()
            return
        }
        val views = arrayOfNulls<InlineContentView>(suggestions.size)
        var pending = suggestions.size
        suggestions.forEachIndexed { i, suggestion ->
            suggestion.inflate(context, Size(ViewGroup.LayoutParams.WRAP_CONTENT, chipHeight), context.mainExecutor) { view ->
                if (gen != generation) return@inflate
                views[i] = view
                if (--pending == 0) attach(suggestions, views, chipHeight)
            }
        }
    }

    fun clear() {
        generation++
        if (!hasSuggestions) return
        removeChips()
        onContentChanged?.invoke()
    }

    private fun attach(suggestions: List<InlineSuggestion>, views: Array<InlineContentView?>, chipHeight: Int) {
        val gap = (3 * d).toInt()
        views.forEachIndexed { i, view ->
            view ?: return@forEachIndexed
            // InlineContentView doesn't measure its content: WRAP_CONTENT collapses to 0 in the
            // scrolling row and fills the bar elsewhere. The renderer's size comes on its params.
            val rendered = view.layoutParams
            val width = rendered?.width?.takeIf { it > 0 } ?: ViewGroup.LayoutParams.WRAP_CONTENT
            val height = rendered?.height?.takeIf { it > 0 } ?: chipHeight
            val lp = LayoutParams(width, height).apply {
                marginStart = gap
                marginEnd = gap
            }
            if (suggestions[i].info.isPinned) pinned.addView(view, lp) else row.addView(view, lp)
        }
        scroll.scrollTo(0, 0)
        onContentChanged?.invoke()
    }

    private fun removeChips() {
        row.removeAllViews()
        pinned.removeAllViews()
    }
}
