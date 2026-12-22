package org.iosclone.keyboard.settings.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.iosclone.keyboard.i18n.tr

/** A group's name above its card (left out when the page already has that title). */
@Composable
fun IOSSectionHeader(title: String) {
    val dark = isSystemInDarkTheme()
    if (LocalPageTitle.current == title) { Spacer(Modifier.height(4.dp)); return }
    Text(
        text = tr(title),
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        color = iosSecondary(dark),
        modifier = Modifier.padding(start = 32.dp, end = 24.dp, top = 26.dp, bottom = 9.dp)
    )
}

/** Small label above swatches and presets inside a card. */
@Composable
fun GlassLabel(text: String, top: androidx.compose.ui.unit.Dp = 12.dp) {
    Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = iosText(isSystemInDarkTheme()), modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = top))
}

/** The row a search result points at: its page scrolls to it and it glows for a moment. */
class RowFocus { var title by mutableStateOf<String?>(null) }
val LocalRowFocus = androidx.compose.runtime.staticCompositionLocalOf<RowFocus?> { null }

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Modifier.focusable(title: String): Modifier {
    val focus = LocalRowFocus.current ?: return this
    val dark = isSystemInDarkTheme()
    val requester = remember { BringIntoViewRequester() }
    var glow by remember { mutableStateOf(false) }
    val a by animateFloatAsState(if (glow) 1f else 0f, tween(420), label = "glow")
    val room = with(androidx.compose.ui.platform.LocalDensity.current) { 180.dp.toPx() }
    var h by remember { mutableStateOf(0f) }
    LaunchedEffect(focus.title) {
        if (focus.title != title) return@LaunchedEffect
        kotlinx.coroutines.delay(420)
        requester.bringIntoView(androidx.compose.ui.geometry.Rect(0f, -room, 1f, h + room))
        glow = true
        kotlinx.coroutines.delay(900)
        glow = false
        focus.title = null
    }
    return this.onSizeChanged { h = it.height.toFloat() }.bringIntoViewRequester(requester)
        .background((if (dark) Color.White else Color.Black).copy(alpha = 0.1f * a))
}

/** Drops a leading emoji ("🌐  App Language" → "App Language") where the row has an icon. */
internal fun withoutLeadingEmoji(text: String): String {
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        val t = Character.getType(cp)
        val symbol = t == Character.OTHER_SYMBOL.toInt() || t == Character.SURROGATE.toInt() || t == Character.NON_SPACING_MARK.toInt() ||
            Character.isWhitespace(cp) || cp == 0x200D || cp in 0xFE00..0xFE0F
        if (!symbol) break
        i += Character.charCount(cp)
    }
    return if (i in 1 until text.length) text.substring(i) else text
}

private fun rowTitle(title: String): String = withoutLeadingEmoji(tr(title))

