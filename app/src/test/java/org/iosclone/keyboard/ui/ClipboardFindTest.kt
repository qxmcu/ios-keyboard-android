package org.iosclone.keyboard.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.clipboard.ClipboardDatabase
import org.iosclone.keyboard.layout.KeyType
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

/** 1.7.0 clipboard: search, Rename, the photo button and the Paste Photo chip. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClipboardFindTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private fun open(): TypingHarness {
        val db = ClipboardDatabase(ctx)
        for (i in 1..40) db.addClip(if (i == 12 || i == 30) "Invoice $i is due" else "note $i")
        val h = TypingHarness { clipboardHistoryEnabled = true }
        h.service.runTool("clipboard"); h.settle()
        return h
    }

    @Test fun searchTypesWithTheKeysAndFilters() {
        val h = open()
        val drawer = h.service.clipboardDrawerForTest()!!
        drawer.beginInput("search"); h.service.javaClass.getDeclaredMethod("startClipInput").apply { isAccessible = true }.invoke(h.service)
        h.settle()
        assertTrue(h.service.clipInputActiveForTest())
        assertEquals(android.view.View.VISIBLE, h.keyboard.visibility)
        h.type("invoice"); h.settle()
        assertEquals("nothing typed into the app", "", h.text)
        assertEquals(listOf("Invoice 30 is due", "Invoice 12 is due"), drawer.shownClipsForTest())
        h.tapKey(h.keyOf(KeyType.DELETE)); h.settle()
        assertEquals("invoic", drawer.queryForTest())
        h.tapKey(h.keyOf(KeyType.RETURN)); h.settle()
        assertFalse(h.service.clipInputActiveForTest())
        assertEquals("Return keeps the search", 2, drawer.shownClipsForTest().size)
    }

    @Test fun renameNamesAClipAndSearchFindsTheName() {
        val h = open()
        val drawer = h.service.clipboardDrawerForTest()!!
        val clip = ClipboardDatabase(ctx).getAllClips().first { it.text == "note 7" }
        drawer.beginInput("rename", clip); h.service.javaClass.getDeclaredMethod("startClipInput").apply { isAccessible = true }.invoke(h.service)
        h.settle()
        h.type("Wifi"); h.tapKey(h.keyOf(KeyType.RETURN)); h.settle()
        assertEquals("Wifi", ClipboardDatabase(ctx).getAllClips().first { it.id == clip.id }.label)
        drawer.beginInput("search"); h.service.javaClass.getDeclaredMethod("startClipInput").apply { isAccessible = true }.invoke(h.service)
        h.type("wifi"); h.settle()
        assertEquals(listOf("note 7"), drawer.shownClipsForTest())
    }

    @Test fun photoButtonOpensThePicker() {
        val h = open()
        val drawer = h.service.clipboardDrawerForTest()!!
        val btn = drawer.findViewWithTag<android.view.View>("clip_add_photo")
        assertNotNull(btn); btn.performClick(); h.settle()
        val started = Shadows.shadowOf(h.service.application).nextStartedActivity
        assertEquals("org.iosclone.keyboard.clipboard.ClipPhotoPickerActivity", started?.component?.className)
    }

    @Test fun pastePhotoChipSendsACopiedPhoto() {
        val h = TypingHarness { clipboardHistoryEnabled = true }
        var sent: Uri? = null
        val info = EditorInfo().apply { inputType = EditorInfo.TYPE_CLASS_TEXT }
        EditorInfoCompat.setContentMimeTypes(info, arrayOf("image/*"))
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

        val f = File(ctx.cacheDir, "chip.png")
        f.outputStream().use { Bitmap.createBitmap(240, 160, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF22AA66.toInt()) }.compress(Bitmap.CompressFormat.PNG, 100, it) }
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData(ClipDescription("p", arrayOf("image/png")), ClipData.Item(Uri.fromFile(f))))
        val end = System.currentTimeMillis() + 15000
        while (h.service.photoOfferForTest() == null && System.currentTimeMillis() < end) { Thread.sleep(20); h.idle(10) }
        assertNotNull("photo offered (saved: ${ClipboardDatabase(ctx).getAllClips().count { it.isImage }})", h.service.photoOfferForTest())
        assertEquals("Paste Photo", h.strip.pasteLabelForTest())
        assertNotNull("with a thumbnail", h.strip.pasteThumbForTest())
        h.strip.onQuickPasteSelected?.invoke(); h.idle(50)
        assertNotNull("sent as content", sent)
        assertNull("offered once", h.strip.pasteLabelForTest())
    }

    @Test fun longHistoryOnlyBuildsTheRowsOnScreen() {
        org.iosclone.keyboard.settings.KeyboardPreferences(ctx).clipboardMaxItems = 500
        val db = ClipboardDatabase(ctx)
        for (i in 1..300) db.addClip("clip number $i")
        val h = TypingHarness { clipboardHistoryEnabled = true }
        h.service.runTool("clipboard"); h.settle()
        val drawer = h.service.clipboardDrawerForTest()!!
        assertEquals(300, drawer.shownClipsForTest().size)
        var rv: androidx.recyclerview.widget.RecyclerView? = null
        fun find(v: android.view.View) { if (v is androidx.recyclerview.widget.RecyclerView) rv = v else if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i)) }
        find(drawer)
        assertTrue("rows built: ${rv!!.childCount}", rv!!.childCount in 1..40)
    }
}
