package org.iosclone.keyboard.ui

import android.content.Context
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.gif.GifError
import org.iosclone.keyboard.gif.GifFetch
import org.iosclone.keyboard.gif.GifSecrets
import org.iosclone.keyboard.gif.GiphyProvider
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.settings.FullBackup
import org.iosclone.keyboard.settings.ShareSetup
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.7.0 GIFs: off by default, own key in a separate file, debounced search, content or link. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GifTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val json = javaClass.classLoader!!.getResource("gif/giphy_search.json")!!.readText()

    /** Answers with the canned search and counts calls. */
    private class Counting(val body: String) : GifFetch {
        val urls = mutableListOf<String>()
        override fun get(url: String): String { urls += url; return if ("offset=0" in url) body else """{"data":[]}""" }
        /** First pages only (scrolling to the end asks for the next page too). */
        val firstPages get() = urls.filter { "offset=0" in it }
    }

    @Test fun giphyFieldsMapToItems() {
        val items = GiphyProvider.parse(json)
        assertEquals(listOf("abc123", "def456"), items.map { it.id })
        val a = items[0]
        assertEquals("https://media.giphy.com/media/abc123/100w.webp", a.previewUrl)
        assertEquals(100, a.previewW); assertEquals(75, a.previewH)
        assertEquals("https://media.giphy.com/media/abc123/giphy-downsized.gif", a.sendUrl)
        assertEquals("https://giphy.com/gifs/happy-abc123", a.pageUrl)
        // No downsized: the fixed width GIF is sent.
        assertEquals("https://media.giphy.com/media/def456/200w.gif", items[1].sendUrl)
        assertTrue(GiphyProvider.parse("not json").isEmpty())
    }

    @Test fun urlsCarryKeyAndRatingAndErrorsAreTyped() {
        val f = Counting(json)
        val p = GiphyProvider("KEY123", "pg", "en", f)
        p.search("happy cats", 1)
        val u = f.urls.single()
        assertTrue(u.startsWith("https://api.giphy.com/v1/gifs/search?"))
        assertTrue("api_key=KEY123" in u); assertTrue("rating=pg" in u); assertTrue("q=happy+cats" in u)
        assertTrue("offset=24" in u); assertTrue("lang=en" in u)
        assertTrue(p.trendingUrl(0).contains("/trending?") && p.trendingUrl(0).contains("rating=pg"))
        val bad = GiphyProvider("x", "pg", "en") { throw GifError.BadKey() }
        assertThrows(GifError.BadKey::class.java) { bad.trending(0) }
        val limited = GiphyProvider("x", "pg", "en") { throw GifError.RateLimited() }
        assertThrows(GifError.RateLimited::class.java) { limited.search("a", 0) }
    }

    @Test fun keyLivesInSecretsAndNeverInSharedSetup() {
        GifSecrets.setApiKey(ctx, " SECRETKEY ")
        assertEquals("SECRETKEY", GifSecrets.apiKey(ctx))
        val main = ctx.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE)
        assertFalse(main.all.values.any { it.toString().contains("SECRETKEY") })
        assertFalse(ShareSetup.exportJson(ctx).toString().contains("SECRETKEY"))
        assertFalse(FullBackup.export(ctx).toString().contains("SECRETKEY"))
        // Off, or on without a key: no provider, so nothing can go over the network.
        assertNull(GifSecrets.provider(ctx, false, "pg", "en"))
        GifSecrets.setApiKey(ctx, "")
        assertNull(GifSecrets.provider(ctx, true, "pg", "en"))
    }

    @Test fun gifsOffShowNoButtonAndMakeNoCalls() {
        val f = Counting(json)
        GifSecrets.setApiKey(ctx, "K")
        val h = TypingHarness { gifsEnabled = false }
        h.service.gifFetch = f
        h.service.runTool("emoji"); h.settle()
        val picker = h.service.emojiPickerForTest()!!
        assertFalse(picker.showGif)
        h.service.runTool("gifs"); h.idle(500)
        assertNull(h.service.gifPanelForTest())
        assertTrue(f.urls.isEmpty())
    }

    private fun waitFor(h: TypingHarness, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 10000
        while (!cond() && System.currentTimeMillis() < end) { Thread.sleep(20); h.idle(10) }
    }

    @Test fun searchTypesIntoFieldAndDebounces() {
        val f = Counting(json)
        GifSecrets.setApiKey(ctx, "K")
        val h = TypingHarness { gifsEnabled = true }
        h.service.gifFetch = f
        h.service.runTool("emoji"); h.settle()
        assertTrue(h.service.emojiPickerForTest()!!.showGif)
        h.service.runTool("gifs"); h.settle()
        val panel = h.service.gifPanelForTest()!!
        waitFor(h) { panel.itemsForTest().isNotEmpty() }
        assertEquals("trending first", 1, f.firstPages.size)
        assertTrue("/trending?" in f.firstPages[0])
        assertEquals(2, panel.itemsForTest().size)

        val search = panel.javaClass.getDeclaredField("searchPill").apply { isAccessible = true }.get(panel) as android.view.View
        search.performClick(); h.settle()
        assertTrue(h.service.gifSearchActiveForTest())
        h.type("cats")
        assertEquals("", h.text)
        assertEquals("cats|", panel.searchTextForTest())
        h.idle(400)
        waitFor(h) { f.firstPages.size >= 2 && panel.itemsForTest().isNotEmpty() }
        assertEquals("one call for the word, not one per letter", 2, f.firstPages.size)
        assertTrue("q=cats" in f.firstPages[1])
        h.service.onKey(h.keyOf(KeyType.RETURN)); h.settle()
        assertFalse(h.service.gifSearchActiveForTest())
        assertEquals("", h.text)
        h.idle(500)
        assertEquals("the same words are not searched again", 2, f.firstPages.size)
        assertTrue("paging stops at the end", f.urls.size <= 4)
    }

    private fun start(h: TypingHarness, ic: InputConnection, info: EditorInfo) {
        val m = android.inputmethodservice.InputMethodService::class.java.getDeclaredMethod(
            "doStartInput", InputConnection::class.java, EditorInfo::class.java, Boolean::class.javaPrimitiveType)
        m.isAccessible = true
        m.invoke(h.service, ic, info, true)
        h.service.onStartInputView(info, true); h.settle()
    }

    @Test fun sendsAsContentOrOffersTheLink() {
        GifSecrets.setApiKey(ctx, "K")
        val h = TypingHarness { gifsEnabled = true }
        h.service.gifFetch = Counting(json)
        h.service.gifDownload = { byteArrayOf(0x47, 0x49, 0x46, 0x38, 0x39, 0x61) }
        val item = GiphyProvider.parse(json)[0]
        // FileProvider keeps each authority's folders in a static cache; every Robolectric test has
        // new app folders, so an earlier test's cache would reject this test's files.
        androidx.core.content.FileProvider::class.java.declaredFields.filter { java.util.Map::class.java.isAssignableFrom(it.type) &&
            java.lang.reflect.Modifier.isStatic(it.modifiers) }.forEach { it.isAccessible = true; (it.get(null) as MutableMap<*, *>).clear() }
        val send = h.service.javaClass.getDeclaredMethod("sendGif", org.iosclone.keyboard.gif.GifItem::class.java).apply { isAccessible = true }

        var sentMime: String? = null
        val info = EditorInfo().apply { inputType = EditorInfo.TYPE_CLASS_TEXT }
        EditorInfoCompat.setContentMimeTypes(info, arrayOf("image/gif"))
        val ic = object : android.view.inputmethod.InputConnectionWrapper(h.ic, true) {
            override fun commitContent(c: android.view.inputmethod.InputContentInfo, flags: Int, opts: android.os.Bundle?): Boolean {
                sentMime = c.description.getMimeType(0); return true
            }
        }
        start(h, ic, info)
        send.invoke(h.service, item)
        waitFor(h) { sentMime != null || h.service.photoStatusForTest() != null }
        assertEquals("note: ${h.service.photoStatusForTest()}", "image/gif", sentMime)
        assertNull(h.service.gifLinkOfferForTest())

        // An app without GIF support: the bar offers the link; tapping types it.
        val plain = EditorInfo().apply { inputType = EditorInfo.TYPE_CLASS_TEXT }
        start(h, h.ic, plain)
        send.invoke(h.service, item); h.idle(50)
        assertEquals(item.pageUrl, h.service.gifLinkOfferForTest())
        assertNotNull(h.service.photoStatusForTest())
        h.strip.onStatusTapped!!.invoke(); h.idle(50)
        assertEquals(item.pageUrl, h.text)
        assertNull(h.service.gifLinkOfferForTest())
    }
}
