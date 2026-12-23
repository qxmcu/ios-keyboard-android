package org.iosclone.keyboard.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.OverScroller
import org.iosclone.keyboard.theme.ThemeColors

/**
 * What a Japanese or Chinese reading can become, like on iOS: one line in the bar that scrolls
 * sideways with an arrow at its end, or ([wraps]) all of them over the keys once the arrow is tapped.
 */
@SuppressLint("ViewConstructor")
class CandidatesView(context: Context, private val wraps: Boolean) : View(context) {
    var onPicked: ((Int) -> Unit)? = null
    /** The arrow was tapped. */
    var onExpand: (() -> Unit)? = null
    /** The arrow points up: everything is shown under the bar. */
    var expanded = false
        set(v) { if (field != v) { field = v; invalidate() } }

    private val d = resources.displayMetrics.density
    private var theme: ThemeColors = ThemeColors.Light
    private var words: List<String> = emptyList()
    private val cells = ArrayList<RectF>()
    private var contentEnd = 0f
    private var offset = 0f
    private var pressed = -1
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; textSize = 18f * d; typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val shape = RectF()
    private val arrow = android.graphics.Path()
    private val scroller = OverScroller(context)
    private val arrowWidth get() = if (wraps) 0f else 46f * d
    private val rowHeight = 46f * d

    init { visibility = GONE }

    fun applyTheme(t: ThemeColors) { theme = t; invalidate() }

    fun show(list: List<String>) {
        if (list == words) return
        words = list
        scroller.forceFinished(true)
        offset = 0f; pressed = -1
        place(); invalidate()
    }

    fun wordsForTest() = words
    fun cellForTest(i: Int): RectF = RectF(cells[i]).apply { if (wraps) offset(0f, -offset) else offset(-offset, 0f) }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { place() }

    private fun place() {
        cells.clear()
        if (width == 0) return
        val side = 6f * d; val pad = 13f * d
        if (!wraps) {
            var x = side
            for (w in words) { val cw = maxOf(text.measureText(w) + 2 * pad, 44f * d); cells += RectF(x, 0f, x + cw, height.toFloat()); x += cw }
            contentEnd = x + side
            return
        }
        // Whole sixths of the width, so short words line up in columns.
        val unit = (width - 2 * side) / 6f
        var x = 0; var y = 0f
        for (w in words) {
            val n = Math.ceil(((text.measureText(w) + 2 * pad) / unit).toDouble()).toInt().coerceIn(1, 6)
            if (x + n > 6) { x = 0; y += rowHeight }
            cells += RectF(side + x * unit, y, side + (x + n) * unit, y + rowHeight)
            x += n
        }
        contentEnd = (cells.lastOrNull()?.bottom ?: 0f) + 8f * d
    }

    private val farthest get() = maxOf(0f, contentEnd - if (wraps) height - paddingBottom.toFloat() else width - arrowWidth)

    override fun onDraw(canvas: Canvas) {
        val color = if (android.graphics.Color.alpha(theme.suggestionStripBackground) >= 0x80 && !wraps)
            org.iosclone.keyboard.theme.ColorMath.contrastText(theme.suggestionStripBackground) else theme.textPrimary
        val far = if (wraps) height.toFloat() else width - arrowWidth
        canvas.save()
        canvas.clipRect(0f, 0f, if (wraps) width.toFloat() else far, height.toFloat())
        canvas.translate(if (wraps) 0f else -offset, if (wraps) -offset else 0f)
        line.color = theme.separator; line.strokeWidth = maxOf(1f, 0.75f * d)
        val fm = text.fontMetrics
        for ((i, r) in cells.withIndex()) {
            val start = if (wraps) r.top else r.left; val end = if (wraps) r.bottom else r.right
            if (end < offset || start > offset + far) continue
            if (i == pressed || i == 0) {
                fill.color = if (i == pressed) theme.selectionFill else theme.suggestionAutocorrectBackground
                shape.set(r.left + 3f * d, r.top + 5f * d, r.right - 3f * d, r.bottom - 5f * d)
                canvas.drawRoundRect(shape, 9f * d, 9f * d, fill)
            }
            if (wraps && r.left < 7f * d && r.top > 0) canvas.drawLine(14f * d, r.top, width - 14f * d, r.top, line)
            text.color = if (i == 0 && android.graphics.Color.alpha(theme.suggestionAutocorrectBackground) >= 0x80)
                (if (org.iosclone.keyboard.theme.ColorMath.luminance(theme.suggestionAutocorrectBackground) > 0.5) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()) else color
            text.textSize = 18f * d
            val room = r.width() - 12f * d; val wide = text.measureText(words[i])
            if (wide > room) text.textSize = maxOf(11f * d, text.textSize * room / wide)
            canvas.drawText(words[i], r.centerX(), r.centerY() - (fm.ascent + fm.descent) / 2f, text)
        }
        text.textSize = 18f * d
        canvas.restore()
        if (wraps) return
        canvas.drawLine(far, height * 0.26f, far, height * 0.74f, line)
        line.color = theme.textSecondary; line.strokeWidth = 2f * d
        val cx = far + arrowWidth / 2f; val cy = height / 2f; val s = if (expanded) -1 else 1
        arrow.reset(); arrow.moveTo(cx - 6f * d, cy - 3f * d * s); arrow.lineTo(cx, cy + 3f * d * s); arrow.lineTo(cx + 6f * d, cy - 3f * d * s)
        canvas.drawPath(arrow, line)
    }

    // ---------------------------------------------------------------- touch

    private fun at(e: MotionEvent): Int {
        if (!wraps && e.x >= width - arrowWidth) return ARROW
        val x = if (wraps) e.x else e.x + offset; val y = if (wraps) e.y + offset else e.y
        return cells.indexOfFirst { x >= it.left && x < it.right && y >= it.top && y < it.bottom }
    }

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean { scroller.forceFinished(true); pressed = at(e); invalidate(); return true }
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val i = at(e); pressed = -1; invalidate()
            if (i == -1) return true
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            if (i == ARROW) onExpand?.invoke() else onPicked?.invoke(i)
            return true
        }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            pressed = -1
            offset = (offset + if (wraps) dy else dx).coerceIn(0f, farthest); invalidate(); return true
        }
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (wraps) scroller.fling(0, offset.toInt(), 0, -vy.toInt(), 0, 0, 0, farthest.toInt())
            else scroller.fling(offset.toInt(), 0, -vx.toInt(), 0, 0, farthest.toInt(), 0, 0)
            postInvalidateOnAnimation(); return true
        }
    }).apply { setIsLongpressEnabled(false) }

    override fun computeScroll() {
        if (!scroller.computeScrollOffset()) return
        offset = (if (wraps) scroller.currY else scroller.currX).toFloat()
        postInvalidateOnAnimation()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        gestures.onTouchEvent(e)
        if ((e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) && pressed != -1) { pressed = -1; invalidate() }
        return true
    }

    private companion object { const val ARROW = -2 }
}
