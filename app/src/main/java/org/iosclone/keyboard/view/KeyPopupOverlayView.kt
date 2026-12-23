package org.iosclone.keyboard.view

import android.content.Context
import android.graphics.Canvas
import android.view.View
import org.iosclone.keyboard.layout.KeyDefinition
import org.iosclone.keyboard.theme.ThemeColors

/**
 * Top-level overlay view that spans across the entire keyboard layout,
 * including above the suggestion strip.
 * Renders key magnifier balloons and long-press accent popups without
 * any view clipping or obstruction from sibling views.
 */
class KeyPopupOverlayView(context: Context) : View(context) {

    private val magnifierPopup = KeyMagnifierPopup()
    val cursorLoupe = CursorLoupe(context.resources.displayMetrics.density)

    private var activeKey: KeyDefinition? = null
    private var isLongPress = false
    private var currentTheme: ThemeColors = ThemeColors.Light
    private var keyboardView: IOSKeyboardView? = null

    init {
        isClickable = false
        isFocusable = false
        visibility = View.VISIBLE
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        setWillNotDraw(false)
    }

    fun setTheme(theme: ThemeColors) {
        this.currentTheme = theme
        invalidate()
    }

    fun showMagnifier(key: KeyDefinition, originView: IOSKeyboardView) {
        this.keyboardView = originView
        this.activeKey = key
        this.isLongPress = false
        magnifierPopup.onKeyDown(key)
        invalidate()
    }

    private var flickKey: KeyDefinition? = null
    private var flickTo = 0
    private var flickAll = false
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)

    /** Kana keys: the kana a flick reaches ([to] is where the finger is); [all] shows every one around the key. */
    fun showFlick(key: KeyDefinition, to: Int, all: Boolean, originView: IOSKeyboardView) {
        keyboardView = originView; activeKey = null
        flickKey = key; flickTo = to; flickAll = all
        invalidate()
    }

    fun hideFlick() { if (flickKey != null) { flickKey = null; invalidate() } }

    /** Tests: the kana the finger is on, or null. */
    fun flickForTest(): String? = flickKey?.let { org.iosclone.keyboard.layout.KanaFlick.typed(it.label, flickTo) }

    private fun drawFlick(canvas: Canvas, key: KeyDefinition, d: Float, viewWidth: Float) {
        val b = key.bounds
        val w = b.width(); val h = b.height()
        for (i in 0..4) {
            if (i != flickTo && !flickAll) continue
            val s = org.iosclone.keyboard.layout.KanaFlick.typed(key.label, i)
            if (i > 0 && s == key.label) continue
            val r = android.graphics.RectF(b)
            when (i) { 1 -> r.offset(-w, 0f); 2 -> r.offset(0f, -h); 3 -> r.offset(w, 0f); 4 -> r.offset(0f, h) }
            if (r.left < 2 * d) r.offset(2 * d - r.left, 0f)
            if (r.right > viewWidth - 2 * d) r.offset(viewWidth - 2 * d - r.right, 0f)
            val on = i == flickTo
            paint.setShadowLayer(6f * d, 0f, 2f * d, 0x40000000)
            paint.color = if (on) currentTheme.accentBlue else if (currentTheme.isDark) 0xFF5A5A5E.toInt() else 0xFFFFFFFF.toInt()
            canvas.drawRoundRect(r, 9f * d, 9f * d, paint)
            paint.clearShadowLayer()
            paint.color = if (on) 0xFFFFFFFF.toInt() else currentTheme.textPrimary
            paint.textAlign = android.graphics.Paint.Align.CENTER
            paint.textSize = (h * 0.52f).coerceAtMost(26f * d)
            val fm = paint.fontMetrics
            canvas.drawText(s, r.centerX(), r.centerY() - (fm.ascent + fm.descent) / 2f, paint)
        }
    }

    /** Tests: the key whose letter bubble is showing, or null. */
    fun activeKeyForTest(): KeyDefinition? = activeKey

    fun hideMagnifier() {
        // A long press can't outlive the finger: with no finger down, always clear.
        if (isLongPress && keyboardView?.isFingerDown() != true) isLongPress = false
        if (!isLongPress && activeKey != null) {
            activeKey = null
            invalidate()
        }
    }


    /** Floating text loupe above the app's cursor (space-bar trackpad). Coordinates: this view. */
    fun showCursorLoupe(x: Float, top: Float, height: Float, before: String, after: String) {
        cursorLoupe.show(x, top, height, before, after)
        invalidate()
    }

    fun hideCursorLoupe() {
        if (cursorLoupe.visible) { cursorLoupe.hide(); invalidate() }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        cursorLoupe.draw(canvas, currentTheme, width.toFloat())
        val flick = flickKey
        val key = activeKey ?: flick ?: return
        val origin = keyboardView ?: return
        val density = resources.displayMetrics.density

        // Compute local relative coordinate offset directly without WindowManager IPC
        var offsetX = 0f
        var offsetY = 0f
        var v: View? = origin
        while (v != null && v !== this.parent && v !== this) {
            offsetX += v.x
            offsetY += v.y
            v = v.parent as? View
        }

        canvas.save()
        canvas.translate(offsetX, offsetY)

        if (flick != null) drawFlick(canvas, flick, density, origin.width.toFloat())
        else magnifierPopup.draw(canvas, key, currentTheme, density, origin.width.toFloat())

        canvas.restore()
        if (magnifierPopup.isAnimating()) postInvalidateOnAnimation()
    }
}
