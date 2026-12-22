package org.iosclone.keyboard.view

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import org.iosclone.keyboard.layout.KeyDefinition
import org.iosclone.keyboard.theme.ThemeColors

/**
 * Renders the authentic iOS balloon magnifier popup bubble
 * directly above the finger on key touch down.
 * Features edge-clamping to prevent clipping on border keys (Q, P, 1, 0),
 * continuous glitch-free Bezier contour, and spring pop scaling.
 */
class KeyMagnifierPopup {

    private val bubblePath = Path()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    private var activeKey: KeyDefinition? = null
    private var pressStartTime: Long = 0L
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    fun onKeyDown(key: KeyDefinition) {
        activeKey = key
        pressStartTime = android.os.SystemClock.uptimeMillis()
    }

    /** Still easing in (the host keeps redrawing until it's done). */
    fun isAnimating(): Boolean = activeKey != null && Motion.progressMs(android.os.SystemClock.uptimeMillis() - pressStartTime) < APPEAR_MS

    /**
     * The iOS letter preview: a rounded bubble that flows into the key through smooth
     * S-curves, a soft shadow, and a short ease-in (grow a little + fade) instead of a
     * hard pop, so it's there without flashing at every keystroke.
     */
    fun draw(
        canvas: Canvas,
        key: KeyDefinition,
        theme: ThemeColors,
        density: Float,
        viewWidth: Float
    ) {
        if (key.isModifier() || key.label.length > 2) return
        val d = density
        val b = key.bounds
        val bubbleW = b.width() * 1.42f
        val bubbleH = b.height() * 1.18f
        val r = minOf(11f * d, bubbleW * 0.22f)
        val keyR = minOf(8f * d, b.width() * 0.22f)
        val margin = 3f * d

        var left = b.centerX() - bubbleW / 2f
        left = left.coerceIn(margin, maxOf(margin, viewWidth - margin - bubbleW))
        val right = left + bubbleW
        val top = b.top - bubbleH + 2f * d
        // Where the bubble's straight sides end and the curves into the key begin.
        val shoulder = b.top - bubbleH * 0.18f
        val neck = b.top + b.height() * 0.24f

        // Ease-out over APPEAR_MS: from 92% size and 55% opacity to full.
        val t = (if (activeKey === key) (Motion.progressMs(android.os.SystemClock.uptimeMillis() - pressStartTime).toFloat() / APPEAR_MS) else 1f).coerceIn(0f, 1f)
        val e = 1f - (1f - t) * (1f - t) * (1f - t)
        val scale = 0.92f + 0.08f * e
        val alpha = 0.55f + 0.45f * e

        // The shadow is a blur, far too costly to redo for every frame of the ease-in: each
        // letter's bubble is painted once, and the frames only scale and fade that picture.
        val pad = 14f * d
        val x0 = kotlin.math.floor(minOf(left, b.left) - pad); val y0 = kotlin.math.floor(top - pad)
        val w = kotlin.math.ceil(maxOf(right, b.right) + pad - x0).toInt(); val h = kotlin.math.ceil(b.bottom + pad - y0).toInt()
        val face = if (org.iosclone.keyboard.emoji.EmojiTextView.isEmoji(key.label))
            org.iosclone.keyboard.emoji.EmojiTextView.loadedTypeface() ?: Typeface.DEFAULT else Motion.keyTypeface
        val id = Look(key.label, b.left, b.top, b.right, b.bottom, viewWidth, theme.popupBackground, theme.textPrimary, theme.isDark, face)
        val picture = pictures.get(id) ?: android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888).also { bmp ->
            paintBubble(Canvas(bmp).apply { translate(-x0, -y0) }, key, theme, d, left, top, right, shoulder, neck, r, keyR, face)
            pictures.put(id, bmp)
        }
        canvas.save()
        canvas.scale(scale, scale, b.centerX(), b.bottom)
        picturePaint.alpha = (255 * alpha).toInt()
        canvas.drawBitmap(picture, x0, y0, picturePaint)
        canvas.restore()
    }

    /** Everything a bubble's picture depends on. */
    private data class Look(val label: String, val l: Float, val t: Float, val r: Float, val b: Float, val width: Float,
                            val fill: Int, val text: Int, val dark: Boolean, val face: Typeface)
    private val picturePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val pictures = object : android.util.LruCache<Look, android.graphics.Bitmap>(PICTURE_BYTES) {
        override fun sizeOf(key: Look, value: android.graphics.Bitmap) = value.byteCount
    }

    private fun paintBubble(canvas: Canvas, key: KeyDefinition, theme: ThemeColors, d: Float,
                            left: Float, top: Float, right: Float, shoulder: Float, neck: Float, r: Float, keyR: Float, face: Typeface) {
        val b = key.bounds
        bubblePath.reset()
        bubblePath.moveTo(left + r, top)
        bubblePath.lineTo(right - r, top)
        bubblePath.quadTo(right, top, right, top + r)
        bubblePath.lineTo(right, shoulder)
        // Right S-curve: leaves the bubble straight down, arrives at the key straight down.
        bubblePath.cubicTo(right, shoulder + (neck - shoulder) * 0.55f, b.right, neck - (neck - shoulder) * 0.55f, b.right, neck)
        bubblePath.lineTo(b.right, b.bottom - keyR)
        bubblePath.quadTo(b.right, b.bottom, b.right - keyR, b.bottom)
        bubblePath.lineTo(b.left + keyR, b.bottom)
        bubblePath.quadTo(b.left, b.bottom, b.left, b.bottom - keyR)
        bubblePath.lineTo(b.left, neck)
        bubblePath.cubicTo(b.left, neck - (neck - shoulder) * 0.55f, left, shoulder + (neck - shoulder) * 0.55f, left, shoulder)
        bubblePath.lineTo(left, top + r)
        bubblePath.quadTo(left, top, left + r, top)
        bubblePath.close()

        // Soft, even shadow (no hard offset copy of the shape).
        val shadowA = ((if (theme.isDark) 0.45f else 0.16f) * 255).toInt()
        shadowPaint.color = theme.popupBackground
        shadowPaint.alpha = 255
        shadowPaint.setShadowLayer(7f * d, 0f, 1.5f * d, android.graphics.Color.argb(shadowA, 0, 0, 0))
        canvas.drawPath(bubblePath, shadowPaint)
        bubblePaint.color = theme.popupBackground
        bubblePaint.alpha = 255
        canvas.drawPath(bubblePath, bubblePaint)
        // Hairline edge so the bubble separates from the keys (mostly visible in dark mode).
        edgePaint.strokeWidth = maxOf(1f, 0.6f * d)
        edgePaint.color = if (theme.isDark) android.graphics.Color.argb(40, 255, 255, 255)
            else android.graphics.Color.argb(22, 0, 0, 0)
        canvas.drawPath(bubblePath, edgePaint)

        textPaint.color = theme.textPrimary
        textPaint.alpha = 255
        textPaint.textSize = b.height() * 0.64f
        textPaint.typeface = face
        val fm = textPaint.fontMetrics
        val cy = (top + shoulder) / 2f + 1f * d
        canvas.drawText(org.iosclone.keyboard.layout.KeyboardLayoutFactory.shown(key.label), (left + right) / 2f, cy - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    companion object {
        /** How long the preview takes to appear (short: quick, but no flash). */
        const val APPEAR_MS = 70L
        /** Room for about a page of letters. */
        private const val PICTURE_BYTES = 6 * 1024 * 1024
    }
}
