package org.iosclone.keyboard.gif

import android.content.Context
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

/** One GIF from the service: a small preview for the grid and the file that is sent. */
data class GifItem(
    val id: String,
    val previewUrl: String,
    val previewW: Int,
    val previewH: Int,
    val sendUrl: String,
    val pageUrl: String,
    val title: String,
    val sendMime: String = "image/gif",
)

/** Plain errors the panel turns into plain text. */
sealed class GifError(message: String) : Exception(message) {
    class BadKey : GifError("bad key")
    class RateLimited : GifError("rate limited")
    class Offline : GifError("offline")
    class Failed(val code: Int) : GifError("http $code")
}

interface GifProvider {
    /** What the search field says (the service's required credit). */
    val searchHint: String
    /** "giphy" or "klipy": picks the credit shown under the grid. */
    val id: String get() = "giphy"
    fun trending(page: Int): List<GifItem>
    fun search(q: String, page: Int): List<GifItem>
}

/** A GET that returns the body or throws a [GifError]; replaced by canned JSON in tests. */
fun interface GifFetch { fun get(url: String): String }

object HttpGifFetch : GifFetch {
    override fun get(url: String): String {
        val conn = try {
            (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 15000
                setRequestProperty("Accept", "application/json")
            }
        } catch (e: IOException) { throw GifError.Offline() }
        try {
            val code = try { conn.responseCode } catch (e: IOException) { throw GifError.Offline() }
            when (code) {
                401, 403 -> throw GifError.BadKey()
                429 -> throw GifError.RateLimited()
            }
            if (code !in 200..299) throw GifError.Failed(code)
            return try { conn.inputStream.bufferedReader().use { it.readText() } } catch (e: IOException) { throw GifError.Offline() }
        } finally { conn.disconnect() }
    }
}

/** GIPHY's search and trending endpoints, called straight from the phone with the user's own key. */
class GiphyProvider(
    private val key: String,
    private val rating: String,
    private val lang: String,
    private val fetch: GifFetch = HttpGifFetch,
) : GifProvider {
    override val searchHint = "Search GIPHY"
    override val id = "giphy"

    fun trendingUrl(page: Int) = "$BASE/trending?api_key=${enc(key)}&limit=$PAGE&offset=${page * PAGE}&rating=${enc(rating)}"
    fun searchUrl(q: String, page: Int) = "$BASE/search?api_key=${enc(key)}&q=${enc(q)}&limit=$PAGE&offset=${page * PAGE}" +
        "&rating=${enc(rating)}&lang=${enc(lang)}"

    override fun trending(page: Int) = parse(fetch.get(trendingUrl(page)))
    override fun search(q: String, page: Int) = parse(fetch.get(searchUrl(q, page)))

    companion object {
        const val BASE = "https://api.giphy.com/v1/gifs"
        const val PAGE = 24

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

        /** Maps GIPHY's documented fields to [GifItem]s; entries without a usable image are skipped. */
        fun parse(body: String): List<GifItem> {
            val data = try { JSONObject(body).optJSONArray("data") } catch (_: Exception) { null } ?: return emptyList()
            val out = ArrayList<GifItem>(data.length())
            for (i in 0 until data.length()) {
                val o = data.optJSONObject(i) ?: continue
                val images = o.optJSONObject("images") ?: continue
                val small = images.optJSONObject("fixed_width_small") ?: images.optJSONObject("fixed_width") ?: continue
                val preview = small.optString("webp").ifBlank { small.optString("url") }
                val send = images.optJSONObject("downsized")?.optString("url")?.takeIf { it.isNotBlank() }
                    ?: images.optJSONObject("fixed_width")?.optString("url")?.takeIf { it.isNotBlank() }
                    ?: continue
                if (preview.isBlank()) continue
                out += GifItem(
                    id = o.optString("id").ifBlank { "gif$i" },
                    previewUrl = preview,
                    previewW = small.optString("width").toIntOrNull() ?: 100,
                    previewH = small.optString("height").toIntOrNull() ?: 100,
                    sendUrl = send,
                    pageUrl = o.optString("url").ifBlank { send },
                    title = o.optString("title"),
                )
            }
            return out
        }
    }
}

/**
 * KLIPY's GIF endpoints (https://api.klipy.com/api/v1/<app key>/gifs/…), called straight from
 * the phone with the user's own key. Field names follow KLIPY's own demo app: the list is
 * data.data, each GIF has slug, title, type and file.{hd,md,sm,xs}.{gif,webp,mp4}.{url,width,height}.
 * A bad key answers 404 ("The provided API key is invalid.").
 */
