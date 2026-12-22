package org.iosclone.keyboard.view

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils

/**
 * The face of every glass button and card on the keyboard, matching the buttons in Settings:
 * [color] lit a little from above, with a thin rim that is bright at the top and fades down.
 * [radius] in pixels; null = a capsule (or a circle, when the view is square).
 */
class GlassFace(
    private val color: Int, private val dark: Boolean, private val density: Float,
    private val radius: Float? = null, private val depth: Float = 1f
) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = maxOf(1f, 0.8f * density) }
    private val r = RectF()
    private var level = 255

    private fun mix(to: Int, amount: Float): Int =
        ColorUtils.setAlphaComponent(ColorUtils.blendARGB(ColorUtils.setAlphaComponent(color, 255), to, amount * depth), Color.alpha(color))

    override fun onBoundsChange(b: Rect) {
        val half = rim.strokeWidth / 2f
        r.set(b.left + half, b.top + half, b.right - half, b.bottom - half)
        // A filled button (graphite in light mode, white in dark) gets a stronger light than a clear one.
        val lum = ColorUtils.calculateLuminance(ColorUtils.setAlphaComponent(color, 255))
        val top = if (lum > 0.6) mix(Color.WHITE, 0.5f) else mix(Color.WHITE, 0.14f)
        val bottom = if (lum > 0.6) mix(0xFF8E8E99.toInt(), 0.2f) else mix(Color.BLACK, 0.12f)
        fill.shader = LinearGradient(0f, r.top, 0f, r.bottom, top, bottom, Shader.TileMode.CLAMP)
        val rims = when {
            lum <= 0.6 -> intArrayOf(0x52FFFFFF, 0x12FFFFFF)
            dark -> intArrayOf(Color.WHITE, 0x33FFFFFF)
            else -> intArrayOf(Color.WHITE, 0x24000000)
        }
        rim.shader = LinearGradient(0f, r.top, 0f, r.bottom, rims[0], rims[1], Shader.TileMode.CLAMP)
    }

    private fun corner() = (radius ?: (r.height() / 2f)).coerceAtMost(minOf(r.width(), r.height()) / 2f)

    override fun draw(canvas: Canvas) {
        if (r.isEmpty) return
        val c = corner()
        canvas.drawRoundRect(r, c, c, fill)
        canvas.drawRoundRect(r, c, c, rim)
    }

    override fun getOutline(outline: Outline) {
        val b = bounds
        outline.setRoundRect(b, (radius ?: (b.height() / 2f)).coerceAtMost(minOf(b.width(), b.height()) / 2f))
        outline.alpha = level / 255f
    }

    override fun setAlpha(alpha: Int) { level = alpha; fill.alpha = alpha; rim.alpha = alpha; invalidateSelf() }
    override fun getAlpha(): Int = level
    override fun setColorFilter(filter: ColorFilter?) { fill.colorFilter = filter; invalidateSelf() }
    @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
