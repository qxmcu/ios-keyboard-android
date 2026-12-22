package org.iosclone.keyboard.settings.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.iosclone.keyboard.R
import org.iosclone.keyboard.i18n.tr

/** iOS's ease-out for pushes and sheets. */
val IOSEase = CubicBezierEasing(0.2f, 0.85f, 0.25f, 1f)

/**
 * iOS 26 Liquid Glass switch: a capsule track, a white thumb that springs across, and
 * while it's held the thumb stretches into a clear glass lens (like iOS 26).
 */
@Composable
fun IOSGlassSwitch(checked: Boolean, enabled: Boolean = true, pressed: Boolean = false, modifier: Modifier = Modifier) {
    val dark = isSystemInDarkTheme()
    val on by animateFloatAsState(if (checked) 1f else 0f, tween(220), label = "track")
    val thumbW by animateDpAsState(if (pressed) 42.dp else 37.dp, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium), label = "thumbW")
    val travel by animateFloatAsState(if (checked) 1f else 0f, spring(dampingRatio = 0.72f, stiffness = 520f), label = "thumbX")
    val glass by animateFloatAsState(if (pressed) 1f else 0f, tween(140), label = "glass")
    val trackW = 63.dp; val trackH = 28.dp; val inset = 2.dp
    val x = inset + (trackW - inset * 2 - thumbW) * travel
    val pill = RoundedCornerShape(50)
    val off = if (dark) Color(0x52787880) else Color(0x2E787880)
    val onBrush = if (dark) Brush.verticalGradient(listOf(Color(0xFFA6A6AD), Color(0xFF85858C)))
        else Brush.verticalGradient(listOf(Color(0xFF3A3A3E), Color(0xFF222225)))
    Box(modifier.size(trackW, trackH).clip(pill).background(off)) {
        Box(Modifier.fillMaxSize().alpha(on).background(onBrush))
        Box(
            Modifier.offset(x = x, y = inset).size(thumbW, trackH - inset * 2)
                .shadow((2.5f * (1 - glass)).dp + 1.dp, pill, ambientColor = Color(0x33000000), spotColor = Color(0x40000000))
                .clip(pill)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 1f - 0.45f * glass), Color.White.copy(alpha = 1f - 0.65f * glass))
                    )
                )
                .border(
                    (0.6f + 0.6f * glass).dp,
                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.9f), Color.White.copy(alpha = 0.25f + 0.2f * glass))),
                    pill
                )
        )
    }
}

/** iOS row press: the row greys a little while held (no Material ripple). */
@Composable
fun Modifier.iosPressHighlight(source: MutableInteractionSource): Modifier {
    val dark = isSystemInDarkTheme()
    val pressed by source.collectIsPressedAsState()
    val c by animateColorAsState(
        if (pressed) (if (dark) Color(0x1FFFFFFF) else Color(0x12000000)) else Color.Transparent,
        tween(if (pressed) 60 else 260), label = "press"
    )
    return this.background(c)
}