/** A frosted card: lit from above, a bright rim, a soft shadow and iOS 26's round corners. */
@Composable
fun IOSGroupedCard(content: @Composable ColumnScope.() -> Unit) {
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(26.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .shadow(if (dark) 0.dp else 12.dp, shape, ambientColor = Color(0x12000000), spotColor = Color(0x1C000000))
            .clip(shape)
            .background(glassCardBrush(dark))
            .border(0.8.dp, glassRim(dark), shape),
        content = content
    )
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.RowText(title: String, subtitle: String?, color: Color) {
    val dark = isSystemInDarkTheme()
    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
        Text(text = rowTitle(title), fontSize = 17.sp, color = color)
        if (subtitle != null) Text(text = tr(subtitle), fontSize = 13.sp, color = iosSecondary(dark), modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
fun IOSSettingsToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    showDivider: Boolean = true,
    enabled: Boolean = true
) {
    val dark = isSystemInDarkTheme()
    val press = remember { MutableInteractionSource() }
    val held by press.collectIsPressedAsState()
    Column(modifier = Modifier.fillMaxWidth().focusable(title)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .iosPressHighlight(press)
                // The whole row flips the switch (a bigger target than the switch alone).
                .toggleable(value = checked, enabled = enabled, role = Role.Switch,
                    interactionSource = press, indication = null, onValueChange = onCheckedChange)
                .heightIn(min = 54.dp)
                .padding(horizontal = 18.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RowText(title, subtitle, iosText(dark).copy(alpha = if (enabled) 1f else 0.38f))
            IOSGlassSwitch(checked = checked, enabled = enabled, pressed = held, modifier = Modifier.alpha(if (enabled) 1f else 0.4f))
        }
        if (showDivider) GlassDivider()
    }
}

@Composable
fun IOSSettingsSliderRow(
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    valueDisplay: String = "${value.toInt()}%",
    showDivider: Boolean = true
) {
    val dark = isSystemInDarkTheme()
    Column(modifier = Modifier.fillMaxWidth().focusable(title)) {
        Column(modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 13.dp, bottom = 9.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(text = rowTitle(title), fontSize = 17.sp, color = iosText(dark), modifier = Modifier.weight(1f).padding(end = 10.dp))
                Text(text = tr(valueDisplay), fontSize = 16.sp, color = iosSecondary(dark))
            }
            IOSSlider(value = value, valueRange = valueRange, onValueChange = onValueChange, dark = dark,
                modifier = Modifier.padding(top = 5.dp))
        }
        if (showDivider) GlassDivider()
    }
}

@Composable
fun IOSSettingsActionRow(
    title: String,
    subtitle: String? = null,
    trailingText: String? = null,
    titleColor: Color? = null,
    onClick: () -> Unit,
    showChevron: Boolean = true,
    showDivider: Boolean = true,
    /** Shows [trailingText] as a glass button (Check, Download) instead of a grey value. */
    asButton: Boolean = false
) {
    val dark = isSystemInDarkTheme()
    val press = remember { MutableInteractionSource() }
    // A value and an explanation: the explanation gets the whole width under them.
    val below = subtitle != null && trailingText != null && !asButton
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .focusable(title)
            .iosPressHighlight(press)
            .clickable(interactionSource = press, indication = null, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = if (below) 0.dp else 54.dp)
                .padding(start = 18.dp, end = 18.dp, top = if (below) 14.dp else 11.dp, bottom = if (below) 0.dp else 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RowText(title, subtitle.takeIf { !below }, if (titleColor != null) glassRed(dark) else iosText(dark))
            if (trailingText != null && asButton) Box(Modifier.glassButtonFace(dark, CircleShape).padding(horizontal = 14.dp, vertical = 7.dp)) {
                Text(tr(trailingText), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = glassAccent(dark), maxLines = 1)
            } else if (trailingText != null) Text(
                text = tr(trailingText),
                fontSize = 16.sp,
                color = iosSecondary(dark),
                // Long values (model names) shorten with … instead of squeezing the title.
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 4.dp).widthIn(max = 150.dp)
            )
            if (showChevron && !asButton) RowChevron()
        }
        if (below) Text(tr(subtitle!!), fontSize = 13.sp, color = iosSecondary(dark), modifier = Modifier.padding(start = 18.dp, end = 30.dp, top = 2.dp, bottom = 13.dp))
        if (showDivider) GlassDivider()
    }
}

/**
 * iOS keeps alerts and sheets compact: their text grows with the system font size only
 * a little. Large font / display sizes (common defaults on some phones) otherwise blow
 * dialogs up past the screen.
 */
@Composable
fun CompactDialogText(content: @Composable () -> Unit) {
    val d = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, d.fontScale.coerceAtMost(1.1f)),
        content = content
    )
}

/** Lists and step-by-step text read better left-aligned; short alerts stay centred as on iOS. */
internal fun alertMessageAlign(message: String): TextAlign =
    if (message.length > 220 || Regex("(?m)^\\s*(•|-|\\d+\\.)\\s").containsMatchIn(message)) TextAlign.Start else TextAlign.Center

/** Description of an iOS-style action sheet: a title and a list of options to pick from. */
data class IOSActionSheetSpec(
    val title: String,
    val options: List<String>,
    val selectedIndex: Int = -1,
    val onSelect: (Int) -> Unit
)

/** Description of an iOS-style alert: title, message, optional text input and up to three buttons. */
data class IOSAlertSpec(
    val title: String,
    val message: String? = null,
    val inputInitial: String? = null,
    val inputHint: String? = null,
    val inputPassword: Boolean = false,
    val confirmText: String = "OK",
    val dismissText: String? = null,
    val neutralText: String? = null,
    val destructive: Boolean = false,
    val onNeutral: () -> Unit = {},
    /** Last on purpose: a trailing lambda `IOSAlertSpec(...) { }` is the confirm action. */
    val onConfirm: (String) -> Unit = {}
)

