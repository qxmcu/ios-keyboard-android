package org.iosclone.keyboard.ui

import org.iosclone.keyboard.layout.ImportedLayouts
import org.iosclone.keyboard.layout.LanguageLayout
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.7.1: [MultiLanguageReport]'s numbers for the languages of tools/build_text_lists.py (-Dml.report=true). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
abstract class WebListsReport(private vararg val codes: String) {
    @Test fun report() {
        Assume.assumeTrue(System.getProperty("ml.report") == "true")
        val langs = (ImportedLayouts.specs.map { it.key to it.value.code } + listOf(LanguageLayout.ARABIC to "ar", LanguageLayout.HINDI to "hi"))
            .filter { it.second in codes }
        for ((l, c) in langs) println("WEB " + try { MultiLanguageReport.measure(l, c, 200) } catch (e: Exception) { "$c $e" })
    }
}

class WebListsReport2 : WebListsReport("ur", "tl")
class WebListsReport3 : WebListsReport("bn", "hi", "ml")
class WebListsReport4 : WebListsReport("si", "ta", "te")
class WebListsReport1 : WebListsReport("af", "hy", "ka")
class WebListsReport5 : WebListsReport("ar", "el")
