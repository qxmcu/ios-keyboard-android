package org.iosclone.keyboard.ui

import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Capitals at the start of a sentence, and no stock names offered as the first word. */
class LanguageCapitalsTest {
    @Test fun everyLanguageWritesItsOwnCapitals() {
        assertEquals("ეს", LanguageLayout.GEORGIAN.capital("ეს"))
        assertEquals("ეს", LanguageLayout.GEORGIAN.capitals("ეს"))
        assertEquals("İyi", LanguageLayout.TURKISH.capital("iyi"))
        assertEquals("Işık", LanguageLayout.TURKISH.capital("ışık"))
        assertEquals("İYİ", LanguageLayout.TURKISH.capitals("iyi"))
        assertEquals("Iyi", LanguageLayout.QWERTY.capital("iyi"))
        assertEquals("Žena", LanguageLayout.CZECH.capital("žena"))
        assertEquals("", LanguageLayout.CZECH.capital(""))
    }

    @Test fun noStockNamesAsTheFirstWord() {
        val names = setOf("tom", "tomek", "tomas", "toms", "tomi", "том", "توم", "تام", "ٹام", "টম", "תום", "ტომი", "டாம்", "టామ్", "mary")
        val files = File(System.getProperty("packs.dir"), "dictionaries").listFiles { f -> f.name.endsWith("_ngrams.txt") }!!
        assertTrue(files.size > 40)
        for (f in files) {
            val first = f.useLines { l -> l.firstOrNull { it.startsWith("<s>\t") } } ?: continue
            val words = first.substringAfter('\t').split(' ').map { it.substringBeforeLast(':') }
            assertTrue("${f.name}: $words", words.none { it in names })
        }
    }
}
