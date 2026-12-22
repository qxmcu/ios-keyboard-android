package org.iosclone.keyboard.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.dictionary.ImportedDictionaries
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.7.0 Word Lists: every format, the preview's counts, add or replace, the editor. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WordListImportTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val lang = LanguageLayout.HINDI

    @Test fun plainListWithSkippedLines() {
        val p = ImportedDictionaries.parse("hello\n\n# comment\nworld 300\n12345\n${"x".repeat(60)}\n".toByteArray())
        assertEquals("text", p.format)
        assertEquals(listOf("hello", "world"), p.words.keys.toList())
        assertEquals(1, p.skipped["empty"]); assertEquals(1, p.skipped["comment"])
        assertEquals(1, p.skipped["not letters"]); assertEquals(1, p.skipped["too long"])
    }

    @Test fun csvSkipsItsHeader() {
        val p = ImportedDictionaries.parse("word,count\nnamaste,40\nshukriya,12\n".toByteArray())
        assertEquals("csv", p.format)
        assertEquals(listOf("namaste", "shukriya"), p.words.keys.toList())
        assertEquals(40, p.words["namaste"])
        // No header: the first line is a word.
        assertEquals(listOf("alpha", "beta"), ImportedDictionaries.parse("alpha,5\nbeta,3\n".toByteArray()).words.keys.toList())
    }

    @Test fun androidDictionaryFormat() {
        val p = ImportedDictionaries.parse("dictionary=main:en,locale=en\n word=zorb,f=200,flags=\n word=nah,f=10,not_a_word=true\n".toByteArray())
        assertEquals(listOf("zorb"), p.words.keys.toList())
        assertEquals(200, p.words["zorb"])
    }

    @Test fun gboardZipGivesWordsAndShortcuts() {
        val bytes = java.io.ByteArrayOutputStream().also { bo ->
            java.util.zip.ZipOutputStream(bo).use { z ->
                z.putNextEntry(java.util.zip.ZipEntry("dictionary.txt"))
                z.write("# Gboard Dictionary version:1\nGCIFALI\tgc\ten-US\nzorbly\t\ten-US\n".toByteArray())
                z.closeEntry()
            }
        }.toByteArray()
        val p = ImportedDictionaries.parse(bytes)
        assertEquals("gboard", p.format)
        assertEquals(listOf("gcifali", "zorbly"), p.words.keys.toList())
        assertEquals(listOf("gc" to "GCIFALI"), p.shortcuts)
    }

    @Test fun keyboardsOwnJson() {
        val p = ImportedDictionaries.parse("""{"version":2,"user_words":[{"word":"Blorp","freq":9,"lang":"QWERTY"},{"word":"123","freq":2}]}""".toByteArray())
        assertEquals("json", p.format)
        assertEquals(listOf("blorp"), p.words.keys.toList())
    }

    @Test fun addToListOrReplaceAndEdit() {
        ImportedDictionaries.delete(ctx, lang)
        ImportedDictionaries.save(ctx, lang, ImportedDictionaries.parse("one\ntwo\n".toByteArray()).words, merge = false)
        assertEquals(setOf("one", "two"), ImportedDictionaries.wordList(ctx, lang).toSet())
        ImportedDictionaries.save(ctx, lang, ImportedDictionaries.parse("two 250\nthree\n".toByteArray()).words, merge = true)
        assertEquals(setOf("one", "two", "three"), ImportedDictionaries.wordList(ctx, lang).toSet())
        assertEquals("the higher count wins", "two", ImportedDictionaries.wordList(ctx, lang).first())
        ImportedDictionaries.save(ctx, lang, ImportedDictionaries.parse("four\n".toByteArray()).words, merge = false)
        assertEquals(listOf("four"), ImportedDictionaries.wordList(ctx, lang))
        assertTrue(ImportedDictionaries.addWord(ctx, lang, "Five"))
        assertFalse(ImportedDictionaries.addWord(ctx, lang, "42"))
        ImportedDictionaries.removeWord(ctx, lang, "four")
        assertEquals(listOf("five"), ImportedDictionaries.wordList(ctx, lang))
        assertEquals("five\n", ImportedDictionaries.exportText(ctx, lang))
        ImportedDictionaries.removeWord(ctx, lang, "five")
        assertFalse("an emptied list is removed", ImportedDictionaries.has(ctx, lang))
    }

    @Test fun previewSaysWhatHappens() {
        val p = ImportedDictionaries.parse("hello\n\nworld\n".toByteArray())
        var added = false; var replaced = false
        val spec = org.iosclone.keyboard.settings.ui.importPreview(p, 1, lang, hasList = true, onAdd = { added = true }, onReplace = { replaced = true })
        assertTrue(spec.message!!.contains("hello, world"))
        assertEquals("Add to Your List", spec.confirmText); assertEquals("Replace Your List", spec.neutralText)
        spec.onConfirm(""); spec.onNeutral()
        assertTrue(added && replaced)
        assertEquals("Import", org.iosclone.keyboard.settings.ui.importPreview(p, 1, lang, false, {}, {}).confirmText)
    }
}
