package org.iosclone.keyboard.ui

import android.content.Context
import android.media.AudioManager
import android.text.style.UnderlineSpan
import android.view.inputmethod.BaseInputConnection
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.audio.AudioHapticFeedback
import org.iosclone.keyboard.audio.SoundType
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.service.IOSInputMethodService
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.7.2: what people reported after 1.7.1 (issues 29, 31, 34 and 35). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-port-420dpi")
class ReportedFixesTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private fun viet(set: org.iosclone.keyboard.settings.KeyboardPreferences.() -> Unit = {}) =
        TypingHarness { enabledLanguages = listOf(LanguageLayout.VIETNAMESE); activeLanguage = LanguageLayout.VIETNAMESE; set() }

    @Test fun doubleSpaceMakesAPeriodAfterEveryVietnameseWord() {
        val h = viet(); h.forceCase = true
        h.type("chaof banj  "); assertTrue(h.text, h.text.endsWith("chào bạn. "))
        h.type("toois ddi  "); assertTrue(h.text, h.text.endsWith("đi. "))
    }

    @Test fun doubleSpaceMakesAPeriodInKorean() {
        val h = TypingHarness { enabledLanguages = listOf(LanguageLayout.KOREAN); activeLanguage = LanguageLayout.KOREAN }
        h.type("ㄴㅏ ㄴㅏ  "); assertEquals("나 나. ", h.text)
    }

    @Test fun doubleSpaceMakesAPeriodAfterATappedSuggestion() {
        val h = TypingHarness()
        h.type("thank yo"); h.tap(h.suggestions.first { it == "you" })
        assertEquals("Thank you ", h.text)
        h.type(" "); assertEquals("the space is there already", "Thank you ", h.text)
        h.type(" "); assertEquals("Thank you. ", h.text)
    }

    @Test fun doubleSpaceMakesAPeriodAfterAClosingMark() {
        val h = TypingHarness { autocorrectEnabled = false }
        h.type("ok (yes)  "); assertEquals("Ok (yes). ", h.text)
        h.type("sure!  "); assertEquals("Ok (yes). Sure!  ", h.text)
    }

    @Test fun spaceDeleteSpaceIsNoPeriod() {
        val h = TypingHarness { autocorrectEnabled = false }
        h.type("yes \b "); assertEquals("Yes ", h.text)
        h.type(" "); assertEquals("Yes. ", h.text)
    }

    private fun underlined(h: TypingHarness): Boolean {
        val t = h.field.text!!
        assertTrue("composing", BaseInputConnection.getComposingSpanEnd(t) > BaseInputConnection.getComposingSpanStart(t))
        return t.getSpans(0, t.length, UnderlineSpan::class.java).isNotEmpty()
    }

    @Test fun theUnderlineCanBeTurnedOff() {
        val on = viet(); on.type("chaof"); assertTrue(underlined(on))
        val off = viet { underlineComposing = false }; off.type("chaof"); assertFalse(underlined(off))
        off.type(" "); assertTrue(off.text, off.text.equals("chào ", true))
        assertEquals("nothing stays behind", 0, off.field.text!!.getSpans(0, off.text.length, android.text.style.BackgroundColorSpan::class.java).size)
    }

    @Test fun soundsFollowTheRinger() {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val fb = AudioHapticFeedback(ctx); fb.followSilentMode = true
        fb.onSampleLoaded(fb.standardSoundIdForTest())
        fun plays(mode: Int): Pair<Boolean, Boolean> {
            am.ringerMode = mode; fb.readRingerMode()
            val n = fb.playedForTest.size
            fb.playKeystrokeSound(SoundType.STANDARD, true, 80)
            return (fb.playedForTest.size > n) to fb.hapticAllowed()
        }
        assertEquals(true to true, plays(AudioManager.RINGER_MODE_NORMAL))
        assertEquals(false to true, plays(AudioManager.RINGER_MODE_VIBRATE))
        assertEquals(false to false, plays(AudioManager.RINGER_MODE_SILENT))
        fb.followSilentMode = false
        assertEquals(true to true, plays(AudioManager.RINGER_MODE_SILENT))
        fb.release()
    }

    @Test fun arabicHintsAreArabic() {
        fun hints(l: LanguageLayout) = KeyboardLayoutFactory.createLayout(l, KeyboardMode.LOWERCASE, symbolHints = true).rows.flatten().mapNotNull { it.secondaryLabel }
        val ar = hints(LanguageLayout.ARABIC)
        assertTrue("$ar", "؟" in ar && "؛" in ar && "?" !in ar && ";" !in ar)
        assertFalse("؛" in hints(LanguageLayout.QWERTY))
    }

    @Test fun aWarmPhoneSaysSo() {
        val h = TypingHarness()
        h.service.crossWindowBlurForTest = true
        h.service.onHeat(android.os.PowerManager.THERMAL_STATUS_MODERATE)
        assertEquals(IOSInputMethodService.BlurStatus.WARM, h.service.blurStatus())
    }
}
