package org.iosclone.keyboard.view

import org.iosclone.keyboard.i18n.tr

import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.text.format.DateUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import org.iosclone.keyboard.clipboard.ClipboardEntry
import org.iosclone.keyboard.clipboard.ClipboardManagerHelper
import org.iosclone.keyboard.theme.ThemeColors

/** What a clip looks like, for its leading icon. */
enum class ClipKind(val icon: String, val tint: Int, val tint2: Int, val label: String) {
    // Graphite glass badges in a few shades (the icon tells the kinds apart).
    LINK("ic_link", 0xFF2C2C2E.toInt(), 0xFF636366.toInt(), "Link"),
    EMAIL("ic_mail", 0xFF3A3A3C.toInt(), 0xFF7C7C80.toInt(), "Email"),
    CODE("ic_number", 0xFF48484A.toInt(), 0xFF8E8E93.toInt(), "Code"),
    PHONE("ic_number", 0xFF3A3A3C.toInt(), 0xFF7C7C80.toInt(), "Phone"),
    NUMBER("ic_number", 0xFF48484A.toInt(), 0xFF8E8E93.toInt(), "Number"),
    TEXT("ic_text_doc", 0xFF8E8E93.toInt(), 0xFFAEAEB2.toInt(), "Text");

    companion object {
        private val url = Regex("""^(https?://|www\.)\S+$""", RegexOption.IGNORE_CASE)
        private val email = Regex("""^[\w.+-]+@[\w-]+\.[\w.-]+$""")
        private val number = Regex("""^[+\d][\d\s().,\-/#]{2,}$""")
        private val code = Regex("""^(?:\d{4,8}|[A-Z0-9]{6,8}|\d{3}[- ]\d{3})$""")
        private val phone = Regex("""^\+?[\d\s().\-]{7,}$""")

        private val linkInside = Regex("""(?:https?://|www\.)[^\s<>"“”]+""", RegexOption.IGNORE_CASE)

        /** The link inside a longer copy ("Look: https://a.b/c"), or null when there is none or nothing else. */
        fun linkIn(text: String): String? {
            if (text.length > 4000) return null
            val link = linkInside.find(text)?.value?.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '\'', '’') ?: return null
            return link.takeIf { it.length < text.trim().length }
        }

        fun of(text: String): ClipKind {
            if (text.length > 2000) return TEXT // long copies are never a link / code / number
            val t = text.trim()
            return when {
                url.matches(t) -> LINK
                email.matches(t) -> EMAIL
                code.matches(t) && t.any { it.isDigit() } -> CODE
                phone.matches(t) && t.count { it.isDigit() } in 7..15 && (t.startsWith("+") || t.contains(' ') || t.contains('-') || t.contains('(')) -> PHONE
                number.matches(t) && t.count { it.isDigit() } >= 3 -> NUMBER
                else -> TEXT
            }
        }

        /** "https://www.github.com/user/repo" → ("github.com", "/user/repo"). */
        fun splitLink(t: String): Pair<String, String> {
            val noScheme = t.trim().replace(Regex("^(?i)https?://"), "").removePrefix("www.")
            val slash = noScheme.indexOf('/')
            return if (slash < 0) noScheme to "" else noScheme.substring(0, slash) to noScheme.substring(slash).trimEnd('/')
        }
    }
}

/**
 * Clipboard history page shown in place of the keys. Styled like an iOS inset-grouped
 * list sitting on the Liquid Glass panel: a title bar with round glass buttons, Pinned
 * and Recent sections, typed icons (link / email / number / text) and relative times.
 * Tap a clip to paste it; hold for Pin / Copy / Delete.
 */

class ClipboardDrawerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    var onClipSelected: ((String) -> Unit)? = null
    /** A photo was tapped (the service sends it to the app or copies it). */
    var onImageSelected: ((ClipboardEntry) -> Unit)? = null
    var onCloseRequested: (() -> Unit)? = null
    /** True in an address bar: a tap pastes only the link of a longer clip. */
    var linkOnly: () -> Boolean = { false }
    /** Clips picked with Select (in the order they were tapped), or null when not selecting. */
    private var selected: LinkedHashSet<Long>? = null
    /** Hold menu › Copy on a photo: put it on the system clipboard. */
    var onImageCopy: ((ClipboardEntry) -> Unit)? = null
    var historyEnabled: Boolean = true
    /** Search or Rename needs the keys: the service shows them under the page. */
    var onInputRequested: (() -> Unit)? = null
    /** Cancel / Done in the typing field. */
    var onInputClosed: ((keep: Boolean) -> Unit)? = null
    /** The photo button: pick a photo to add. */
    var onAddPhoto: (() -> Unit)? = null

    /** What the keys are typing into: null, "search" or "rename". */
    var inputMode: String? = null
        private set
    private var inputText = ""
    private var renameId = 0L
    /** The search the list is filtered by (kept after Return). */
    private var query = ""

    private var helper: ClipboardManagerHelper? = null
    private var theme: ThemeColors = ThemeColors.Light
    private val ui = GlassUi(context, theme)
    private val header = LinearLayout(context)
    /** 1.7.0: the clips in a RecyclerView, so a long history (Keep Up To 500) only builds the rows on screen. */
    private val items = ArrayList<Item>()
    private val adapter = ClipAdapter()
    private val scroll = androidx.recyclerview.widget.RecyclerView(context)
    private val empty = LinearLayout(context)
    private val inputRow = LinearLayout(context)
    private val inputPill = LinearLayout(context)
    private val inputField = android.widget.TextView(context)
    private val inputDone = android.widget.TextView(context)
    private val filterRow = LinearLayout(context)
    private val filterScroll = android.widget.HorizontalScrollView(context)
    private val prefs by lazy { org.iosclone.keyboard.settings.KeyboardPreferences(context) }
    private sealed class Item {
        class Caption(val title: String) : Item()
        class Clip(val clip: ClipboardEntry, val first: Boolean, val last: Boolean) : Item()
    }
    private val thumbs = object : android.util.LruCache<String, android.graphics.Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap) = value.byteCount
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.TRANSPARENT)
        header.orientation = HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(ui.dp(18f), ui.dp(10f), ui.dp(12f), ui.dp(6f))
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, ui.dp(56f)))
        inputRow.orientation = HORIZONTAL
        inputRow.gravity = Gravity.CENTER_VERTICAL
        inputRow.setPadding(ui.dp(12f), 0, ui.dp(12f), ui.dp(6f))
        inputPill.orientation = HORIZONTAL
        inputPill.gravity = Gravity.CENTER_VERTICAL
        inputPill.setPadding(ui.dp(12f), 0, ui.dp(12f), 0)
        inputField.textSize = 16f
        inputField.maxLines = 1
        inputField.ellipsize = TextUtils.TruncateAt.START
        inputPill.addView(inputField, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        inputRow.addView(inputPill, LayoutParams(0, ui.dp(38f), 1f))
        inputDone.textSize = 16f
        inputDone.setPadding(ui.dp(12f), ui.dp(8f), ui.dp(4f), ui.dp(8f))
        inputDone.setOnClickListener { onInputClosed?.invoke(inputMode == "rename") }
        inputRow.addView(inputDone, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        inputRow.visibility = View.GONE
        addView(inputRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        filterRow.orientation = HORIZONTAL
        filterRow.setPadding(ui.dp(12f), 0, ui.dp(12f), ui.dp(6f))
        filterScroll.isHorizontalScrollBarEnabled = false
        filterScroll.overScrollMode = View.OVER_SCROLL_NEVER
        filterScroll.addView(filterRow)
        filterScroll.visibility = View.GONE
        addView(filterScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val body = FrameLayout(context)
        scroll.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(context)
        scroll.adapter = adapter
        scroll.itemAnimator = null
        androidx.recyclerview.widget.ItemTouchHelper(SwipeAway()).attachToRecyclerView(scroll)
        scroll.setPadding(0, 0, 0, ui.dp(12f))
        scroll.clipToPadding = false
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        body.addView(scroll, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        empty.orientation = VERTICAL
        empty.gravity = Gravity.CENTER
        body.addView(empty, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun bindHelper(h: ClipboardManagerHelper) {
        helper = h
        refreshClips()
    }

    fun applyTheme(t: ThemeColors) {
        theme = t
        ui.theme = t
        inputPill.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(if (t.isDark) 0x29FFFFFF else 0x14000000); cornerRadius = ui.dp(19f).toFloat()
        }
        inputDone.setTextColor(t.accentBlue)
        updateInputField()
        refreshClips()
    }

    // ---------------------------------------------------------------- search and rename

    /** Starts typing into the search field (Search) or a clip's name (Rename). */
    fun beginInput(mode: String, clip: ClipboardEntry? = null) {
        inputMode = mode
        renameId = clip?.id ?: 0L
        inputText = if (mode == "rename") clip?.label.orEmpty() else query
        inputDone.text = if (mode == "rename") tr("Done") else tr("Cancel")
        inputRow.visibility = View.VISIBLE
        updateInputField()
    }

    fun typedInput(): String = inputText
    fun appendInput(text: String) { inputText += text; inputChanged() }
    fun deleteInputChar() { if (inputText.isNotEmpty()) { inputText = inputText.dropLast(1); inputChanged() } }

    /** Ends typing. Search: [keep] keeps the list filtered. Rename: [keep] saves the name. */
    fun endInput(keep: Boolean) {
        val mode = inputMode ?: return
        inputMode = null
        if (mode == "rename") {
            if (keep && renameId != 0L) helper?.renameClip(renameId, inputText.trim().ifEmpty { null })
        } else if (!keep) query = ""
        inputText = ""
        inputRow.visibility = if (query.isNotEmpty()) View.VISIBLE else View.GONE
        inputDone.text = tr("Clear")
        updateInputField()
        refreshClips()
    }

    /** Clears a kept search (the Clear button after Return). */
    private fun clearSearch() { query = ""; inputRow.visibility = View.GONE; refreshClips() }

    private fun inputChanged() {
        updateInputField()
        if (inputMode == "search") { query = inputText; refreshClips() }
    }

    private fun updateInputField() {
        val typing = inputMode != null
        val shown = if (typing) inputText else query
        if (shown.isEmpty()) {
            inputField.text = if (inputMode == "rename") tr("Name") else tr("Search Clipboard")
            inputField.setTextColor(theme.textSecondary)
        } else {
            inputField.text = if (typing) "$shown|" else shown
            inputField.setTextColor(theme.textPrimary)
        }
        if (!typing) inputDone.setOnClickListener { clearSearch() }
        else inputDone.setOnClickListener { onInputClosed?.invoke(inputMode == "rename") }
    }

    /** Tests: the kept or typed search. */
    fun queryForTest() = query

    private fun buildHeader(hasClearable: Boolean) {
        header.removeAllViews()
        selected?.let { ids -> buildSelectHeader(ids); return }
        header.addView(ui.text("Clipboard", 21f, bold = true), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        if (historyEnabled) {
            header.addView(ui.circleButton("ic_search", tr("Search Clipboard")) { if (inputMode == null) { beginInput("search"); onInputRequested?.invoke() } }
                .apply { tag = "clip_search" })
            header.addView(ui.circleButton("ic_photo", tr("Add Photo")) { onAddPhoto?.invoke() }.apply { tag = "clip_add_photo" })
        }
        if (hasClearable) header.addView(ui.circleButton("ic_trash", tr("Clear history")) { confirmClear() })
        header.addView(ui.circleButton("ic_xmark", tr("Close")) { onCloseRequested?.invoke() })
    }

    /** Select: how many are picked, and what to do with them. */
    private fun buildSelectHeader(ids: LinkedHashSet<Long>) {
        header.addView(ui.text(ids.size.toString() + " " + tr("Selected"), 21f, bold = true), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val clips = helper?.getRecentClips().orEmpty().associateBy { it.id }
        val picked = ids.mapNotNull { clips[it] }
        if (picked.any { !it.isImage }) header.addView(ui.circleButton("ic_t_paste", tr("Paste")) {
            val text = picked.filter { !it.isImage }.joinToString("\n") { it.text }
            endSelect(); onClipSelected?.invoke(text)
        }.apply { tag = "clip_paste_selected" })
        if (picked.isNotEmpty()) {
            header.addView(ui.circleButton("ic_pin", tr("Pin")) {
                val pin = picked.any { !it.isPinned }
                picked.forEach { helper?.pinClip(it.id, pin) }; endSelect()
            }.apply { tag = "clip_pin_selected" })
            header.addView(ui.circleButton("ic_trash", tr("Delete")) { picked.forEach { helper?.deleteClip(it.id) }; endSelect() }
                .apply { tag = "clip_delete_selected" })
        }
        header.addView(ui.circleButton("ic_xmark", tr("Cancel")) { endSelect() })
    }

    fun beginSelect(clip: ClipboardEntry) { selected = linkedSetOf(clip.id); refreshClips() }
    private fun endSelect() { selected = null; refreshClips() }
    private fun toggle(clip: ClipboardEntry): Boolean {
        val ids = selected ?: return false
        if (!ids.remove(clip.id)) ids += clip.id
        if (ids.isEmpty()) selected = null
        refreshClips()
        return true
    }

    /** Tests: the clips picked with Select, or null when not selecting. */
    fun selectedForTest(): List<Long>? = selected?.toList()

    /** Opened anew: never in the middle of selecting. */
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE && selected != null) { selected = null; refreshClips() }
    }

    /** Swipe a clip to the left to delete it, like Mail. Pinned clips stay: they are kept on purpose. */
    private inner class SwipeAway : androidx.recyclerview.widget.ItemTouchHelper.SimpleCallback(0, androidx.recyclerview.widget.ItemTouchHelper.LEFT) {
        private val red = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF3B30.toInt() }
        private val bin by lazy { ui.icon("ic_trash")?.mutate()?.apply { setTint(Color.WHITE) } }
        override fun getSwipeDirs(rv: androidx.recyclerview.widget.RecyclerView, h: androidx.recyclerview.widget.RecyclerView.ViewHolder): Int {
            val clip = (items.getOrNull(h.bindingAdapterPosition) as? Item.Clip)?.clip
            return if (clip == null || clip.isPinned || selected != null) 0 else super.getSwipeDirs(rv, h)
        }
        override fun onMove(rv: androidx.recyclerview.widget.RecyclerView, a: androidx.recyclerview.widget.RecyclerView.ViewHolder, b: androidx.recyclerview.widget.RecyclerView.ViewHolder) = false
        override fun getSwipeThreshold(h: androidx.recyclerview.widget.RecyclerView.ViewHolder) = 0.4f
        override fun onSwiped(h: androidx.recyclerview.widget.RecyclerView.ViewHolder, direction: Int) = swipedAway(h.bindingAdapterPosition)
        override fun onChildDraw(c: android.graphics.Canvas, rv: androidx.recyclerview.widget.RecyclerView, h: androidx.recyclerview.widget.RecyclerView.ViewHolder,
                                 dX: Float, dY: Float, state: Int, active: Boolean) {
            val v = h.itemView
            if (dX < 0f) {
                val r = ui.dp(18f).toFloat(); val gap = ui.dp(6f)
                val left = v.right + dX + gap; val right = v.right.toFloat()
                if (right > left) {
                    c.drawRoundRect(left, v.top.toFloat(), right, v.bottom.toFloat(), r, r, red)
                    val s = ui.dp(20f)
                    if (right - left > s * 2) bin?.let {
                        val cx = ((left + right) / 2).toInt(); val cy = (v.top + v.bottom) / 2
                        it.setBounds(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2); it.draw(c)
                    }
                }
            }
            super.onChildDraw(c, rv, h, dX, dY, state, active)
        }
    }

    /** The row at [position] was swiped off the list. */
    fun swipedAway(position: Int) {
        (items.getOrNull(position) as? Item.Clip)?.let { helper?.deleteClip(it.clip.id) }
        refreshClips()
    }

    /** A check mark in place of the icon while selecting. */
    private fun check(on: Boolean) = ImageView(context).apply {
        if (on) { setImageDrawable(ui.icon("ic_set_check")); setColorFilter(Color.WHITE) }
        val p = ui.dp(7f); setPadding(p, p, p, p)
        background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            if (on) setColor(theme.accentBlue) else { setColor(Color.TRANSPARENT); setStroke(ui.dp(1.5f), theme.textSecondary) }
        }
        val m = ui.dp(4f)
        layoutParams = LayoutParams(ui.dp(26f), ui.dp(26f)).apply { setMargins(m, m, m, m) }
    }

    private fun confirmClear() {
        val loc = IntArray(2); header.getLocationInWindow(loc)
        val mine = IntArray(2); getLocationInWindow(mine)
        IOSContextMenu(context, theme)
            .item("Clear Unpinned Clips") { helper?.clearHistory(); refreshClips() }
            .item("Cancel") {}
            .show(this, (width - ui.dp(230f)).toFloat(), (loc[1] - mine[1] + header.height + ui.dp(140f)).toFloat(), widthDp = 220)
    }

    fun refreshClips() {
        val all = helper?.getRecentClips().orEmpty()
        buildHeader(all.any { !it.isPinned })
        items.clear()
        empty.removeAllViews()
        buildFilters(all)
        val filter = currentFilter()
        val q = query.trim().lowercase()
        val clips = all.filter { matches(it, filter) && (q.isEmpty() || it.text.lowercase().contains(q) || it.label?.lowercase()?.contains(q) == true) }
        if (all.isNotEmpty() && clips.isEmpty()) {
            adapter.notifyDataSetChanged()
            scroll.visibility = View.GONE
            empty.visibility = View.VISIBLE
            empty.addView(ui.text(tr("No Clips Here"), 17f, bold = true).apply { gravity = Gravity.CENTER },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            return
        }
        if (clips.isEmpty()) {
            adapter.notifyDataSetChanged()
            scroll.visibility = View.GONE
            empty.visibility = View.VISIBLE
            empty.addView(ClipboardEmptyArt(context, theme), LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = ui.dp(6f)
            })
            empty.addView(ui.text(if (historyEnabled) tr("Nothing Copied Yet") else tr("Clipboard History Is Off"), 19f, bold = true).apply {
                gravity = Gravity.CENTER; letterSpacing = -0.01f
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            empty.addView(ui.text(
                if (historyEnabled) tr("Copy text in any app and it’s here, ready to paste.") else tr("Turn it on in Keyboard Settings › Clipboard."),
                14f, theme.textSecondary
            ).apply { gravity = Gravity.CENTER; setPadding(ui.dp(36f), ui.dp(5f), ui.dp(36f), 0) },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            if (historyEnabled) {
                val tips = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
                tips.addView(tip("ic_pin", tr("Hold to pin"), ClipKind.CODE.tint))
                tips.addView(tip("ic_link", tr("Links & codes"), ClipKind.LINK.tint).apply {
                    (layoutParams as LayoutParams).marginStart = ui.dp(8f)
                })
                empty.addView(tips, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(16f) })
            }
            return
        }
        scroll.visibility = View.VISIBLE
        empty.visibility = View.GONE
        val pinned = clips.filter { it.isPinned }
        val recent = clips.filter { !it.isPinned }
        if (pinned.isNotEmpty()) section("Pinned", pinned)
        if (recent.isNotEmpty()) section("Recent", recent)
        adapter.notifyDataSetChanged()
    }

    // ---------------------------------------------------------------- filters

    private val filters = listOf("all" to tr("All"), "pinned" to tr("Pinned"), "links" to tr("Links"), "emails" to tr("Emails"),
        "codes" to tr("Codes"), "numbers" to tr("Numbers"), "photos" to tr("Photos"))

    private fun currentFilter() = prefs.clipboardFilter.takeIf { f -> filters.any { it.first == f } } ?: "all"

    private fun matches(c: ClipboardEntry, filter: String): Boolean = when (filter) {
        "pinned" -> c.isPinned
        "photos" -> c.isImage
        "links" -> !c.isImage && ClipKind.of(c.text) == ClipKind.LINK
        "emails" -> !c.isImage && ClipKind.of(c.text) == ClipKind.EMAIL
        "codes" -> !c.isImage && ClipKind.of(c.text) == ClipKind.CODE
        "numbers" -> !c.isImage && ClipKind.of(c.text).let { it == ClipKind.NUMBER || it == ClipKind.PHONE }
        else -> true
    }

    /** All, Pinned, Links, Emails, Codes, Numbers, Photos: a row of chips that scrolls sideways. */
    private fun buildFilters(all: List<ClipboardEntry>) {
        filterRow.removeAllViews()
        // Only once there is something to sort through.
        filterScroll.visibility = if (all.size >= 2) View.VISIBLE else View.GONE
        if (all.size < 2) return
        val current = currentFilter()
        for ((id, label) in filters) {
            val on = id == current
            filterRow.addView(ui.text(label, 13.5f, if (on) theme.textPrimary else theme.textSecondary, bold = on).apply {
                setPadding(ui.dp(12f), ui.dp(5f), ui.dp(12f), ui.dp(5f))
                background = ui.rounded(if (on) ui.cardColor() else Color.TRANSPARENT, 14f, if (on) ui.hairline() else null)
                setOnClickListener { prefs.clipboardFilter = id; refreshClips() }
            }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = ui.dp(4f) })
        }
    }

    /** Tests: the filter chips shown (empty when hidden). */
    fun filtersForTest(): List<String> = if (filterScroll.visibility == View.VISIBLE) filters.map { it.first } else emptyList()
    /** Tests: the rows on the page now (photos as "photo:<path>"). */
    fun shownClipsForTest(): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            (v.tag as? ClipboardEntry)?.let { out += if (it.isImage) "photo:${it.imagePath}" else it.text }
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        // Every row in the list, built or not (the RecyclerView only builds the ones on screen).
        if (scroll.visibility != View.VISIBLE) return out
        return items.filterIsInstance<Item.Clip>().map { if (it.clip.isImage) "photo:${it.clip.imagePath}" else it.clip.text }
    }

    /** Small glass capsule with an icon: a hint on the empty page. */
    private fun tip(icon: String, label: String, tint: Int) = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ui.dp(10f), ui.dp(6f), ui.dp(12f), ui.dp(6f))
        background = ui.rounded(ui.cardColor(), 14f, ui.hairline())
        addView(ImageView(context).apply {
            setImageDrawable(ui.icon(icon)); setColorFilter(tint)
            layoutParams = LayoutParams(ui.dp(14f), ui.dp(14f)).apply { marginEnd = ui.dp(6f) }
        })
        addView(ui.text(label, 13f, theme.textPrimary))
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    }

    /** iOS-Settings-style icon tile: a vertical gradient square with a white glyph. */
    private fun tile(kind: ClipKind, sizeDp: Float = 34f) = ImageView(context).apply {
        setImageDrawable(ui.icon(kind.icon)); setColorFilter(Color.WHITE)
        val p = ui.dp(sizeDp * 0.24f); setPadding(p, p, p, p)
        background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(kind.tint2, kind.tint)
        ).apply { cornerRadius = ui.dp(sizeDp * 0.27f).toFloat() }
        elevation = ui.dp(1f).toFloat()
        layoutParams = LayoutParams(ui.dp(sizeDp), ui.dp(sizeDp))
    }

    private fun section(title: String, clips: List<ClipboardEntry>) {
        items += Item.Caption(title)
        clips.forEachIndexed { i, c -> items += Item.Clip(c, i == 0, i == clips.lastIndex) }
    }

    /**
     * One row of an inset-grouped card: rounded at the top of the group, at the bottom, or both,
     * with the hairline edge on the outside only (the edges between rows are pushed out of view).
     */
    private fun cardPiece(first: Boolean, last: Boolean): android.graphics.drawable.Drawable {
        val r = ui.dp(18f).toFloat()
        val bg = android.graphics.drawable.GradientDrawable().apply {
            setColor(ui.cardColor())
            cornerRadii = floatArrayOf(if (first) r else 0f, if (first) r else 0f, if (first) r else 0f, if (first) r else 0f,
                if (last) r else 0f, if (last) r else 0f, if (last) r else 0f, if (last) r else 0f)
            setStroke(maxOf(1, ui.dp(0.7f)), ui.hairline())
        }
        val hide = ui.dp(2f)
        return android.graphics.drawable.LayerDrawable(arrayOf(bg)).apply {
            setLayerInset(0, 0, if (first) 0 else -hide, 0, if (last) 0 else -hide)
        }
    }

    private inner class ClipAdapter : androidx.recyclerview.widget.RecyclerView.Adapter<ClipAdapter.Holder>() {
        inner class Holder(val box: FrameLayout) : androidx.recyclerview.widget.RecyclerView.ViewHolder(box)
        override fun getItemCount() = items.size
        override fun getItemViewType(position: Int) = if (items[position] is Item.Caption) 0 else 1
        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int) = Holder(FrameLayout(context).apply {
            layoutParams = androidx.recyclerview.widget.RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        })
        override fun onBindViewHolder(h: Holder, position: Int) {
            h.box.removeAllViews()
            val lp = h.box.layoutParams as androidx.recyclerview.widget.RecyclerView.LayoutParams
            when (val it = items[position]) {
                is Item.Caption -> {
                    lp.setMargins(0, 0, 0, 0); h.box.background = null; h.box.clipToOutline = false
                    h.box.addView(ui.caption(it.title))
                }
                is Item.Clip -> {
                    lp.setMargins(ui.dp(12f), 0, ui.dp(12f), if (it.last) ui.dp(4f) else 0)
                    h.box.background = cardPiece(it.first, it.last)
                    val r = ui.dp(18f).toFloat(); val first = it.first; val last = it.last
                    h.box.outlineProvider = object : android.view.ViewOutlineProvider() {
                        override fun getOutline(v: View, o: android.graphics.Outline) {
                            val w = v.width; val ht = v.height; val e = r.toInt()
                            when {
                                first && last -> o.setRoundRect(0, 0, w, ht, r)
                                first -> o.setRoundRect(0, 0, w, ht + e, r)
                                last -> o.setRoundRect(0, -e, w, ht, r)
                                else -> o.setRect(0, 0, w, ht)
                            }
                        }
                    }
                    h.box.clipToOutline = true
                    val col = LinearLayout(context).apply { orientation = VERTICAL }
                    col.addView(row(it.clip))
                    if (!it.last) col.addView(ui.separator(64f))
                    h.box.addView(col, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
                }
            }
            h.box.layoutParams = lp
        }
    }

    /** A photo clip: a 44 dp thumbnail, its name (or "Photo") and size · type · time. */
    private fun imageRow(clip: ClipboardEntry): View = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ui.dp(14f), ui.dp(8f), ui.dp(14f), ui.dp(8f))
        minimumHeight = ui.dp(60f)
        background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(ui.pressColor()), null,
            android.graphics.drawable.ColorDrawable(Color.WHITE)
        )
        val thumb = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = ui.rounded(ui.hairline(), 8f)
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, ui.dp(8f).toFloat())
            }
        }
        selected?.let { addView(check(clip.id in it)) }
        addView(thumb, LayoutParams(ui.dp(44f), ui.dp(44f)))
        loadThumb(clip.imagePath, thumb)
        val texts = LinearLayout(context).apply { orientation = VERTICAL; setPadding(ui.dp(12f), 0, ui.dp(8f), 0) }
        texts.addView(ui.text(clip.label ?: tr("Photo"), 15.5f, bold = clip.label != null).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        val type = clip.mime?.substringAfter('/')?.uppercase()?.replace("JPEG", "JPG") ?: "PNG"
        texts.addView(ui.text("${clip.width} × ${clip.height} · $type · ${tr(ago(clip.timestamp))}", 12.5f, theme.textSecondary).apply {
            setPadding(0, ui.dp(3f), 0, 0)
        })
        addView(texts, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        if (clip.isPinned) addView(ImageView(context).apply {
            setImageDrawable(ui.icon("ic_pin")); setColorFilter(theme.accentBlue)
            layoutParams = LayoutParams(ui.dp(15f), ui.dp(15f))
        })
        tag = clip
        isClickable = true
        setOnClickListener { if (!toggle(clip)) onImageSelected?.invoke(clip) }
        setOnLongClickListener { if (!toggle(clip)) showClipMenu(it, clip); true }
    }

    /** Thumbnails are decoded off the main thread, at about 132 px, and kept in a small cache. */
    private fun loadThumb(path: String?, into: ImageView) {
        path ?: return
        thumbs.get(path)?.let { into.setImageBitmap(it); return }
        into.tag = path
        thumbWorker.execute {
            val bmp = try {
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(path, o)
                var sample = 1
                while (o.outWidth / (sample * 2) >= 132 && o.outHeight / (sample * 2) >= 132) sample *= 2
                android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
            } catch (_: Throwable) { null } ?: return@execute
            post {
                thumbs.put(path, bmp)
                if (into.tag == path) into.setImageBitmap(bmp)
            }
        }
    }

    private val thumbWorker by lazy { java.util.concurrent.Executors.newSingleThreadExecutor() }

    private fun row(clip: ClipboardEntry): View {
        if (clip.isImage) return imageRow(clip)
        val kind = ClipKind.of(clip.text)
        return LinearLayout(context).apply {
            tag = clip
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(14f), ui.dp(10f), ui.dp(14f), ui.dp(10f))
            minimumHeight = ui.dp(58f)
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(ui.pressColor()), null,
                android.graphics.drawable.ColorDrawable(Color.WHITE)
            )
            addView(selected?.let { check(clip.id in it) } ?: tile(kind))
            val texts = LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(ui.dp(14f), 0, ui.dp(8f), 0)
            }
            // Only the start is shown (two lines), so a huge copy doesn't slow the list down.
            val oneLine = clip.text.take(600).trim().replace(Regex("\\s+"), " ")
            clip.label?.let { name ->
                texts.addView(ui.text(name, 15.5f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            }
            if (kind == ClipKind.LINK) {
                val (host, path) = ClipKind.splitLink(oneLine)
                texts.addView(ui.text(host, 15.5f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                if (path.isNotEmpty()) texts.addView(ui.text(path, 13.5f, theme.textSecondary).apply {
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE; setPadding(0, ui.dp(1f), 0, 0)
                })
            } else {
                texts.addView(ui.text(oneLine, 15.5f).apply {
                    maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                    setLineSpacing(0f, 1.1f)
                    if (kind == ClipKind.CODE) { letterSpacing = 0.12f; typeface = android.graphics.Typeface.create(typeface, android.graphics.Typeface.BOLD) }
                })
            }
            texts.addView(ui.text("${tr(kind.label)} · ${tr(ago(clip.timestamp))}", 12.5f, theme.textSecondary).apply {
                setPadding(0, ui.dp(4f), 0, 0)
            })
            addView(texts, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            if (clip.isPinned) addView(ImageView(context).apply {
                setImageDrawable(ui.icon("ic_pin")); setColorFilter(theme.accentBlue)
                layoutParams = LayoutParams(ui.dp(15f), ui.dp(15f))
            })
            isClickable = true
            setOnClickListener { if (!toggle(clip)) onClipSelected?.invoke(ClipKind.linkIn(clip.text)?.takeIf { linkOnly() } ?: clip.text) }
            setOnLongClickListener { if (!toggle(clip)) showClipMenu(it, clip); true }
        }
    }

    private fun ago(ts: Long): String {
        val now = System.currentTimeMillis()
        return if (now - ts < 60_000L) tr("Just now")
        else DateUtils.getRelativeTimeSpanString(ts, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
    }

    private fun showClipMenu(anchor: View, clip: ClipboardEntry) {
        val h = helper ?: return
        val loc = IntArray(2); anchor.getLocationInWindow(loc)
        val mine = IntArray(2); getLocationInWindow(mine)
        val menu = IOSContextMenu(context, theme)
            .item(if (clip.isPinned) tr("Unpin") else tr("Pin")) { h.pinClip(clip.id, !clip.isPinned); refreshClips() }
        if (clip.isPinned) menu.item("Move to Top") { h.moveToTop(clip.id); refreshClips() }
        if (clip.isImage) menu.item("Copy") { onImageCopy?.invoke(clip) }
        else menu.item("Copy") { h.copyToClipboard(clip.text) }
        if (!clip.isImage) ClipKind.linkIn(clip.text)?.let { link -> menu.item("Paste Link") { onClipSelected?.invoke(link) } }
        menu.item("Select") { beginSelect(clip) }
        menu.item("Rename") { beginInput("rename", clip); onInputRequested?.invoke() }
        menu.item("Delete") { h.deleteClip(clip.id); refreshClips() }
            .show(this, (loc[0] - mine[0]).toFloat() + ui.dp(12f), (loc[1] - mine[1]).toFloat() + anchor.height / 2f, widthDp = 190)
    }
}
