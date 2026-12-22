package org.iosclone.keyboard.settings.ui

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.iosclone.keyboard.view.Motion

/** The curve of an iOS page push: quick off the mark, then a long soft landing. */
private val PagePush = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
private const val PUSH_MS = 460L

/**
 * The front page with one page at most on top of it, moving like iOS: the new page slides in
 * from the side over the old one, which drifts a little the same way and dims. Back slides it
 * off again, and the Back gesture drags it along with the finger.
 *
 * The front page stays built underneath, and a new page is built and drawn once off-screen
 * before it starts to move, so no frame of the slide has to wait for a page to be put together.
 */
@Composable
fun PageStack(page: SettingsPage, onHome: () -> Unit, home: @Composable () -> Unit, detail: @Composable (SettingsPage) -> Unit) {
    val side = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val dark = isSystemInDarkTheme()
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    /** The page on top; it stays while it slides away. */
    var top by remember { mutableStateOf(page.takeIf { it != SettingsPage.HOME }) }
    /** 0 = only the front page shows, 1 = the page covers it. */
    val open = remember { Animatable(if (page == SettingsPage.HOME) 0f else 1f) }
    val covered by remember { derivedStateOf { open.value >= 1f && top != null } }

    suspend fun slide(to: Float) {
        val ms = Motion.durationMs(PUSH_MS).toInt()
        if (ms <= 0) open.snapTo(to) else open.animateTo(to, tween(ms, easing = PagePush))
    }

    LaunchedEffect(page) {
        if (page == SettingsPage.HOME) {
            if (top != null) { slide(0f); top = null }
        } else {
            if (top != null && top != page && open.value < 1f) open.snapTo(0f)
            focus.clearFocus()
            top = page
            if (open.value < 1f) {
                if (Motion.durationMs(PUSH_MS) > 0) repeat(2) { withFrameNanos { } }
                slide(1f)
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { translationX = -side * 0.28f * size.width * open.value }
                // Fully covered: still built, but not drawn, touched or read out.
                .layout { m, c -> val p = m.measure(c); layout(p.width, p.height) { if (!covered) p.place(0, 0) } }
                .then(if (covered) Modifier.clearAndSetSemantics { } else Modifier)
        ) { home() }

        top?.let { t ->
            // Dims what is underneath, and keeps taps off it while a page is opening.
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer { alpha = open.value * if (dark) 0.42f else 0.14f }
                    .background(Color.Black)
                    .then(if (page == SettingsPage.HOME) Modifier else Modifier.pointerInput(Unit) {
                        awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Main).changes.forEach { it.consume() } }
                    })
            )
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer { translationX = side * size.width * (1f - open.value) }
                    .drawBehind {
                        // The soft shadow along the page's leading edge.
                        if (open.value < 1f) {
                            val w = 14.dp.toPx()
                            val x = if (side > 0) -w else size.width
                            val c = listOf(Color.Transparent, Color.Black.copy(alpha = 0.13f)).let { if (side > 0) it else it.reversed() }
                            drawRect(Brush.horizontalGradient(c, startX = x, endX = x + w), Offset(x, 0f), Size(w, size.height))
                        }
                    }
            ) { key(t) { detail(t) } }
        }
    }

    PredictiveBackHandler(enabled = page != SettingsPage.HOME) { events ->
        var startX = Float.NaN
        try {
            events.collect { e ->
                if (startX.isNaN()) startX = e.touchX
                open.snapTo(1f - dragged(e, startX, side))
            }
            onHome()
        } catch (e: CancellationException) {
            scope.launch { slide(1f) }
            throw e
        }
    }
}

/** How far the page has been pulled off, 0 to 1: along with the finger from its own edge, a hint from the other. */
private fun dragged(e: BackEventCompat, startX: Float, side: Float): Float {
    val w = android.content.res.Resources.getSystem().displayMetrics.widthPixels.toFloat().coerceAtLeast(1f)
    val own = e.swipeEdge == if (side > 0) BackEventCompat.EDGE_LEFT else BackEventCompat.EDGE_RIGHT
    return if (own) (side * (e.touchX - startX) / w).coerceIn(0f, 1f) else (e.progress * 0.2f).coerceIn(0f, 1f)
}
