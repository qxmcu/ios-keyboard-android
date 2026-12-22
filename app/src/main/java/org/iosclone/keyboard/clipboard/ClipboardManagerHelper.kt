package org.iosclone.keyboard.clipboard

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import android.util.Log

class ClipboardManagerHelper(private val context: Context) {

    private val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    private val db = ClipboardDatabase(context)

    /**
     * A fresh copy the bar can offer. [text] is null for a private clip (copied in a password
     * field, marked sensitive, or first seen while the field was private): the editor pastes
     * it itself, so the keyboard never reads it and it never reaches the history.
     */
    data class Offer(val copiedAt: Long, val kind: Int, val text: String?, val seenAt: Long) {
        /** Milliseconds this offer has left (0 = expired). */
        fun remaining(): Long {
            val age = SystemClock.elapsedRealtime() - seenAt
            return if (age in 0 until OFFER_FOR_MS) OFFER_FOR_MS - age else 0L
        }
    }

    /** Called (on the listener's thread) after the clipboard changed. */
    var onClipChanged: (() -> Unit)? = null

    /** When false, copies are not saved to the history (quick paste still works). */
    var historyEnabled: () -> Boolean = { true }
    /** Copied photos are kept only while this is true (history on, not incognito). */
    var imagesAllowed: () -> Boolean = { historyEnabled() }
    /** A copied photo was saved (called on the main thread). */
    var onImageSaved: (() -> Unit)? = null
    private val imageWorker by lazy { java.util.concurrent.Executors.newSingleThreadExecutor() }
    private val mainHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    /** When the last change was seen, for clips without a timestamp (wall clock, and since boot). */
    private var fallbackTime = 0L
    private var fallbackElapsed = 0L
    /** The copy time of the clip last looked at, moved to the since-boot clock (done once per clip). */
    private var convertedStamp = 0L
    private var convertedElapsed = 0L
    private var lastOffered = 0L
    private var privateStamp = 0L

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        fallbackTime = System.currentTimeMillis()
        fallbackElapsed = SystemClock.elapsedRealtime()
        checkCurrentClip()
        onClipChanged?.invoke()
    }

    /** Listens for the whole life of the keyboard, so copies made while it is hidden reach the history. */
    fun startListening() {
        clipboard?.addPrimaryClipChangedListener(clipListener)
        checkCurrentClip()
    }

    fun stopListening() {
        clipboard?.removePrimaryClipChangedListener(clipListener)
    }

    fun getRecentClips(): List<ClipboardEntry> {
        return db.getAllClips()
    }

    fun renameClip(id: Long, label: String?) = db.setLabel(id, label)
    fun moveToTop(id: Long) = db.moveToTop(id)
    fun removeOrphanFiles() = imageWorker.execute { db.removeOrphanFiles() }

    fun pinClip(id: Long, isPinned: Boolean) {
        db.setPinned(id, isPinned)
    }

    fun deleteClip(id: Long) {
        db.deleteClip(id)
    }

    fun clearHistory() {
        db.clearAll()
    }

    fun copyToClipboard(text: String) {
        val clip = android.content.ClipData.newPlainText("Copied Text", text)
        clipboard?.setPrimaryClip(clip)
    }

    private fun isText(desc: ClipDescription?) =
        desc?.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) == true ||
            desc?.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML) == true

    private fun ClipDescription.sensitive() = android.os.Build.VERSION.SDK_INT >= 24 &&
        extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true

    /** Saves a new copy to the history (never a sensitive one). */
    private fun checkCurrentClip() {
        try {
            val clipData = clipboard?.primaryClip ?: return
            if (clipData.itemCount == 0) return
            val description = clipboard.primaryClipDescription
            val uri = clipData.getItemAt(0)?.uri
            if (uri != null && description?.hasMimeType("image/*") == true) {
                if (description.sensitive() || !imagesAllowed()) return
                val mime = (0 until description.mimeTypeCount).map { description.getMimeType(it) }.firstOrNull { it.startsWith("image/") }
                // Copied off the main thread: some photos are large.
                imageWorker.execute { if (saveImage(uri, mime)) mainHandler.post { onImageSaved?.invoke() } }
                return
            }
            if (!isText(description) || description?.sensitive() == true) return
            val text = clipData.getItemAt(0)?.text?.toString()?.trim() ?: return
            // Long copies too (keys, articles, code): up to 100k characters, well under
            // the 2 MB a database row can return.
            if (text.isNotEmpty() && text.length <= MAX_CLIP_CHARS && historyEnabled()) db.addClip(text)
        } catch (e: Exception) {
            Log.e("ClipboardManagerHelper", "Error checking primary clip", e)
        }
    }

    /**
     * Keeps a copy of the photo at [uri] in filesDir/clips (named by its SHA-256, so the same
     * photo is kept once) and adds it to the history. Runs on a worker thread. False when
     * the app doesn't let us read it, it's over 15 MB, or it isn't a picture.
     */
    fun saveImage(uri: android.net.Uri, mimeHint: String?): Boolean = try {
        val resolver = context.contentResolver
        val mime = (mimeHint?.takeIf { it.startsWith("image/") && it != "image/*" } ?: resolver.getType(uri))
            ?.takeIf { it.startsWith("image/") } ?: "image/png"
        val ext = when (mime) { "image/jpeg", "image/jpg" -> "jpg"; "image/gif" -> "gif"; "image/webp" -> "webp"; else -> "png" }
        val bytes = resolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > MAX_IMAGE_BYTES) return@use null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
        if (bytes == null || bytes.isEmpty()) false else {
            val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) false else {
                val hash = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                val dir = db.clipsDir.apply { mkdirs() }
                val file = java.io.File(dir, "$hash.$ext")
                if (!file.isFile || file.length() != bytes.size.toLong()) file.writeBytes(bytes)
                db.addImage(file.absolutePath, mime, opts.outWidth, opts.outHeight) >= 0
            }
        }
    } catch (_: SecurityException) { false
    } catch (_: java.io.FileNotFoundException) { false
    } catch (_: Exception) { false }

    /**
     * What the bar may offer right now: a copy made in the last two minutes, or null.
     * [private] is true while the field is private (a password field): the offer then
     * carries no text, and the same copy stays hidden in later fields too.
     */
    fun currentOffer(private: Boolean): Offer? = try {
        val desc = clipboard?.primaryClipDescription
        if (!isText(desc)) null else {
            val ts = if (android.os.Build.VERSION.SDK_INT >= 26) desc!!.timestamp else 0L
            // A clip stamped on another clock (or not at all) uses the time we saw it change.
            val stamp = ts.takeIf { it > 0 && kotlin.math.abs(System.currentTimeMillis() - it) < 86_400_000L } ?: fallbackTime
            val firstLook = stamp != lastOffered
            lastOffered = stamp
            if (firstLook && private) privateStamp = stamp
            // Ages are measured on the since-boot clock (ClipDescription.timestamp is wall-clock
            // time): the wall-clock stamp is moved over once, so it never mixes clocks later.
            val seenAt = when {
                stamp == fallbackTime -> fallbackElapsed
                stamp == convertedStamp -> convertedElapsed
                else -> {
                    convertedStamp = stamp
                    convertedElapsed = SystemClock.elapsedRealtime() - (System.currentTimeMillis() - stamp)
                    convertedElapsed
                }
            }
            when {
                stamp <= 0 || Offer(stamp, TEXT, null, seenAt).remaining() == 0L -> null
                private || stamp == privateStamp || desc!!.sensitive() -> Offer(stamp, PRIVATE, null, seenAt)
                else -> {
                    val text = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
                    when {
                        text == null || text.isBlank() || text.length > MAX_CLIP_CHARS -> null
                        CODE_PATTERN.matches(text.trim()) -> Offer(stamp, CODE, text.trim(), seenAt)
                        else -> Offer(stamp, TEXT, text.trim(), seenAt)
                    }
                }
            }
        }
    } catch (_: RuntimeException) {
        // Access can disappear during a window or profile change: offer nothing.
        null
    }

    /** The newest photo in the history (just saved from a copy). */
    fun latestImage(): ClipboardEntry? = getRecentClips().filter { it.isImage }.maxByOrNull { it.timestamp }

    companion object {
        /** A photo was added with the photo picker (the keyboard refreshes its clipboard page). */
        @Volatile var onPhotoPicked: (() -> Unit)? = null

        /** Photos larger than this are not kept. */
        const val MAX_IMAGE_BYTES = 15 * 1024 * 1024
        const val TEXT = 0
        const val CODE = 1
        const val PRIVATE = 2
        /** A one-time code: 4 to 8 digits, maybe split by spaces or dashes. */
        private val CODE_PATTERN = Regex("""\d(?:[ -]?\d){3,7}""")
        /** Longest copy kept in the history and offered for pasting. */
        const val MAX_CLIP_CHARS = 100_000
        /** How long after copying the bar offers to paste it. */
        const val OFFER_FOR_MS = 120_000L
    }
}
