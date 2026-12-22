package org.iosclone.keyboard.view

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import org.iosclone.keyboard.gif.GifError
import org.iosclone.keyboard.gif.GifItem
import org.iosclone.keyboard.gif.GifProvider
import org.iosclone.keyboard.i18n.tr
import org.iosclone.keyboard.theme.ThemeColors
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * The GIF page, in place of the keys: a search field (typing happens on the letter keys,
 * like emoji search), a two-column grid of trending or found GIFs, and ABC · credit · delete.
 * Previews are kept in memory only.
 */
class GifPanelView(context: Context) : LinearLayout(context) {
    var onGifSelected: ((GifItem) -> Unit)? = null
    var onBackToAlphaClicked: (() -> Unit)? = null
    var onBackspaceClicked: (() -> Unit)? = null
    var onSearchRequested: (() -> Unit)? = null
    var onSearchClosed: (() -> Unit)? = null

    /** Set by the keyboard each time the page opens; null shows the "add a key" text. */
    var provider: GifProvider? = null
        set(value) { field = value; updateSearchField(); updateCredit() }

    private val d = resources.displayMetrics.density
    private val main = Handler(Looper.getMainLooper())
    private val searchPill: LinearLayout
    private val searchText: TextView
    private val searchClose: TextView
    private val recycler: RecyclerView
    private val statusText: TextView
    private val spinner: ProgressBar
    private val credit: TextView
    private val creditLogo: ImageView
    private var dark = false
    private val abc: TextView
    private val backspace: ImageView
    private val bottomRow: LinearLayout
    private val adapter = GifAdapter()
    private val gridManager = StaggeredGridLayoutManager(2, StaggeredGridLayoutManager.VERTICAL)
    private val rowManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
    private var theme: ThemeColors = ThemeColors.Light

    var isSearching = false
        private set
    var query = ""
        private set
    private var shownQuery = ""
    private var page = 0
    private var loading = false
    private var endReached = false
    /** Bumped for each new list, so late answers for an old one are dropped. */
    private var generation = 0
    /** Calls made to the service (tests check the debounce with it). */
    var callsForTest = 0
        private set

    private val runSearch = Runnable { load(reset = true) }

