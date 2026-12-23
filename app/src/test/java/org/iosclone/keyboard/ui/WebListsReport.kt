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
        val langs = (ImportedLayouts.specs.map { it.key to it.value.code } + MultiLanguageReport.LANGS.toList() + listOf(LanguageLayout.HINDI to "hi", LanguageLayout.PERSIAN to "fa"))
            .filter { it.second in codes }
        for ((l, c) in langs) println("WEB " + try { MultiLanguageReport.measure(l, c, 200) } catch (e: Exception) { "$c $e" })
    }
}

/** Every language with autocorrect of its own; -Dml.codes=… picks some. */
class WebListsReport1 : WebListsReport("en", "es", "fr", "de", "it", "nl", "pl", "sv", "no", "da")
class WebListsReport2 : WebListsReport("tr", "id", "ru", "uk", "ar", "fa", "ur", "tl", "pt", "he")
class WebListsReport3 : WebListsReport("bn", "hi", "ml", "si", "ta", "te", "af", "hy", "ka", "el")
class WebListsReport4 : WebListsReport("bg", "ca", "cs", "eo", "et", "eu", "fi", "gl", "hr", "hu")
class WebListsReport5 : WebListsReport("is", "kk", "lt", "lv", "mk", "ms", "ro", "sk", "sl", "sr")
class WebListsReport6 : WebListsReport("az", "be", "bs", "sq", "cy", "ga", "gd", "lb", "mt", "oc", "mn", "ky", "tg")
class WebListsReport7 : WebListsReport("tt", "uz", "ug", "ps", "sd", "gu", "mr", "ne", "pa", "or", "as", "kn")
class WebListsReport8 : WebListsReport("am", "ti", "sw", "ha", "ig", "yo", "so", "om", "rw", "mg", "ny", "sn")
class WebListsReport9 : WebListsReport("st", "tn", "ts", "xh", "zu", "jv", "su", "ceb", "ht", "mi", "sm")
