package org.iosclone.keyboard.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.gif.GifError
import org.iosclone.keyboard.gif.GifFetch
import org.iosclone.keyboard.gif.GifSecrets
import org.iosclone.keyboard.gif.KlipyProvider
import org.iosclone.keyboard.settings.FullBackup
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.7.0: KLIPY as a second GIF service, with its own key, placeholder and credit. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KlipyTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val json = javaClass.classLoader!!.getResource("gif/klipy_search.json")!!.readText()

    @Test fun klipyFieldsMapToItemsAndAdsAreSkipped() {
        val items = KlipyProvider.parse(json)
        assertEquals(listOf("happy-dance-1001", "cat-wave-1002"), items.map { it.id })
        val a = items[0]
        assertEquals("https://static.klipy.com/ii/a/sm.webp", a.previewUrl)
        assertEquals(200, a.previewW); assertEquals(150, a.previewH)
        assertEquals("https://static.klipy.com/ii/a/md.gif", a.sendUrl)
        assertEquals("https://klipy.com/gifs/happy-dance-1001", a.pageUrl)
        assertEquals("Happy Dance", a.title)
        // No md: the hd GIF is sent.
        assertEquals("https://static.klipy.com/ii/b/hd.gif", items[1].sendUrl)
        assertTrue(KlipyProvider.parse("not json").isEmpty())
        assertThrows(GifError.BadKey::class.java) {
            KlipyProvider.parse("""{"result":false,"errors":{"message":["The provided API key is invalid."]}}""")
        }
    }

    @Test fun urlsCarryKeyFilterAndPagesStartAtOne() {
        val urls = mutableListOf<String>()
        val p = KlipyProvider("KEY123", "g", "us", "cust1", GifFetch { urls += it; json })
        p.search("happy cats", 1)
        val u = urls.single()
        assertTrue(u, u.startsWith("https://api.klipy.com/api/v1/KEY123/gifs/search?"))
        assertTrue("q=happy+cats" in u); assertTrue("page=2" in u); assertTrue("per_page=24" in u)
        assertTrue("content_filter=high" in u); assertTrue("customer_id=cust1" in u); assertTrue("locale=us" in u)
        assertTrue(p.trendingUrl(0).contains("/gifs/trending?") && p.trendingUrl(0).contains("page=1&"))
        assertTrue(KlipyProvider("k", "pg-13", "us", "c").trendingUrl(0).contains("content_filter=low"))
        assertEquals("Search KLIPY", p.searchHint)
        assertEquals("klipy", p.id)
        // KLIPY answers 404 for a key it doesn't know.
        val bad = KlipyProvider("x", "pg", "us", "c", GifFetch { throw GifError.Failed(404) })
        assertThrows(GifError.BadKey::class.java) { bad.trending(0) }
        val limited = KlipyProvider("x", "pg", "us", "c", GifFetch { throw GifError.RateLimited() })
        assertThrows(GifError.RateLimited::class.java) { limited.search("a", 0) }
    }

    @Test fun eachServiceKeepsItsOwnKeyAndNoneIsShared() {
        GifSecrets.setApiKey(ctx, "GKEY")
        GifSecrets.setApiKey(ctx, "KKEY", "klipy")
        assertEquals("GKEY", GifSecrets.apiKey(ctx))
        assertEquals("KKEY", GifSecrets.apiKey(ctx, "klipy"))
        assertEquals("klipy", GifSecrets.provider(ctx, true, "pg", "en", service = "klipy")!!.id)
        assertEquals("giphy", GifSecrets.provider(ctx, true, "pg", "en")!!.id)
        assertFalse(FullBackup.export(ctx).toString().contains("KKEY"))
        GifSecrets.setApiKey(ctx, "", "klipy")
        assertNull(GifSecrets.provider(ctx, true, "pg", "en", service = "klipy"))
    }

    @Test fun panelShowsServiceHintAndCredit() {
        GifSecrets.setApiKey(ctx, "KKEY", "klipy")
        val h = TypingHarness { gifsEnabled = true; gifProvider = "klipy" }
        h.service.gifFetch = GifFetch { json }
        h.service.runTool("emoji"); h.settle()
        h.service.runTool("gifs"); h.settle()
        val panel = h.service.gifPanelForTest()!!
        assertEquals("Powered by KLIPY", panel.creditForTest())
        assertEquals("klipy", panel.provider!!.id)
        panel.provider = GifSecrets.provider(ctx, true, "pg", "en", GifFetch { "{\"data\":[]}" }).also { assertNull(it) }
        GifSecrets.setApiKey(ctx, "GKEY")
        panel.provider = GifSecrets.provider(ctx, true, "pg", "en", GifFetch { "{\"data\":[]}" })
        assertEquals("Powered by GIPHY", panel.creditForTest())
    }
}