/** A row that greys while held, everywhere a plain clickable would show Material's ripple. */
fun Modifier.glassRowClick(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    iosPressHighlight(src).clickable(interactionSource = src, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
}

/** Buttons sink a little under the finger and spring back. */
fun Modifier.glassPress(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.94f else 1f, spring(dampingRatio = 0.55f, stiffness = 700f), label = "press")
    scale(s).alpha(if (pressed) 0.82f else 1f)
        .clickable(interactionSource = src, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
}

enum class GlassTone { NORMAL, PROMINENT, RED }

/** The body of every glass button: a lit gradient with a light rim. */
fun Modifier.glassButtonFace(dark: Boolean, shape: Shape, tone: GlassTone = GlassTone.NORMAL): Modifier {
    val fill = when (tone) {
        GlassTone.PROMINENT -> if (dark) listOf(Color(0xFFFFFFFF), Color(0xFFDCDCE2)) else listOf(Color(0xFF3E3E43), Color(0xFF1B1B1E))
        GlassTone.RED -> if (dark) listOf(Color(0x40FF453A), Color(0x2BFF453A)) else listOf(Color(0x1FFF3B30), Color(0x1AFF3B30))
        GlassTone.NORMAL -> if (dark) listOf(Color(0xFF424247), Color(0xFF323236)) else listOf(Color(0xFFF7F7FA), Color(0xFFE7E7EC))
    }
    val rim = when (tone) {
        GlassTone.PROMINENT -> if (dark) listOf(Color.White, Color(0x33FFFFFF)) else listOf(Color(0x59FFFFFF), Color(0x0DFFFFFF))
        GlassTone.RED -> listOf(Color(0x33FF453A), Color(0x14FF453A))
        GlassTone.NORMAL -> if (dark) listOf(Color(0x3DFFFFFF), Color(0x12FFFFFF)) else listOf(Color.White, Color(0x1F000000))
    }
    return this.clip(shape).background(Brush.verticalGradient(fill)).border(0.7.dp, Brush.verticalGradient(rim), shape)
}

fun glassButtonText(dark: Boolean, tone: GlassTone): Color = when (tone) {
    GlassTone.PROMINENT -> onGlassAccent(dark)
    GlassTone.RED -> glassRed(dark)
    GlassTone.NORMAL -> glassAccent(dark)
}

/** Liquid Glass capsule button: graphite glass, or filled when [prominent]. */
@Composable
fun GlassCapsuleButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, prominent: Boolean = false,
    tone: GlassTone = if (prominent) GlassTone.PROMINENT else GlassTone.NORMAL, enabled: Boolean = true, compact: Boolean = false
) {
    val dark = isSystemInDarkTheme()
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.4f)
            .glassPress(enabled, onClick)
            .glassButtonFace(dark, RoundedCornerShape(50), tone)
            .heightIn(min = if (compact) 32.dp else 36.dp)
            .padding(horizontal = if (compact) 13.dp else 16.dp, vertical = if (compact) 5.dp else 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(tr(text), fontSize = if (compact) 14.sp else 15.sp, fontWeight = FontWeight.SemiBold, color = glassButtonText(dark, tone), maxLines = 1)
    }
}

/** The two big buttons at the end of a sheet share the width; labels may take two lines. */
@Composable
fun GlassWideButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, tone: GlassTone = GlassTone.NORMAL, enabled: Boolean = true) {
    val dark = isSystemInDarkTheme()
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.4f)
            .glassPress(enabled, onClick)
            .glassButtonFace(dark, RoundedCornerShape(50), tone)
            .heightIn(min = 50.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(tr(text), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = glassButtonText(dark, tone), maxLines = 2, textAlign = TextAlign.Center)
    }
}

/** Round glass button with a symbol (back, close, up, down, delete). */
@Composable
fun GlassIconButton(
    @DrawableRes icon: Int, description: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    size: Dp = 36.dp, tone: GlassTone = GlassTone.NORMAL, enabled: Boolean = true
) {
    val dark = isSystemInDarkTheme()
    val label = tr(description)
    Box(
        modifier
            .alpha(if (enabled) 1f else 0.35f)
            .semantics { contentDescription = label }
            .glassPress(enabled, onClick)
            .size(size)
            .glassButtonFace(dark, CircleShape, tone),
        contentAlignment = Alignment.Center
    ) { Icon(painterResource(icon), null, tint = glassButtonText(dark, tone), modifier = Modifier.size(size * 0.54f)) }
}

/** Round checkmark: filled graphite when on, an empty ring when off. */
@Composable
fun GlassCheck(on: Boolean, modifier: Modifier = Modifier, ring: Boolean = true) {
    val dark = isSystemInDarkTheme()
    if (!on) {
        Box(modifier.size(24.dp).then(if (ring) Modifier.border(1.5.dp, iosSecondary(dark).copy(alpha = 0.45f), CircleShape) else Modifier))
        return
    }
    Box(modifier.size(24.dp).glassButtonFace(dark, CircleShape, GlassTone.PROMINENT), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_set_check), null, tint = onGlassAccent(dark), modifier = Modifier.size(15.dp))
    }
}