/** Options to pick from, with the current one ticked, and Cancel below. */
@Composable
fun IOSActionSheet(spec: IOSActionSheetSpec, onDismiss: () -> Unit) {
    val dark = isSystemInDarkTheme()
    GlassSheet(spec.title, onDismiss, tag = "action_sheet") {
        // The options scroll when they don't fit, so the sheet never runs off the screen.
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.8f, keepShort = true).weight(1f, fill = false).glassInset().verticalScroll(rememberScrollState())) {
            spec.options.forEachIndexed { index, option ->
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .glassRowClick { spec.onSelect(index); onDismiss() }
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 18.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = tr(option), fontSize = 17.sp, fontWeight = if (index == spec.selectedIndex) FontWeight.SemiBold else FontWeight.Normal,
                        color = iosText(dark), modifier = Modifier.weight(1f).padding(end = 10.dp))
                    if (index == spec.selectedIndex) GlassCheck(true)
                }
                if (index != spec.options.lastIndex) GlassDivider()
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        GlassWideButton("Cancel", onDismiss, Modifier.fillMaxWidth())
    }
}

/**
 * iOS-style alert: a glass card with title, message, optional text field and capsule
 * buttons (Cancel / optional neutral / Confirm).
 */
@Composable
fun IOSAlertDialog(spec: IOSAlertSpec, onDismiss: () -> Unit) = CompactDialogText {
    var input by remember(spec) { mutableStateOf(spec.inputInitial ?: "") }
    val dark = isSystemInDarkTheme()
    BackHandler { onDismiss() }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val appear by animateFloatAsState(if (shown) 1f else 0f, tween(200, easing = IOSEase), label = "alert")
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = (if (dark) 0.55f else 0.32f) * appear))
            .tapOutsideToClose { onDismiss() }
    ) {
        // A compact card, at most ~75% of the screen tall.
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .systemBarsPadding()
                .imePadding()
                .padding(24.dp)
                .width(310.dp)
                .fillMaxHeight(0.8f, keepShort = true)
                .graphicsLayer { val s = 1.12f - 0.12f * appear; scaleX = s; scaleY = s; alpha = appear }
                .glassPanel(dark, RoundedCornerShape(34.dp))
                .keepTapsInside()
                .testTag("alert")
        ) {
            // Title, message and field scroll inside the card; the buttons always stay visible.
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 18.dp)
            ) {
                Text(tr(spec.title), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = iosText(dark), modifier = Modifier.fillMaxWidth())
                spec.message?.let { message ->
                    Text(tr(message), fontSize = 15.sp, color = if (dark) Color(0xFFC7C7CC) else Color(0xFF55555B),
                        modifier = Modifier.fillMaxWidth().padding(top = 7.dp))
                }
                if (spec.inputInitial != null || spec.inputHint != null) BasicTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = SettingsFont, color = iosText(dark), fontSize = 16.sp),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(glassAccent(dark)),
                    visualTransformation = if (spec.inputPassword) PasswordVisualTransformation() else VisualTransformation.None,
                    // A real password field: nothing in the prediction bar, no capitals, nothing learned.
                    keyboardOptions = if (spec.inputPassword) androidx.compose.foundation.text.KeyboardOptions(
                        capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.None, autoCorrectEnabled = false,
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Password) else androidx.compose.foundation.text.KeyboardOptions.Default,
                    modifier = Modifier.padding(top = 14.dp),
                    decorationBox = { innerField ->
                        Box(Modifier.fillMaxWidth().glassField().padding(horizontal = 14.dp, vertical = 12.dp)) {
                            if (input.isEmpty()) Text(text = tr(spec.inputHint ?: ""), fontSize = 16.sp, color = iosSecondary(dark), maxLines = 1)
                            innerField()
                        }
                    }
                )
            }
            // The buttons stack when there are three or a label is long.
            data class Btn(val text: String, val tone: GlassTone, val action: () -> Unit)
            val buttons = buildList {
                add(Btn(spec.confirmText, if (spec.destructive) GlassTone.RED else GlassTone.PROMINENT) { spec.onConfirm(input); onDismiss() })
                spec.neutralText?.let { add(Btn(it, GlassTone.NORMAL) { spec.onNeutral(); onDismiss() }) }
                spec.dismissText?.let { add(Btn(it, GlassTone.NORMAL) { onDismiss() }) }
            }
            val pad = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
            if (buttons.size > 2 || buttons.size == 2 && buttons.any { tr(it.text).length > 11 }) Column(pad, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (b in buttons) GlassWideButton(b.text, b.action, Modifier.fillMaxWidth(), b.tone)
            } else Row(pad, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (b in buttons.reversed()) GlassWideButton(b.text, b.action, Modifier.weight(1f), b.tone)
            }
        }
    }
}