class KlipyProvider(
    private val key: String,
    rating: String,
    private val locale: String,
    private val customerId: String,
    private val fetch: GifFetch = HttpGifFetch,
) : GifProvider {
    override val searchHint = "Search KLIPY"
    override val id = "klipy"
    /** G → high, PG → medium, PG-13 → low (KLIPY's content_filter). */
    private val filter = when (rating) { "g" -> "high"; "pg-13" -> "low"; else -> "medium" }

    private fun common(page: Int) = "page=${page + 1}&per_page=$PAGE&customer_id=${enc(customerId)}&locale=${enc(locale)}" +
        "&content_filter=$filter&format_filter=gif,webp"
    fun trendingUrl(page: Int) = "$BASE/${enc(key)}/gifs/trending?${common(page)}"
    fun searchUrl(q: String, page: Int) = "$BASE/${enc(key)}/gifs/search?q=${enc(q)}&${common(page)}"

    override fun trending(page: Int) = parse(get(trendingUrl(page)))
    override fun search(q: String, page: Int) = parse(get(searchUrl(q, page)))

    private fun get(url: String): String = try { fetch.get(url) } catch (e: GifError.Failed) {
        // KLIPY answers 404 for a key it doesn't know.
        if (e.code == 404) throw GifError.BadKey() else throw e
    }

    companion object {
        const val BASE = "https://api.klipy.com/api/v1"
        const val PAGE = 24

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

        fun parse(body: String): List<GifItem> {
            val root = try { JSONObject(body) } catch (_: Exception) { return emptyList() }
            if (!root.optBoolean("result", true)) {
                val msg = root.optJSONObject("errors")?.toString().orEmpty()
                if (msg.contains("key", ignoreCase = true)) throw GifError.BadKey()
                return emptyList()
            }
            val list = root.optJSONObject("data")?.optJSONArray("data") ?: return emptyList()
            val out = ArrayList<GifItem>(list.length())
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: continue
                // Ads and clips aren't GIFs (ads are only sent when asked for; never here).
                val type = o.optString("type", "gif")
                if (type == "ad" || type == "clip") continue
                val file = o.optJSONObject("file") ?: continue
                fun pick(size: String, format: String) = file.optJSONObject(size)?.optJSONObject(format)?.takeIf { it.optString("url").isNotBlank() }
                val preview = pick("sm", "webp") ?: pick("sm", "gif") ?: pick("xs", "gif") ?: pick("md", "gif") ?: continue
                val send = pick("md", "gif") ?: pick("hd", "gif") ?: pick("sm", "gif") ?: continue
                val slug = o.optString("slug").ifBlank { o.optString("id") }.ifBlank { "klipy$i" }
                out += GifItem(
                    id = slug,
                    previewUrl = preview.optString("url"),
                    previewW = preview.optInt("width", 100).takeIf { it > 0 } ?: 100,
                    previewH = preview.optInt("height", 100).takeIf { it > 0 } ?: 100,
                    sendUrl = send.optString("url"),
                    pageUrl = "https://klipy.com/gifs/$slug",
                    title = o.optString("title"),
                )
            }
            return out
        }
    }
}

/**
 * API keys live in their own preferences file, which Android's cloud backup, the full
 * backup file and Share My Setup all leave out.
 */
object GifSecrets {
    const val FILE = "ios_keyboard_secrets"
    const val KEY = "gif_api_key"
    /** KLIPY's key is kept apart, so switching services keeps both. */
    const val KLIPY_KEY = "gif_api_key_klipy"

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun keyName(service: String) = if (service == "klipy") KLIPY_KEY else KEY
    fun apiKey(context: Context, service: String = "giphy"): String = prefs(context).getString(keyName(service), "").orEmpty().trim()
    fun setApiKey(context: Context, key: String, service: String = "giphy") { prefs(context).edit().putString(keyName(service), key.trim()).apply() }

    /** A random id made once; not tied to the person. */
    fun customerId(context: Context): String {
        val p = prefs(context)
        p.getString("gif_customer_id", null)?.let { return it }
        val id = UUID.randomUUID().toString()
        p.edit().putString("gif_customer_id", id).apply()
        return id
    }

    /** The provider to use, or null while GIFs are off or no key is saved (then nothing goes over the network). */
    fun provider(context: Context, enabled: Boolean, rating: String, lang: String, fetch: GifFetch = HttpGifFetch, service: String = "giphy"): GifProvider? {
        if (!enabled) return null
        val key = apiKey(context, service).ifBlank { return null }
        if (service == "klipy") {
            val country = java.util.Locale.getDefault().country.lowercase().ifBlank { "us" }
            return KlipyProvider(key, rating, country, customerId(context), fetch)
        }
        return GiphyProvider(key, rating, lang, fetch)
    }
}