/** iOS segmented control in glass. */
@Composable
fun GlassSegmented(options: List<String>, selected: Int, onPick: (Int) -> Unit, modifier: Modifier = Modifier) {
    val dark = isSystemInDarkTheme()
    val pill = RoundedCornerShape(50)
    Row(modifier.fillMaxWidth().clip(pill).background(glassCapsule(dark)).padding(3.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f)
                    .semantics { this.selected = on }
                    .then(if (on) Modifier.shadow(3.dp, pill, ambientColor = Color(0x22000000), spotColor = Color(0x33000000)).glassButtonFace(dark, pill) else Modifier.clip(pill))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Tab) { onPick(i) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) { Text(tr(label), fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, color = if (on) iosText(dark) else iosSecondary(dark)) }
        }
    }
}

/** The grey glass well text fields sit in. */
@Composable
fun Modifier.glassField(): Modifier {
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(16.dp)
    return this.clip(shape).background(glassCapsule(dark)).border(0.6.dp, if (dark) Color(0x14FFFFFF) else Color(0x0D000000), shape)
}

/** The grouped list inside a sheet. */
@Composable
fun Modifier.glassInset(): Modifier {
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(24.dp)
    return this.clip(shape).background(if (dark) Color(0xFF2C2C2F) else Color(0xFFFFFFFF))
        .border(0.7.dp, if (dark) glassRim(true) else Brush.verticalGradient(listOf(Color.White, Color(0x0F000000))), shape)
}

@Composable
fun GlassDivider(start: Dp = 18.dp) {
    val dark = isSystemInDarkTheme()
    Box(Modifier.fillMaxWidth().padding(start = start, end = 18.dp).height(0.5.dp).background((if (dark) IOSDarkSeparator else IOSLightSeparator).copy(alpha = 0.7f)))
}

/**
 * Every sheet: it glides up over a dimmed page, with a title row (Done on the right), its
 * content, and buttons at the end. A tap outside and the Back button both close it.
 */
@Composable
fun GlassSheet(
    title: String,
    onClose: () -> Unit,
    subtitle: String? = null,
    tag: String = "sheet",
    maxWidth: Dp = 460.dp,
    dismissable: Boolean = true,
    actions: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) = CompactDialogText {
    val dark = isSystemInDarkTheme()
    BackHandler { if (dismissable) onClose() }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val appear by animateFloatAsState(if (shown) 1f else 0f, tween(320, easing = IOSEase), label = "sheet")
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = (if (dark) 0.55f else 0.32f) * appear))
            .tapOutsideToClose { if (dismissable) onClose() },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            Modifier.systemBarsPadding().imePadding().padding(start = 8.dp, end = 8.dp, top = 24.dp, bottom = 8.dp)
                .widthIn(max = maxWidth).fillMaxWidth()
                .graphicsLayer { translationY = (1f - appear) * 220.dp.toPx(); alpha = appear.coerceIn(0f, 1f) }
                .glassPanel(dark, RoundedCornerShape(36.dp))
                .keepTapsInside()
                .testTag(tag)
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp).size(36.dp, 5.dp).clip(CircleShape).background(iosSecondary(dark).copy(alpha = 0.4f)))
            Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 14.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr(title), fontSize = 21.sp, fontWeight = FontWeight.Bold, color = iosText(dark), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { actions() }
            }
            if (subtitle != null) Text(tr(subtitle), fontSize = 14.sp, color = iosSecondary(dark), modifier = Modifier.padding(start = 22.dp, end = 22.dp, bottom = 4.dp))
            Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 14.dp), content = content)
        }
    }
}

/** The body of sheets and alerts. */
fun Modifier.glassPanel(dark: Boolean, shape: Shape): Modifier = this
    .shadow(30.dp, shape, ambientColor = Color(0x40000000), spotColor = Color(0x59000000))
    .clip(shape)
    .background(if (dark) Brush.verticalGradient(listOf(Color(0xFF242426), Color(0xFF1A1A1C))) else Brush.verticalGradient(listOf(Color(0xFFF7F7FA), Color(0xFFEFEFF4))))
    .border(0.8.dp, glassRim(dark), shape)

/**
 * Sheets: a tap on the dimmed backdrop closes; taps on the card stay in it. Done with
 * pointer input (not clickable) so screen readers still see every control inside.
 */
fun Modifier.tapOutsideToClose(onClose: () -> Unit): Modifier =
    this.pointerInput(onClose) { detectTapGestures(onTap = { onClose() }) }

fun Modifier.keepTapsInside(): Modifier = this.pointerInput(Unit) { detectTapGestures { } }