/** Caps a dialog's height at [fraction] of the available space without stretching short ones. */
internal fun Modifier.fillMaxHeight(fraction: Float, keepShort: Boolean): Modifier =
    if (!keepShort) this.then(Modifier.fillMaxHeight(fraction))
    else this.then(Modifier.layout { measurable, constraints ->
        val max = if (constraints.hasBoundedHeight) (constraints.maxHeight * fraction).toInt() else constraints.maxHeight
        val p = measurable.measure(constraints.copy(maxHeight = max.coerceAtLeast(constraints.minHeight)))
        layout(p.width, p.height) { p.place(0, 0) }
    })


/**
 * The soft backdrop behind the glass cards: a neutral grey wash, lighter where light
 * falls in from the top, so the cards read as glass.
 */
@Composable
fun GlassBackdrop(dark: Boolean, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier.fillMaxSize()) {
        drawRect(if (dark) Color.Black else Color(0xFFEFEFF3))
        val r = size.width * 1.1f
        val c = androidx.compose.ui.geometry.Offset(size.width * 0.5f, -size.width * 0.35f)
        drawCircle(
            brush = androidx.compose.ui.graphics.Brush.radialGradient(
                listOf(if (dark) Color(0x662F2F35) else Color(0xCCFFFFFF), Color.Transparent), center = c, radius = r),
            radius = r, center = c)
    }
}

/**
 * iOS slider: a thin rounded track (graphite fill on a grey glass groove) and a round
 * white thumb with a soft shadow — not Material's thick split track and bar thumb.
 */
@Composable
fun IOSSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    dark: Boolean,
    modifier: Modifier = Modifier
) {
    val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val fill = if (dark) Color(0xFFD1D1D6) else Color(0xFF3A3A3E)
    val groove = if (dark) Color(0x52787880) else Color(0x29787880)
    var widthPx by remember { mutableStateOf(1f) }
    val thumb = 26.dp; val thumbW = 38.dp
    val density = androidx.compose.ui.platform.LocalDensity.current
    val thumbPx = with(density) { thumbW.toPx() }
    fun valueAt(x: Float): Float {
        val f = ((x - thumbPx / 2f) / (widthPx - thumbPx).coerceAtLeast(1f)).coerceIn(0f, 1f)
        return valueRange.start + f * span
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            // Screen readers can read and change it.
            .semantics {
                progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(value.coerceIn(valueRange.start, valueRange.endInclusive), valueRange)
                setProgress { v -> onValueChange(v.coerceIn(valueRange.start, valueRange.endInclusive)); true }
            }
            .onSizeChanged { widthPx = it.width.toFloat() }
            .pointerInput(valueRange) {
                detectTapGestures { onValueChange(valueAt(it.x)) }
            }
            .pointerInput(valueRange) {
                detectHorizontalDragGestures { change, _ -> change.consume(); onValueChange(valueAt(change.position.x)) }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(thumb)) {
            val h = 6.dp.toPx(); val cy = size.height / 2f
            val start = 0f; val end = size.width
            val x = thumbPx / 2f + (size.width - thumbPx) * fraction
            drawRoundRect(groove, topLeft = androidx.compose.ui.geometry.Offset(start, cy - h / 2), size = androidx.compose.ui.geometry.Size(end - start, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2))
            drawRoundRect(fill, topLeft = androidx.compose.ui.geometry.Offset(start, cy - h / 2), size = androidx.compose.ui.geometry.Size(x - start, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2))
            // Thumb: iOS 26's wide white capsule, with a soft shadow and a hairline edge.
            fun capsule(dy: Float, grow: Float, c: Color) = drawRoundRect(c,
                topLeft = androidx.compose.ui.geometry.Offset(x - thumbPx / 2 + 1.dp.toPx() - grow, cy - size.height / 2 + 1.dp.toPx() - grow + dy),
                size = androidx.compose.ui.geometry.Size(thumbPx - 2.dp.toPx() + 2 * grow, size.height - 2.dp.toPx() + 2 * grow),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height))
            capsule(2.dp.toPx(), 1.dp.toPx(), Color(0x14000000)); capsule(1.dp.toPx(), 0.5.dp.toPx(), Color(0x24000000)); capsule(0f, 0f, Color.White)
        }
    }
}
