package org.iosclone.keyboard.view

import android.content.Context
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import org.iosclone.keyboard.layout.KeyType
import kotlin.math.abs

/** Handle pull-down before a key, prediction or inline autofill chip commits on release. */
internal class DismissibleKeyboardFrame(context: Context, private val hide: () -> Unit) : FrameLayout(context) {
    lateinit var strip: SuggestionStripView
    lateinit var keys: IOSKeyboardView
    private val bounds = Rect()
    private val dp = resources.displayMetrics.density
    private var startX = 0f
    private var startY = 0f
    private var fromStrip = false
    private var tracking = false
    private var dismissed = false

    private fun inside(view: View, e: MotionEvent): Boolean {
        if (view.visibility != VISIBLE) return false
        view.getDrawingRect(bounds)
        offsetDescendantRectToMyCoords(view, bounds)
        return bounds.contains(e.x.toInt(), e.y.toInt())
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            dismissed = false
            startX = e.x
            startY = e.y
            fromStrip = inside(strip, e)
            // Never start on space (trackpad), backspace (repeat), or a panel's scroll area.
            tracking = fromStrip || (inside(keys, e) &&
                keys.layout?.findKeyAt(e.x - bounds.left, e.y - bounds.top)?.keyType == KeyType.CHARACTER)
        } else if (dismissed) {
            return true
        } else if (tracking) {
            val dy = e.y - startY
            val dx = abs(e.x - startX)
            // A turn, second finger or long press gives the whole gesture to the child.
            if (e.pointerCount != 1 || e.actionMasked == MotionEvent.ACTION_CANCEL ||
                dy < -10 * dp || dx > (if (fromStrip) 36 else 22) * dp ||
                (!fromStrip && (strip.showsTransientContent || e.eventTime - e.downTime >= keys.preferences.longPressDelayMs))
            ) {
                tracking = false
            } else if (dy >= (if (fromStrip) 44 else 100) * dp && dy > 2 * dx) {
                tracking = false
                dismissed = true
                val cancel = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
                try { super.dispatchTouchEvent(cancel) } finally { cancel.recycle() }
                hide()
                return true
            }
        }
        // Keep receiving moves when the prediction strip has no tappable content.
        return super.dispatchTouchEvent(e) || tracking
    }
}