    init {
        orientation = VERTICAL
        val searchRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (4 * d).toInt())
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, (46 * d).toInt())
        }
        searchPill = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener { if (!isSearching && provider != null) onSearchRequested?.invoke() }
        }
        searchText = TextView(context).apply {
            textSize = 16f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.START
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        searchPill.addView(searchText)
        searchRow.addView(searchPill)
        searchClose = TextView(context).apply {
            text = tr("Cancel")
            textSize = 16f
            setPadding((10 * d).toInt(), 0, (4 * d).toInt(), 0)
            visibility = View.GONE
            setOnClickListener { onSearchClosed?.invoke() }
        }
        searchRow.addView(searchClose)
        addView(searchRow)

        val gridBox = FrameLayout(context).apply { layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f) }
        recycler = RecyclerView(context).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            layoutManager = gridManager
            itemAnimator = null
            overScrollMode = View.OVER_SCROLL_NEVER
            setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0)
            clipToPadding = false
            adapter = this@GifPanelView.adapter
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    if (loading || endReached || this@GifPanelView.adapter.itemCount == 0) return
                    val last = when (val lm = rv.layoutManager) {
                        is StaggeredGridLayoutManager -> lm.findLastVisibleItemPositions(null).maxOrNull() ?: 0
                        is LinearLayoutManager -> lm.findLastVisibleItemPosition()
                        else -> 0
                    }
                    if (last >= this@GifPanelView.adapter.itemCount - 6) load(reset = false)
                }
            })
        }
        gridBox.addView(recycler)
        statusText = TextView(context).apply {
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding((24 * d).toInt(), 0, (24 * d).toInt(), 0)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        gridBox.addView(statusText)
        spinner = ProgressBar(context).apply {
            isIndeterminate = true
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams((28 * d).toInt(), (28 * d).toInt(), Gravity.CENTER)
        }
        gridBox.addView(spinner)
        addView(gridBox)

        bottomRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, (40 * d).toInt())
        }
        abc = TextView(context).apply {
            text = tr("ABC")
            textSize = 15f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
            setOnClickListener { onBackToAlphaClicked?.invoke() }
        }
        bottomRow.addView(abc)
        credit = TextView(context).apply {
            text = "Powered by GIPHY"
            textSize = 11f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        }
        bottomRow.addView(credit)
        // GIPHY's official "Powered by GIPHY" mark, 12 dp tall, centred.
        creditLogo = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            contentDescription = "Powered by GIPHY"
            layoutParams = LayoutParams(0, (12 * d).toInt(), 1f)
            visibility = View.GONE
        }
        bottomRow.addView(creditLogo)
        backspace = ImageView(context).apply {
            layoutParams = LayoutParams((40 * d).toInt(), (30 * d).toInt())
            val p = (4 * d).toInt()
            setPadding(p, p, p, p)
            scaleType = ImageView.ScaleType.FIT_CENTER
            val id = context.resources.getIdentifier("ic_backspace", "drawable", context.packageName)
            if (id != 0) setImageResource(id)
            contentDescription = tr("Delete")
            setOnClickListener { onBackspaceClicked?.invoke() }
        }
        bottomRow.addView(backspace)
        addView(bottomRow)
        applyTheme(theme)
    }

    // ---------------------------------------------------------------- opening and search

    /** Opens on trending (or the last search), loading it if needed. */
    fun open() {
        updateSearchField()
        if (provider == null) {
            adapter.set(emptyList())
            showStatus(tr("Add your own free GIF key in Settings › Emoji & GIFs."))
            return
        }
        if (adapter.itemCount == 0 && !loading) load(reset = true)
    }

    fun beginSearch() {
        isSearching = true
        query = ""
        recycler.layoutManager = rowManager
        bottomRow.visibility = View.GONE
        searchClose.visibility = View.VISIBLE
        updateSearchField()
    }

    /** Back to the grid; with [keep] the typed words stay searched, else trending comes back. */
    fun endSearch(keep: Boolean) {
        isSearching = false
        if (!keep) query = ""
        main.removeCallbacks(runSearch)
        recycler.layoutManager = gridManager
        bottomRow.visibility = View.VISIBLE
        searchClose.visibility = View.GONE
        updateSearchField()
        if (query.trim() != shownQuery) load(reset = true)
    }

    fun appendSearch(text: String) = setQuery(query + text)
    fun deleteSearchChar() { if (query.isNotEmpty()) setQuery(query.dropLast(1)) }

    private fun setQuery(q: String) {
        query = q
        updateSearchField()
        // One call per word, not per letter: free keys allow 100 calls an hour.
        main.removeCallbacks(runSearch)
        main.postDelayed(runSearch, DEBOUNCE_MS)
    }

    /** GIPHY: its official mark. KLIPY: "Powered by KLIPY". */
    private fun updateCredit() {
        if (provider?.id == "klipy") {
            credit.text = "Powered by KLIPY"; credit.visibility = View.VISIBLE; creditLogo.visibility = View.GONE
        } else {
            creditLogo.setImageResource(if (dark) org.iosclone.keyboard.R.drawable.giphy_powered_dark else org.iosclone.keyboard.R.drawable.giphy_powered_light)
            credit.visibility = View.GONE; creditLogo.visibility = View.VISIBLE
        }
    }

    /** Tests: the credit shown under the grid. */
    fun creditForTest(): String = if (creditLogo.visibility == View.VISIBLE) creditLogo.contentDescription.toString() else credit.text.toString()

    private fun updateSearchField() {
        // KLIPY requires its placeholder to read "Search KLIPY".
        val hint = provider?.let { tr(it.searchHint) } ?: tr("Search GIFs")
        if (isSearching && query.isNotEmpty()) {
            searchText.text = "$query|"
            searchText.setTextColor(theme.textPrimary)
        } else {
            searchText.text = if (isSearching) "|" else query.ifEmpty { hint }
            searchText.setTextColor(if (isSearching) theme.accentBlue else if (query.isEmpty()) theme.textSecondary else theme.textPrimary)
        }
    }

    // ---------------------------------------------------------------- loading

    private fun load(reset: Boolean) {
        val p = provider ?: return
        if (reset) {
            generation++; page = 0; endReached = false; loading = false
            adapter.set(emptyList())
        }
        if (loading) return
        loading = true
        val gen = generation
        val q = query.trim()
        val pageNo = page
        if (adapter.itemCount == 0) { statusText.visibility = View.GONE; spinner.visibility = View.VISIBLE }
        callsForTest++
        io.execute {
            val result = try {
                Result.success(if (q.isEmpty()) p.trending(pageNo) else p.search(q, pageNo))
            } catch (e: Exception) { Result.failure(e) }
            main.post {
                if (gen != generation) return@post
                loading = false
                spinner.visibility = View.GONE
                shownQuery = q
                result.onSuccess { items ->
                    page++
                    // Nothing new (end of the list): stop asking for more.
                    if (adapter.add(items) == 0) endReached = true
                    if (adapter.itemCount == 0) showStatus(tr("No GIFs found")) else statusText.visibility = View.GONE
                }.onFailure { e ->
                    endReached = true
                    if (adapter.itemCount == 0) showStatus(errorText(e))
                }
            }
        }
    }

    private fun showStatus(text: String) {
        spinner.visibility = View.GONE
        statusText.text = text
        statusText.visibility = View.VISIBLE
    }

    fun statusForTest(): String? = statusText.text?.toString()?.takeIf { statusText.visibility == View.VISIBLE }
    fun itemsForTest(): List<GifItem> = adapter.items.toList()
    fun searchTextForTest(): String = searchText.text.toString()

    // ---------------------------------------------------------------- look

    fun applyTheme(t: ThemeColors) {
        theme = t
        searchPill.background = GradientDrawable().apply {
            setColor(if (t.isDark) 0x29FFFFFF else 0x14000000)
            cornerRadius = 19f * d
        }
        searchClose.setTextColor(t.accentBlue)
        statusText.setTextColor(t.textSecondary)
        credit.setTextColor(t.textSecondary)
        dark = t.isDark
        updateCredit()
        abc.setTextColor(t.textPrimary)
        backspace.setColorFilter(t.textPrimary)
        adapter.placeholder = if (t.isDark) 0x22FFFFFF else 0x12000000
        updateSearchField()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        main.removeCallbacks(runSearch)
    }

    // ---------------------------------------------------------------- grid

    private inner class GifAdapter : RecyclerView.Adapter<GifAdapter.Holder>() {
        val items = ArrayList<GifItem>()
        var placeholder = 0x12000000

        fun set(list: List<GifItem>) { items.clear(); items.addAll(list); notifyDataSetChanged() }
        fun add(list: List<GifItem>): Int {
            val seen = items.mapTo(HashSet()) { it.id }
            val fresh = list.filter { seen.add(it.id) }
            val start = items.size
            items.addAll(fresh)
            if (fresh.isNotEmpty()) notifyItemRangeInserted(start, fresh.size)
            return fresh.size
        }

        inner class Holder(val image: ImageView) : RecyclerView.ViewHolder(image) { var url: String? = null }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val iv = ImageView(parent.context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) =
                        outline.setRoundRect(0, 0, view.width, view.height, 8 * d)
                }
            }
            return Holder(iv)
        }

        override fun onBindViewHolder(h: Holder, position: Int) {
            val item = items[position]
            val m = (2 * d).toInt()
            val rowH = if (isSearching) (recycler.height - 2 * m).coerceAtLeast((60 * d).toInt()) else 0
            val colW = ((recycler.width - recycler.paddingLeft - recycler.paddingRight) / 2 - 2 * m).coerceAtLeast((60 * d).toInt())
            val ratio = item.previewH.toFloat() / item.previewW.coerceAtLeast(1)
            val lp = if (isSearching) RecyclerView.LayoutParams((rowH / ratio.coerceAtLeast(0.3f)).toInt(), rowH)
                else StaggeredGridLayoutManager.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (colW * ratio).toInt().coerceIn((50 * d).toInt(), (260 * d).toInt()))
            lp.setMargins(m, m, m, m)
            h.image.layoutParams = lp
            h.image.contentDescription = item.title.ifBlank { tr("GIF") }
            h.image.setOnClickListener { onGifSelected?.invoke(item) }
            h.url = item.previewUrl
            h.image.setImageDrawable(null)
            h.image.setBackgroundColor(placeholder)
            previews.get(item.previewUrl)?.let { bytes -> show(h, item.previewUrl, bytes); return }
            io.execute {
                val bytes = download(item.previewUrl) ?: return@execute
                previews.put(item.previewUrl, bytes)
                main.post { if (h.url == item.previewUrl) show(h, item.previewUrl, bytes) }
            }
        }

        private fun show(h: Holder, url: String, bytes: ByteArray) {
            io.execute {
                val drawable = decode(bytes)
                main.post {
                    if (h.url != url || drawable == null) return@post
                    h.image.background = null
                    h.image.setImageDrawable(drawable)
                    if (h.image.isAttachedToWindow) (drawable as? Animatable)?.start()
                }
            }
        }

        override fun onViewAttachedToWindow(h: Holder) { (h.image.drawable as? Animatable)?.start() }
        override fun onViewDetachedFromWindow(h: Holder) { (h.image.drawable as? Animatable)?.stop() }
        override fun getItemCount() = items.size
    }

    companion object {
        const val DEBOUNCE_MS = 350L
        private val io = Executors.newFixedThreadPool(3)
        /** Previews in memory only (8 MB), never on disk. */
        private val previews = object : LruCache<String, ByteArray>(8 * 1024 * 1024) {
            override fun sizeOf(key: String, value: ByteArray) = value.size
        }

        fun errorText(e: Throwable): String = when (e) {
            is GifError.BadKey -> tr("Your GIF key isn’t working. Check it in Settings › Emoji & GIFs.")
            is GifError.RateLimited -> tr("You’ve used this hour’s free searches. Try again later.")
            is GifError.Offline -> tr("No internet connection.")
            else -> tr("GIFs couldn’t load. Try again later.")
        }

        fun download(url: String, maxBytes: Int = 8 * 1024 * 1024): ByteArray? = try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000; conn.readTimeout = 15000
            try {
                if (conn.responseCode !in 200..299) null
                else conn.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > maxBytes) return@use null
                    }
                    out.toByteArray()
                }
            } finally { conn.disconnect() }
        } catch (_: Exception) { null }

        /** Animated on Android 9+, the first frame on Android 8. */
        private fun decode(bytes: ByteArray): Drawable? = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes)))
            } else {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { android.graphics.drawable.BitmapDrawable(null, it) }
            }
        } catch (_: Throwable) {
            try { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { android.graphics.drawable.BitmapDrawable(null, it) } } catch (_: Throwable) { null }
        }
    }
}
