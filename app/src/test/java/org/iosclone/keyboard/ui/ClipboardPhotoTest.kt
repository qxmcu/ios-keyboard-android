package org.iosclone.keyboard.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.net.Uri
import android.os.PersistableBundle
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.clipboard.ClipboardDatabase
import org.iosclone.keyboard.clipboard.ClipboardManagerHelper
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 1.7.0 clipboard: a safe database upgrade, copied photos, filters and Keep Up To. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClipboardPhotoTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val cm get() = ctx.getSystemService(ClipboardManager::class.java)

    @Test fun upgradeKeepsEveryClip() {
        val path = ctx.getDatabasePath("ios_clipboard.db")
        path.parentFile?.mkdirs(); path.delete()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.execSQL("CREATE TABLE clips (id INTEGER PRIMARY KEY AUTOINCREMENT, text TEXT NOT NULL, timestamp INTEGER, is_pinned INTEGER DEFAULT 0)")
            db.insert("clips", null, ContentValues().apply { put("text", "pinned one"); put("timestamp", 1L); put("is_pinned", 1) })
            db.insert("clips", null, ContentValues().apply { put("text", "recent one"); put("timestamp", 2L); put("is_pinned", 0) })
            db.version = 1
        }
        val clips = ClipboardDatabase(ctx).getAllClips()
        assertEquals(listOf("pinned one", "recent one"), clips.map { it.text })
        assertTrue(clips[0].isPinned)
        assertTrue(clips.all { it.kind == "text" })
    }

    private fun png(name: String, color: Int): File {
        val f = File(ctx.cacheDir, name)
        val b = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return f
    }

    private fun copyPhoto(f: File, sensitive: Boolean = false) {
        val desc = ClipDescription("photo", arrayOf("image/png"))
        if (sensitive) desc.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        cm.setPrimaryClip(ClipData(desc, ClipData.Item(Uri.fromFile(f))))
    }

    private fun waitFor(h: TypingHarness, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 15000
        while (!cond() && System.currentTimeMillis() < end) { Thread.sleep(20); h.idle(10) }
    }

    private fun photos() = ClipboardDatabase(ctx).getAllClips().filter { it.isImage }

    @Test fun copiedPhotoIsKeptAndDeletingRemovesTheFile() {
        val h = TypingHarness { clipboardHistoryEnabled = true }
        copyPhoto(png("a.png", 0xFF3366CC.toInt()))
        waitFor(h) { photos().isNotEmpty() }
        val p = photos().single()
        assertEquals("image/png", p.mime)
        assertEquals(300, p.width); assertEquals(200, p.height)
        val file = File(p.imagePath!!)
        assertTrue(file.isFile)
        assertEquals("clips", file.parentFile!!.name)
        // The same photo again is kept once.
        copyPhoto(png("a2.png", 0xFF3366CC.toInt()))
        Thread.sleep(200); h.idle(50)
        assertEquals(1, photos().size)
        ClipboardManagerHelper(ctx).deleteClip(p.id)
        assertFalse("file removed with the clip", file.exists())
    }

    @Test fun sensitiveOrHistoryOffPhotosAreNotKept() {
        val h = TypingHarness { clipboardHistoryEnabled = true }
        copyPhoto(png("s.png", 0xFF00AA00.toInt()), sensitive = true)
        Thread.sleep(300); h.idle(50)
        assertTrue(photos().isEmpty())
        h.prefs.clipboardHistoryEnabled = false
        copyPhoto(png("o.png", 0xFFAA0000.toInt()))
        Thread.sleep(300); h.idle(50)
        assertTrue(photos().isEmpty())
    }

    @Test fun tappingAPhotoSendsItOrCopiesIt() {
        val h = TypingHarness { clipboardHistoryEnabled = true }
        assertTrue(ClipboardManagerHelper(ctx).saveImage(Uri.fromFile(png("t.png", 0xFF123456.toInt())), "image/png"))
        val clip = photos().single()

        // An app that takes PNGs from keyboards: the photo is sent.
        var sent: Uri? = null
        val info = EditorInfo().apply { inputType = EditorInfo.TYPE_CLASS_TEXT }
        EditorInfoCompat.setContentMimeTypes(info, arrayOf("image/png"))
        val ic = object : android.view.inputmethod.InputConnectionWrapper(h.ic, true) {
            override fun commitContent(c: android.view.inputmethod.InputContentInfo, flags: Int, opts: android.os.Bundle?): Boolean {
                sent = c.contentUri; return true
            }
        }
        val m = android.inputmethodservice.InputMethodService::class.java.getDeclaredMethod(
            "doStartInput", InputConnection::class.java, EditorInfo::class.java, Boolean::class.javaPrimitiveType)
        m.isAccessible = true
        m.invoke(h.service, ic, info, true)
        h.service.onStartInputView(info, true); h.settle()
        val pick = h.service.javaClass.getDeclaredMethod("pasteImageClip", org.iosclone.keyboard.clipboard.ClipboardEntry::class.java)
        pick.isAccessible = true
        pick.invoke(h.service, clip); h.idle(50)
        assertNotNull("sent as content", sent)
        assertNull(h.service.photoStatusForTest())

        // An app that doesn't: it goes on the system clipboard and the bar says so.
        val plain = EditorInfo().apply { inputType = EditorInfo.TYPE_CLASS_TEXT }
        m.invoke(h.service, h.ic, plain, true)
        h.service.onStartInputView(plain, true); h.settle()
        pick.invoke(h.service, clip); h.idle(50)
        assertNotNull(h.service.photoStatusForTest())
        assertEquals("content", cm.primaryClip!!.getItemAt(0).uri.scheme)
        h.idle(3100)
        assertNull("the note goes after 3 seconds", h.service.photoStatusForTest())
    }

    @Test fun filtersAndKeepUpTo() {
        val db = ClipboardDatabase(ctx)
        val prefs = org.iosclone.keyboard.settings.KeyboardPreferences(ctx)
        prefs.clipboardMaxItems = 100
        for (i in 1..120) db.addClip(if (i % 30 == 0) "https://example.com/page$i" else "note number $i about the invoice ${if (i % 60 == 0) "paid" else ""}".trim())
        assertEquals("Keep Up To 100", 100, db.getAllClips().size)
        val h = TypingHarness { clipboardHistoryEnabled = true }
        h.service.runTool("clipboard"); h.settle()
        val drawer = h.service.clipboardDrawerForTest()!!
        assertTrue(drawer.filtersForTest().contains("links"))
        assertEquals("all 100 reachable (a page at a time)", 100, drawer.shownClipsForTest().size)
        prefs.clipboardFilter = "links"; drawer.refreshClips()
        val shown = drawer.shownClipsForTest()
        assertTrue(shown.isNotEmpty() && shown.all { it.startsWith("https://") })
        prefs.clipboardFilter = "all"
    }
}
