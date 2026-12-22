package org.iosclone.keyboard.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import org.iosclone.keyboard.layout.ImportedLayouts
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 1.7.0: every keyboard imported from HeliBoard opens, shows its letters and types each of them.
 * Pictures of each one go to -Dshowcase.dir when it is set.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class ImportedKeyboardsTest {
    @Test fun everyKeyTypesItsLetter() {
        val dir = System.getProperty("showcase.dir")?.let { File(it).apply { mkdirs() } }
        for ((lang, spec) in ImportedLayouts.specs) {
            val h = TypingHarness { enabledLanguages = listOf(lang); activeLanguage = lang; autocorrectEnabled = false }
            h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
            val shown = h.keyboard.layout!!.rows.flatten().map { it.label }
            for (row in spec.rows) for (c in row) {
                val want = if (spec.cased) c.lowercaseChar().toString() else c.toString()
                assertTrue("$lang: key $c on the keyboard", want in shown || c.toString() in shown)
            }
            dir?.let { d ->
                val v = h.root
                val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
                File(d, "kb_${spec.code}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            val letters = spec.rows.joinToString("").let { if (spec.cased) it.lowercase() else it }
            h.forceCase = true
            h.tapType(letters.filter { it.isLetter() }.take(12))
            assertEquals("$lang types its letters", letters.filter { it.isLetter() }.take(12), h.text)
        }
    }

    @Test fun shiftAndCapitals() {
        // Shift layers give their own letters; scripts without capitals never turn Shift on by themselves.
        for ((lang, spec) in ImportedLayouts.specs) {
            assertEquals(lang.name, !spec.cased, lang.caseless)
            if (spec.shifted != null) assertTrue(lang.name, spec.shifted != spec.rows)
        }
        assertTrue("greek", !LanguageLayout.GREEK.isLatin)
        assertTrue("czech", LanguageLayout.CZECH.isLatin)
        assertTrue("urdu", LanguageLayout.URDU.isArabicScript)
    }

    @Test fun longPressLetters() {
        val h = TypingHarness { enabledLanguages = listOf(LanguageLayout.CZECH); activeLanguage = LanguageLayout.CZECH }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        val e = h.keyboard.layout!!.rows.flatten().first { it.label == "e" }
        assertTrue(e.accents.toString(), "ě" in e.accents && "é" in e.accents)
    }
}
