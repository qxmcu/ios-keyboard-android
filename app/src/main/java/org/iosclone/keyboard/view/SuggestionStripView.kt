package org.iosclone.keyboard.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import org.iosclone.keyboard.dictionary.AutocorrectResult
import org.iosclone.keyboard.emoji.EmojiTextView
import org.iosclone.keyboard.theme.ThemeColors

/**
 * The iOS prediction bar above the keys, drawn in one pass (no child views).
 *
 * Modes, in priority order:
 *  - accent bar: long-press variants of a key spread across the bar (iOS 26),
 *  - dictation status: what the recogniser is hearing,
 *  - predictions: three slots split by thin separators; the literal typed word is
 *    quoted and an autocorrection sits on a white pill, like iOS.
 * Optional buttons: Siri orb (Writing Tools) on the left, clipboard on the right.
 */
class SuggestionStripView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onCandidateSelected: ((String) -> Unit)? = null
    /** The Paste chip was tapped (text, code or private clip: the service knows which). */
    var onQuickPasteSelected: (() -> Unit)? = null
    var onWritingToolsRequested: (() -> Unit)? = null
    var onClipboardRequested: (() -> Unit)? = null
    var onStatusTapped: (() -> Unit)? = null
    /** The accent bar, dictation status or loupe came or went. */
    var onTransientChanged: (() -> Unit)? = null
    /** Settings › Swipe Gestures: -1 = swiped left (undo), 1 = right (redo). Null = off. */
    var onSwipe: ((Int) -> Unit)? = null
    private var swipeDownX = 0f
    private var swipeDownY = 0f
    private var swiped = false

    /** A button beside the predictions: "writing_tools" (the orb), "tools" (⋮) or a toolbar tool id. */
    data class BarButton(val id: String, val icon: Drawable?)

    /** Settings › Toolbar › Left of Predictions (null = nothing). */
    var leftButton: BarButton? = BarButton(WRITING_TOOLS, null)
        set(v) { if (field != v) { field = v; invalidate() } }
    /** Settings › Toolbar › Right of Predictions (null = nothing). */
    var rightButton: BarButton? = BarButton("clipboard", null)
        set(v) { if (field != v) { field = v; invalidate() } }
    /** Any other bar button was tapped (writing tools, ⋮ and clipboard have their own callbacks). */
    var onBarButton: ((String) -> Unit)? = null

    val showOrb: Boolean get() = leftButton?.id == WRITING_TOOLS || rightButton?.id == WRITING_TOOLS
    val showClipboardButton: Boolean get() = leftButton?.id == "clipboard" || rightButton?.id == "clipboard"
    /** Settings › Toolbar › ⋮ in the Prediction Bar: opens the tools bar. */
    var showToolsButton = false
        set(v) { if (field != v) { field = v; invalidate() } }
    var onToolsRequested: (() -> Unit)? = null
    /** Incognito: a small eye-slash at the left of the bar says nothing is learned. */
    var incognito = false
        set(v) { if (field != v) { field = v; invalidate() } }

    private var theme: ThemeColors = ThemeColors.Light
    private val slots = arrayOf("", "", "")
    private var raw = ""
    private var autocorrectSlot = -1
    private var emojiSlot = -1
    private var quickPaste: String? = null
    /** A Paste chip is showing (a private clip has no text). */
    private var pasteShown = false
    private var pastePrivate = false
    /** Paste Photo: a small picture of the photo in place of the paste icon. */
    private var pasteThumb: android.graphics.Bitmap? = null
    private val thumbPath = android.graphics.Path()
    private var pasteLabel = ""
    /**
     * Password-manager accounts cover the bar ([InlineAutofillBar]): draw nothing.
     * The accent bar, dictation status and trackpad loupe still draw (they win).
     */
    var autofillActive = false
        set(v) { if (field != v) { field = v; invalidate() } }
    /** Japanese / Chinese candidates cover the bar: only its background is drawn. */
    var covered = false
        set(v) { if (field != v) { field = v; invalidate() } }
    /** Width kept free at the right end for the password manager's own icon. */
    var reservedRight = 0
        set(v) { if (field != v) { field = v; invalidate() } }
    /** The accent bar, dictation status or loupe is up (they hide the autofill bar). */
    val showsTransientContent: Boolean get() = accentItems != null || loupeBefore != null || status != null
    private var status: String? = null
    private var accentItems: List<String>? = null
    private var loupeBefore: String? = null
    private var loupeAfter = ""
    private var accentSelected = -1

    private val d = resources.displayMetrics.density
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val slotRects = Array(3) { RectF() }
    private val orbRect = RectF()
    private val clipRect = RectF()
    private val pasteRect = RectF()
    private val toolsRect = RectF()
    private val incognitoRect = RectF()
    private val toolsIcon: Drawable? by lazy { drawable("ic_more_vert") }
    private val incognitoIcon: Drawable? by lazy { drawable("ic_t_incognito") }
    private var pressed: Int = NONE
    private val clipboardIcon: Drawable? = drawable("ic_clipboard")
    private val pasteIcon: Drawable? by lazy { drawable("ic_clipboard") }
    private val lockIcon: Drawable? by lazy { drawable("ic_paste_lock") }
    private val regular: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    private val emojiTypeface: Typeface? get() = EmojiTextView.getBundledTypeface(context)

    private fun drawable(name: String): Drawable? {
        val id = resources.getIdentifier(name, "drawable", context.packageName)
        return if (id != 0) ContextCompat.getDrawable(context, id)?.mutate() else null
    }

    fun applyTheme(t: ThemeColors) {
        theme = t
        invalidate()
    }

    // ---------------------------------------------------------------- API

    /** The words as last shown: the same ones again need no new drawing. */
    private fun showing() = listOf(raw, slots[0], slots[1], slots[2], emojiSlot, autocorrectSlot)

    fun setSuggestions(result: AutocorrectResult) {
        val before = showing()
        raw = result.rawTypedWord
        slots[0] = result.leftCandidate
        slots[1] = result.centerCandidate
        slots[2] = result.suggestedEmoji ?: result.rightCandidate
        emojiSlot = if (result.suggestedEmoji != null) 2 else -1
        autocorrectSlot = if (result.isAutocorrectCandidate && result.centerCandidate.isNotBlank() &&
            !result.centerCandidate.equals(raw, ignoreCase = true)) 1 else -1
        if (showing() != before) invalidate()
    }

    /** Tests: the three words currently in the bar. */
    fun visibleSuggestionsForTest(): List<String> = slots.toList()

    fun clearSuggestions() {
        val before = showing()
        slots.fill("")
        raw = ""
        autocorrectSlot = -1
        emojiSlot = -1
        if (showing() != before) invalidate()
    }

    /** The clip the bar offers to paste right now, if any. */
    val quickPasteText: String? get() = quickPaste

    fun showQuickPaste(text: String?) {
        quickPaste = text?.takeIf { it.isNotBlank() }
        pasteShown = quickPaste != null
        pastePrivate = false
        pasteLabel = quickPaste?.let { "Paste “${it.take(24).replace('\n', ' ')}${if (it.length > 24) "…" else ""}”" } ?: ""
        invalidate()
    }

    /**
     * Shows the Paste chip with a ready [label]. [text] is what pasting types (null for a
     * private clip, which shows a lock and no preview).
     */
    fun showPasteChip(text: String?, label: String, private: Boolean, thumb: android.graphics.Bitmap? = null) {
        pasteThumb = thumb
        quickPaste = text
        pasteShown = true
        pastePrivate = private
        pasteLabel = label
        invalidate()
    }

    fun hidePasteChip() {
        if (!pasteShown) return
        quickPaste = null; pasteShown = false; pastePrivate = false; pasteLabel = ""; pasteThumb = null
        invalidate()
    }

    /** Tests: what the Paste chip says (null when it isn't showing). */
    fun pasteLabelForTest(): String? = if (pasteShown) pasteLabel else null
    fun pasteThumbForTest(): android.graphics.Bitmap? = if (pasteShown) pasteThumb else null
    fun pasteRectForTest(): RectF { computeRects(); return RectF(pasteRect) }

    fun setDictationStatus(text: String?) {
        val was = showsTransientContent
        status = text
        invalidate()
        if (was != showsTransientContent) onTransientChanged?.invoke()
    }

    /** Long-press accent bar; pass null to hide it. */
    fun showAccentBar(items: List<String>?, selected: Int) {
        if (items == null && accentItems == null) return
        val was = showsTransientContent
        accentItems = items
        accentSelected = selected
        invalidate()
        if (was != showsTransientContent) onTransientChanged?.invoke()
    }

    /**
     * Cursor loupe (space-bar trackpad): the text around the cursor, magnified, with the
     * insertion point in it — like the iOS magnifier. Pass null to hide.
     */
    fun showLoupe(before: String?, after: String = "") {
        if (before == null && loupeBefore == null) return
        val was = showsTransientContent
        loupeBefore = before
        loupeAfter = after
        invalidate()
        if (was != showsTransientContent) onTransientChanged?.invoke()
    }

    fun hasSuggestions() = slots.any { it.isNotBlank() }

    // ---------------------------------------------------------------- layout

    private fun computeRects() {
        val h = height.toFloat()
        val w = width.toFloat()
        val btn = 44f * d
        var left = 6f * d
        var right = w - 6f * d - reservedRight
        orbRect.setEmpty(); clipRect.setEmpty(); toolsRect.setEmpty(); incognitoRect.setEmpty()
        if (leftButton != null) { orbRect.set(left, 0f, left + btn, h); left += btn }
        if (incognito) { incognitoRect.set(left, 0f, left + 28f * d, h); left += 28f * d }
        if (rightButton != null) { clipRect.set(right - btn, 0f, right, h); right -= btn }
        if (showToolsButton) { toolsRect.set(right - btn * 0.8f, 0f, right, h); right -= btn * 0.8f }
        val slotW = (right - left) / 3f
        for (i in 0..2) slotRects[i].set(left + slotW * i, 0f, left + slotW * (i + 1), h)
        pasteRect.setEmpty()
        // A fresh copy is offered whenever no word is being typed (iOS): over next-word
        // guesses too; typing a word brings its suggestions back.
        if (pasteShown && (!hasSuggestions() || raw.isBlank())) {
            // One pill in the middle of the bar, as wide as its icon and words.
            textPaint.textSize = 15f * d; textPaint.typeface = regular
            val want = 12f * d + 16f * d + 6f * d + textPaint.measureText(pasteLabel.take(60)) + 12f * d
            val pw = minOf(want, right - left - 8f * d)
            val cx = (left + right) / 2f
            pasteRect.set(cx - pw / 2f, h * 0.18f, cx + pw / 2f, h * 0.82f)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY)
            MeasureSpec.getSize(heightMeasureSpec) else (44f * d).toInt()
        setMeasuredDimension(w, h)
    }

    // ---------------------------------------------------------------- drawing

    private val stripFill = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Text stays readable on a Prediction Bar colour: too close to it, it turns black or white. */
    private fun readable(c: Int): Int {
        val fill = theme.suggestionStripBackground
        if (android.graphics.Color.alpha(fill) < 0x80) return c
        val m = org.iosclone.keyboard.theme.ColorMath
        return if (kotlin.math.abs(m.luminance(c) - m.luminance(fill)) < 0.25) m.contrastText(fill) else c
    }
    private val stripPath = android.graphics.Path()

    override fun onDraw(canvas: Canvas) {
        computeRects()
        // Prediction Bar colour (Colour Editor): top corners follow the panel's 26 dp radius.
        if (android.graphics.Color.alpha(theme.suggestionStripBackground) != 0) {
            stripFill.color = theme.suggestionStripBackground
            val r = 26f * d
            stripPath.reset()
            stripPath.addRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f), android.graphics.Path.Direction.CW)
            canvas.drawPath(stripPath, stripFill)
        }
        accentItems?.let { drawAccentBar(canvas, it); return }
        loupeBefore?.let { drawLoupe(canvas, it, loupeAfter); return }
        if (covered || autofillActive && status == null) return

        leftButton?.let { drawBarButton(canvas, it, orbRect, pressed == ORB) }
        rightButton?.let { drawBarButton(canvas, it, clipRect, pressed == CLIP) }

        if (showToolsButton) toolsIcon?.let {
            val s = (22f * d).toInt()
            val cx = toolsRect.centerX().toInt(); val cy = toolsRect.centerY().toInt()
            it.setBounds(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2)
            it.setTint(if (pressed == TOOLS) theme.accentBlue else theme.textSecondary)
            it.draw(canvas)
        }
        if (incognito) incognitoIcon?.let {
            val s = (18f * d).toInt()
            val cx = incognitoRect.centerX().toInt(); val cy = incognitoRect.centerY().toInt()
            it.setBounds(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2)
            it.setTint(theme.textSecondary)
            it.draw(canvas)
        }

        val st = status
        if (st != null) {
            val area = RectF(slotRects[0].left, 0f, slotRects[2].right, height.toFloat())
            drawText(canvas, st, area, theme.textSecondary, 15.5f, bold = false, ellipsizeStart = true)
            return
        }

        if (!pasteRect.isEmpty) {
            fillPaint.color = if (pressed == PASTE) theme.selectionFill else theme.suggestionAutocorrectBackground
            canvas.drawRoundRect(pasteRect, 9f * d, 9f * d, fillPaint)
            val icon = if (pastePrivate) lockIcon else pasteIcon
            val s = (16f * d).toInt()
            val ix = (pasteRect.left + 12f * d).toInt(); val iy = (pasteRect.centerY() - s / 2f).toInt()
            val thumb = pasteThumb
            if (thumb != null && !thumb.isRecycled) {
                // A rounded 22 dp picture, centred where the icon goes.
                val t = 22f * d
                val r = RectF(ix + s / 2f - t / 2f, pasteRect.centerY() - t / 2f, ix + s / 2f + t / 2f, pasteRect.centerY() + t / 2f)
                thumbPath.reset(); thumbPath.addRoundRect(r, 4f * d, 4f * d, android.graphics.Path.Direction.CW)
                canvas.save(); canvas.clipPath(thumbPath)
                val scale = maxOf(r.width() / thumb.width, r.height() / thumb.height)
                val sw = r.width() / scale; val sh = r.height() / scale
                val src = android.graphics.Rect(((thumb.width - sw) / 2f).toInt(), ((thumb.height - sh) / 2f).toInt(),
                    ((thumb.width + sw) / 2f).toInt(), ((thumb.height + sh) / 2f).toInt())
                canvas.drawBitmap(thumb, src, r, null)
                canvas.restore()
            } else {
                icon?.setBounds(ix, iy, ix + s, iy + s)
                icon?.setTint(theme.suggestionStripText)
                icon?.draw(canvas)
            }
            val textArea = RectF(pasteRect.left + 12f * d + s + 1f * d, pasteRect.top, pasteRect.right - 7f * d, pasteRect.bottom)
            drawText(canvas, pasteLabel, textArea, theme.suggestionStripText, 15f)
            return
        }

        if (!hasSuggestions()) return
        linePaint.color = theme.separator
        linePaint.strokeWidth = maxOf(1f, 0.75f * d)
        for (i in 1..2) {
            val x = slotRects[i].left
            canvas.drawLine(x, height * 0.28f, x, height * 0.72f, linePaint)
        }
        for (i in 0..2) {
            val text = slots[i]
            if (text.isBlank()) continue
            val r = slotRects[i]
            if (i == autocorrectSlot || pressed == i) {
                fillPaint.color = if (pressed == i) theme.selectionFill else theme.suggestionAutocorrectBackground
                rect.set(r.left + 4f * d, r.top + 6f * d, r.right - 4f * d, r.bottom - 6f * d)
                canvas.drawRoundRect(rect, 9f * d, 9f * d, fillPaint)
            }
            val quoted = raw.isNotEmpty() && i != autocorrectSlot && text.equals(raw, ignoreCase = true)
            // A Text Replacement phrase may run over several lines; the bar has one.
            val display = if (quoted) "“$text”" else if ('\n' in text) text.replace(Regex("\\s*\n\\s*"), " ") else text
            if (i == emojiSlot) drawText(canvas, display, r, theme.suggestionStripText, 21f, emoji = true)
            else drawText(canvas, display, r, theme.suggestionStripText, 16.5f)
        }
    }

    private fun drawBarButton(canvas: Canvas, b: BarButton, area: RectF, down: Boolean) {
        if (b.id == WRITING_TOOLS) {
            val r = 12f * d
            SiriOrb.draw(canvas, area.centerX(), area.centerY(), if (down) r * 0.9f else r, theme.isDark,
                if (down) theme.textSecondary else theme.suggestionStripText)
            return
        }
        val icon = b.icon ?: (if (b.id == "clipboard") clipboardIcon else null) ?: return
        val s = ((if (b.id == "clipboard") 21f else 22f) * d).toInt()
        val cx = area.centerX().toInt(); val cy = area.centerY().toInt()
        icon.setBounds(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2)
        icon.setTint(if (down) theme.accentBlue else theme.textSecondary)
        icon.draw(canvas)
    }

    private fun tapBarButton(b: BarButton?) {
        when (b?.id) {
            null -> {}
            WRITING_TOOLS -> onWritingToolsRequested?.invoke()
            "tools" -> onToolsRequested?.invoke()
            "clipboard" -> onClipboardRequested?.invoke() ?: onBarButton?.invoke("clipboard")
            else -> onBarButton?.invoke(b.id)
        }
    }

    /** Tests: where the left and right buttons sit. */
    fun barButtonRectsForTest(): Pair<RectF, RectF> { computeRects(); return RectF(orbRect) to RectF(clipRect) }

    /** Left edge and width of the accent bar's cells (shared by drawing and hit testing). */
    private fun accentCells(n: Int): Pair<Float, Float> {
        val panelW = width - 8f * d
        val cellW = minOf((panelW - 8f * d) / n, 52f * d)
        return (width / 2f - cellW * n / 2f) to cellW
    }

    /**
     * Index of the accent under [screenX] (the finger), or null when the bar isn't
     * showing. Past either end it clamps to the first / last letter.
     */
    fun accentIndexAtScreenX(screenX: Float): Int? {
        val items = accentItems ?: return null
        if (width == 0) return null
        val loc = IntArray(2); getLocationOnScreen(loc)
        val (left, cellW) = accentCells(items.size)
        return ((screenX - loc[0] - left) / cellW).toInt().coerceIn(0, items.lastIndex)
    }

    private fun drawAccentBar(canvas: Canvas, items: List<String>) {
        val h = height.toFloat()
        val panel = RectF(4f * d, 2f * d, width - 4f * d, h - 2f * d)
        fillPaint.color = theme.popupShadow
        rect.set(panel); rect.offset(0f, 1f * d)
        canvas.drawRoundRect(rect, 14f * d, 14f * d, fillPaint)
        fillPaint.color = theme.popupBackground
        canvas.drawRoundRect(panel, 14f * d, 14f * d, fillPaint)
        val (left, cellW) = accentCells(items.size)
        var x = left
        for ((i, s) in items.withIndex()) {
            val cell = RectF(x, panel.top + 4f * d, x + cellW, panel.bottom - 4f * d)
            if (i == accentSelected) {
                fillPaint.color = theme.selectionFill
                rect.set(cell); rect.inset(2f * d, 0f)
                canvas.drawRoundRect(rect, 10f * d, 10f * d, fillPaint)
            }
            drawText(canvas, org.iosclone.keyboard.layout.KeyboardLayoutFactory.shown(s), cell, theme.textPrimary, 21f, emoji = org.iosclone.keyboard.emoji.EmojiTextView.isEmoji(s))
            x += cellW
        }
    }

    private val caretPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val loupeGlass = GlassBubble(resources.displayMetrics.density)

    private fun drawLoupe(canvas: Canvas, before: String, after: String) {
        val h = height.toFloat()
        val w = minOf(width * 0.82f, 360f * d)
        val panel = RectF((width - w) / 2f, 3f * d, (width + w) / 2f, h - 3f * d)
        val r = panel.height() / 2f
        loupeGlass.draw(canvas, panel, theme, floating = false)

        // Magnified text: everything left of the caret ends at the centre, the rest starts there.
        textPaint.textSize = 21f * d
        textPaint.typeface = regular
        textPaint.color = theme.textPrimary
        val fm = textPaint.fontMetrics
        val baseline = panel.centerY() - (fm.ascent + fm.descent) / 2f
        val cx = panel.centerX()
        canvas.save()
        canvas.clipRect(panel.left + r * 0.6f, panel.top, panel.right - r * 0.6f, panel.bottom)
        val left = before.replace('\n', ' ')
        val right = after.replace('\n', ' ')
        textPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(left, cx - 2f * d, baseline, textPaint)
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(right, cx + 2f * d, baseline, textPaint)
        textPaint.textAlign = Paint.Align.CENTER
        canvas.restore()
        // iOS-style caret
        caretPaint.color = theme.accentBlue
        canvas.drawRoundRect(RectF(cx - 1.2f * d, panel.top + 8f * d, cx + 1.2f * d, panel.bottom - 8f * d), 1.2f * d, 1.2f * d, caretPaint)
    }

    private fun drawText(
        canvas: Canvas, text: String, area: RectF, color: Int, sizeSp: Float,
        bold: Boolean = false, emoji: Boolean = false, ellipsizeStart: Boolean = false
    ) {
        textPaint.color = readable(color)
        textPaint.textSize = sizeSp * d
        textPaint.typeface = when {
            emoji -> emojiTypeface ?: Typeface.DEFAULT
            bold -> Typeface.DEFAULT_BOLD
            else -> regular
        }
        val avail = area.width() - 10f * d
        // Like iOS: a long word first shrinks a little, then is cut with "…" so it never
        // runs over the dividers (measured by hand; TextUtils.ellipsize isn't reliable everywhere).
        val full = textPaint.textSize
        // Long text (a pasted key, an article) is cut to what could ever fit first, then the
        // longest part that fits is found by halving (never one character at a time).
        val src = if (text.length > 160) (if (ellipsizeStart) text.takeLast(160) else text.take(160)) else text
        while (textPaint.measureText(src) > avail && textPaint.textSize > full * 0.8f) textPaint.textSize -= 0.5f * d
        val fitted = if (src.length == text.length && textPaint.measureText(text) <= avail) text else {
            var lo = 0; var hi = src.length
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                val cand = if (ellipsizeStart) "…" + src.takeLast(mid) else src.take(mid) + "…"
                if (textPaint.measureText(cand) <= avail) lo = mid else hi = mid - 1
            }
            if (ellipsizeStart) "…" + src.takeLast(lo) else src.take(lo) + "…"
        }
        val fm = textPaint.fontMetrics
        canvas.drawText(fitted, area.centerX(), area.centerY() - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    // ---------------------------------------------------------------- touch

    /** Holding a word in the bar (its text, and where its slot is); returns the menu it opened, if any. */
    var onCandidateHeld: ((String, RectF) -> IOSContextMenu?)? = null
    private var heldMenu: IOSContextMenu? = null
    private val hold = Runnable {
        val p = pressed
        if (p !in 0..2 || slots[p].isBlank()) return@Runnable
        val menu = onCandidateHeld?.invoke(slots[p], RectF(slotRects[p])) ?: return@Runnable
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        heldMenu = menu
        pressed = NONE
        invalidate()
    }

    private fun hit(x: Float, y: Float): Int {
        if (accentItems != null) return NONE
        if (status != null) return STATUS
        if (!orbRect.isEmpty && orbRect.contains(x, y)) return ORB
        if (!clipRect.isEmpty && clipRect.contains(x, y)) return CLIP
        if (!toolsRect.isEmpty && toolsRect.contains(x, y)) return TOOLS
        if (autofillActive) return NONE
        if (!pasteRect.isEmpty && pasteRect.contains(x, y)) return PASTE
        for (i in 0..2) if (slotRects[i].contains(x, y) && slots[i].isNotBlank()) return i
        return NONE
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                computeRects()
                pressed = hit(e.x, e.y)
                swipeDownX = e.x; swipeDownY = e.y; swiped = false
                heldMenu = null
                removeCallbacks(hold)
                if (pressed in 0..2) postDelayed(hold, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                invalidate()
                return pressed != NONE || (onSwipe != null && accentItems == null)
            }
            MotionEvent.ACTION_MOVE -> {
                heldMenu?.let { it.highlightAt(e.rawX, e.rawY); return true }
                val dx = e.x - swipeDownX
                if (kotlin.math.abs(dx) > 14 * resources.displayMetrics.density) removeCallbacks(hold)
                if (onSwipe != null && !swiped && kotlin.math.abs(dx) > 56 * resources.displayMetrics.density &&
                    kotlin.math.abs(dx) > 2 * kotlin.math.abs(e.y - swipeDownY)) {
                    swiped = true
                    pressed = NONE
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(hold)
                heldMenu?.let { heldMenu = null; it.commitHighlighted(); return true }
                if (swiped) {
                    swiped = false
                    performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    onSwipe?.invoke(if (e.x < swipeDownX) -1 else 1)
                    return true
                }
                val p = pressed
                pressed = NONE
                invalidate()
                if (p != NONE && hit(e.x, e.y) == p) {
                    performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    when (p) {
                        ORB -> tapBarButton(leftButton)
                        CLIP -> tapBarButton(rightButton)
                        TOOLS -> onToolsRequested?.invoke()
                        PASTE -> if (pasteShown) onQuickPasteSelected?.invoke()
                        STATUS -> onStatusTapped?.invoke()
                        else -> slots[p].takeIf { it.isNotBlank() }?.let { onCandidateSelected?.invoke(it) }
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(hold); heldMenu = null; pressed = NONE; invalidate(); return true }
        }
        return true
    }

    companion object {
        const val WRITING_TOOLS = "writing_tools"
        private const val NONE = -1
        private const val ORB = 10
        private const val CLIP = 11
        private const val PASTE = 12
        private const val STATUS = 13
        private const val TOOLS = 14
    }
}
