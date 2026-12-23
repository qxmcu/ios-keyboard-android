package org.iosclone.keyboard.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Every keyboard (all languages) on every page: keys fit on the keyboard, none overlap, each
 * page has space / delete / return, and on the letter page every key types when tapped.
 * Pictures of every page go to -Dshowcase.dir when it is set.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
abstract class AllLayouts(private val part: Int) {
    private val modes = listOf(KeyboardMode.LOWERCASE, KeyboardMode.UPPERCASE, KeyboardMode.NUMERIC, KeyboardMode.SYMBOL)
    /** Keyboards that compose (the field holds the result, not the key's own label). */
    private val composing = setOf(LanguageLayout.KOREAN, LanguageLayout.JAPANESE, LanguageLayout.CHINESE_PINYIN, LanguageLayout.VIETNAMESE)

    @Test fun everyLayoutEveryPage() {
        val dir = System.getProperty("showcase.dir")?.let { File(it, "all").apply { mkdirs() } }
        val problems = ArrayList<String>()
        for (lang in LanguageLayout.values().filter { it.ordinal % 4 == part }) {
            val h = TypingHarness { enabledLanguages = listOf(lang); activeLanguage = lang; autocorrectEnabled = false }
            for (mode in modes) {
                h.service.onModeChange(mode); h.settle()
                val kv = h.keyboard
                val l = kv.layout ?: run { problems += "$lang $mode: no layout"; null } ?: continue
                val keys = l.rows.flatten()
                val area = RectF(0f, 0f, kv.width.toFloat(), kv.height.toFloat())
                for (t in listOf(KeyType.SPACE, KeyType.DELETE, KeyType.RETURN))
                    if (keys.none { it.keyType == t }) problems += "$lang $mode: no $t"
                for (k in keys) {
                    val b = k.bounds
                    if (b.width() < 8f || b.height() < 8f) problems += "$lang $mode: key '${k.label}' too small $b"
                    if (b.left < area.left - 1 || b.right > area.right + 1 || b.top < area.top - 1 || b.bottom > area.bottom + 1) problems += "$lang $mode: key '${k.label}' off the keyboard $b"
                    if (k.keyType == KeyType.CHARACTER && k.label.isBlank() && k.code != 0x200C) problems += "$lang $mode: blank key"
                }
                for (i in keys.indices) for (j in i + 1 until keys.size) {
                    val a = keys[i].bounds; val b = keys[j].bounds
                    val w = minOf(a.right, b.right) - maxOf(a.left, b.left); val ht = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
                    if (w > 1f && ht > 1f) problems += "$lang $mode: '${keys[i].label}' overlaps '${keys[j].label}'"
                }
                dir?.let { d ->
                    val v = h.root
                    val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
                    File(d, "${lang.name.lowercase()}_${mode.name.lowercase()}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
            // Letter page: tap every key once; it must type (non-composing keyboards: exactly its label).
            h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
            val letters = h.keyboard.layout!!.rows.flatten().filter { it.keyType == KeyType.CHARACTER }.map { it.label }
            for (label in letters) {
                val k = h.keyboard.layout!!.rows.flatten().firstOrNull { it.keyType == KeyType.CHARACTER && it.label.equals(label, true) }
                if (k == null) { problems += "$lang: key '$label' gone after typing"; continue }
                val before = h.text
                h.tapKey(k)
                val after = h.text
                if (lang in composing) { if (after == before) problems += "$lang: '$label' typed nothing" }
                else if (!after.endsWith(k.label) && !after.lowercase().endsWith(k.label.lowercase())) problems += "$lang: '${k.label}' typed '${after.takeLast(3)}'"
                if (h.keyboard.layout!!.mode != KeyboardMode.LOWERCASE) { h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle() }
            }
        }
        assertTrue(problems.take(80).joinToString("\n") + "\n(${problems.size} problems)", problems.isEmpty())
    }
}

class AllLayoutsTest : AllLayouts(0)
class AllLayoutsTest2 : AllLayouts(1)
class AllLayoutsTest3 : AllLayouts(2)
class AllLayoutsTest4 : AllLayouts(3)
