package org.iosclone.keyboard.clipboard

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock

class ClipboardManagerHelper(private val context: Context) {

    private val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    private val db = ClipboardDatabase(context)

    /** A null preview means the editor handles Paste, without a copy in our UI/history. */
    data class Offer(val copiedAt: Long, val preview: String?, val numeric: Boolean = false) {
        // Android stamps clips with wall time. Some implementations (notably
        // Robolectric) use uptime. Never subtract timestamps from different clocks.
        fun remaining(now: Long = if (copiedAt <= SystemClock.uptimeMillis())
            SystemClock.uptimeMillis() else System.currentTimeMillis()): Long {
            val age = now - copiedAt
            return if (age in 0 until OFFER_FOR_MS) OFFER_FOR_MS - age else 0L
        }
    }

    var onClipChanged: (() -> Unit)? = null
    private var listening = false
    private var fallbackTime = 0L
    private var lastChecked = 0L
    private var privateStamp = 0L

    /** When false, copies are not saved to the history (quick paste still works). */
    var historyEnabled: () -> Boolean = { true }

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        if (listening) {
            fallbackTime = System.currentTimeMillis()
            onClipChanged?.invoke()
        }
    }

    fun startListening() {
        if (listening) return
        listening = true
        clipboard?.addPrimaryClipChangedListener(clipListener)
    }

    fun stopListening() {
        if (!listening) return
        listening = false
        fallbackTime = 0L
        clipboard?.removePrimaryClipChangedListener(clipListener)
    }

    fun getRecentClips(): List<ClipboardEntry> {
        return db.getAllClips()
    }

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

    fun currentOffer(mask: Boolean): Offer? {
        if (!listening) return null
        return try {
            val desc = clipboard?.primaryClipDescription ?: return null
            if (!desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) &&
                !desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)) return null
            // ClipDescription.timestamp is epoch time, NOT time since boot.
            val stamp = desc.timestamp.takeIf { it > 0 } ?: fallbackTime
            val hidden = Offer(stamp, null)
            if (stamp <= 0 || hidden.remaining() == 0L) return null
            val firstCheck = lastChecked != stamp
            lastChecked = stamp
            // An item first seen in a private field must not reappear as a
            // preview when the user moves to a normal field.
            if (firstCheck && mask) privateStamp = stamp
            if (mask || stamp == privateStamp || desc.sensitive()) return hidden
            val data = clipboard.primaryClip ?: return null
            if (data.description.timestamp != desc.timestamp || data.description.sensitive()) return null
            if (data.itemCount == 0) return null
            val text = data.getItemAt(0).text?.toString() ?: return null
            if (text.length > MAX_CLIP_CHARS || text.isBlank()) return null
            if (shortNumber.matches(text.trim())) return hidden.copy(numeric = true)
            if (firstCheck && historyEnabled()) db.addClip(text)
            Offer(stamp, text)
        } catch (_: RuntimeException) {
            // Access can disappear during a window or profile change. Drop the old chip.
            null
        }
    }

    private fun ClipDescription.sensitive() =
        extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true

    companion object {
        private val shortNumber = Regex("""\d(?:[ -]?\d){3,7}""")
        /** Longest copy kept in the history and offered for pasting. */
        const val MAX_CLIP_CHARS = 100_000
        /** How long after copying the bar offers to paste it. */
        const val OFFER_FOR_MS = 120_000L
    }
}
