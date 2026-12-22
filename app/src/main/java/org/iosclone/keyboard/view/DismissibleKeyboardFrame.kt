package org.iosclone.keyboard.view

import android.content.Context
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import org.iosclone.keyboard.layout.KeyType
import kotlin.math.abs

/**
 * Pull the keyboard down to close it (Settings › Gestures › Swipe Down to Close).
 *  - From the prediction bar: 44 dp down, mostly vertical (dy > 2·dx, dx ≤ 36 dp).
 *  - From a letter key, only with glide typing off: 100 dp down, dx ≤ 22 dp, within the
 *    long-press delay. Never from space (trackpad) or delete (repeats).
 *  - Never with a second finger, or while [canClose] says a page or the accent bar is up.
 * While the finger moves the keyboard slides down by 40% of the pull and springs back
 * if let go early. Touches always reach the keys too; on close they get ACTION_CANCEL.
 */
class DismissibleKeyboardFrame(context: Context) : FrameLayout(context) {
    /** The prediction bar area (its host), the keys, and the panel that slides. */
    var bar: View? = null
    var keys: IOSKeyboardView? = null
    var slide: View? = null
    /** The setting is on and no page, accent bar or loupe is up. */
    var canClose: () -> Boolean = { false }
    var glideTyping: () -> Boolean = { true }
    var longPressMs: () -> Int = { 400 }
    var onClose: (() -> Unit)? = null

    private val bounds = Rect()
    private val dp = resources.displayMetrics.density
    private var startX = 0f
    private var startY = 0f
    private var fromBar = false
    private var tracking = false
    private var sliding = false
    private var closed = false

    private fun inside(view: View?, e: MotionEvent): Boolean {
        if (view == null || !view.isShown) return false
        view.getDrawingRect(bounds)
        offsetDescendantRectToMyCoords(view, bounds)
        return bounds.contains(e.x.toInt(), e.y.toInt())
    }

    private fun startsOnLetter(e: MotionEvent): Boolean {
        val k = keys ?: return false
        if (!inside(k, e)) return false
        val key = k.layout?.findKeyAt(e.x - bounds.left, e.y - bounds.top) ?: return false
        return key.keyType == KeyType.CHARACTER && key.label.isNotBlank() && key.label.any { it.isLetter() }
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                closed = false
                sliding = false
                startX = e.x; startY = e.y
                fromBar = inside(bar, e)
                tracking = canClose() && (fromBar || (!glideTyping() && startsOnLetter(e)))
            }
            else -> if (closed) return true
        }
        if (tracking && e.actionMasked != MotionEvent.ACTION_DOWN) {
            val dy = e.y - startY
            val dx = abs(e.x - startX)
            val limitX = (if (fromBar) 36 else 22) * dp
            when {
                e.pointerCount != 1 || e.actionMasked == MotionEvent.ACTION_POINTER_DOWN ||
                    e.actionMasked == MotionEvent.ACTION_CANCEL || dy < -10 * dp || dx > limitX ||
                    (!fromBar && e.eventTime - e.downTime >= longPressMs()) || !canClose() -> stopTracking()
                dy >= (if (fromBar) 44 else 100) * dp && dy > 2 * dx -> {
                    tracking = false
                    closed = true
                    val cancel = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
                    try { super.dispatchTouchEvent(cancel) } finally { cancel.recycle() }
                    slide?.animate()?.cancel()
                    slide?.translationY = 0f
                    sliding = false
                    onClose?.invoke()
                    return true
                }
                e.actionMasked == MotionEvent.ACTION_UP -> stopTracking()
                dy > 12 * dp -> { sliding = true; slide?.translationY = (dy - 12 * dp) * 0.4f }
            }
        }
        // Keep the moves coming while the bar has nothing tappable under the finger.
        return super.dispatchTouchEvent(e) || tracking
    }

    private fun stopTracking() {
        tracking = false
        if (!sliding) return
        sliding = false
        val v = slide ?: return
        val ms = Motion.durationMs(260)
        if (ms <= 0) v.translationY = 0f
        else v.animate().translationY(0f).setDuration(ms).setInterpolator(OvershootInterpolator(1.2f)).start()
    }

    /** Tests: the keyboard is pulled down right now. */
    fun isSlidingForTest() = sliding
}
