package org.iosclone.keyboard.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import org.iosclone.keyboard.layout.KanaFlick
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.theme.FlatLook
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 1.7.2: the Japanese flick keys. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class KanaAndSurfaceTest {
    private fun kana(more: org.iosclone.keyboard.settings.KeyboardPreferences.() -> Unit = {}) = TypingHarness {
        enabledLanguages = listOf(LanguageLayout.JAPANESE); activeLanguage = LanguageLayout.JAPANESE; jaMethod = "kana"; more()
    }

    /** Presses the key of [middle] and flicks: 0 tap, 1 left, 2 up, 3 right, 4 down. */
    private fun TypingHarness.flick(middle: String, way: Int) {
        val b = keyLabeled(middle).bounds
        val dx = when (way) { 1 -> -1f; 3 -> 1f; else -> 0f }; val dy = when (way) { 2 -> -1f; 4 -> 1f; else -> 0f }
        var t = 5000L
        fun ev(a: Int, k: Float) { keyboard.dispatchTouchEvent(MotionEvent.obtain(5000L, t, a, b.centerX() + dx * k, b.centerY() + dy * k, 0)); t += 12; idle(12) }
        ev(MotionEvent.ACTION_DOWN, 0f)
        for (i in 1..4) if (way > 0) ev(MotionEvent.ACTION_MOVE, i * 25f)
        ev(MotionEvent.ACTION_UP, if (way > 0) 100f else 0f); idle(40)
    }

    @Test fun flicksTypeKanaAndConvert() {
        val h = kana()
        // こんにちは
        h.flick("か", 4); h.flick("わ", 2); h.flick("な", 1); h.flick("た", 1); h.flick("は", 0)
        assertEquals("こんにちは", h.text)
        h.tapKey(h.keyOf(KeyType.RETURN)); h.settle()
        assertEquals("Return keeps the kana", "こんにちは", h.text)
    }

    @Test fun kanaBecomeKanji() {
        val h = kana()
        h.flick("な", 1); h.flick("は", 4)
        h.keyLabeled(KanaFlick.FORMS).let { h.tapKey(it) }   // ほ → ぼ
        h.flick("わ", 2)
        assertEquals("にぼん", h.text)
        h.keyOf(KeyType.DELETE).let { h.tapKey(it); h.tapKey(it) }
        h.flick("は", 4); h.flick("わ", 2)
        val end = System.currentTimeMillis() + 25_000
        while (!h.service.converterReadyForTest() && System.currentTimeMillis() < end) { Thread.sleep(20); h.idle(5) }
        h.settle(); h.idle(100)
        h.tapKey(h.keyOf(KeyType.SPACE)); h.settle()
        assertEquals("日本", h.text)
    }

    @Test fun formsGoAroundInACircle() {
        assertEquals('っ', KanaFlick.nextForm('つ')); assertEquals('づ', KanaFlick.nextForm('っ')); assertEquals('つ', KanaFlick.nextForm('づ'))
        assertEquals('ぱ', KanaFlick.nextForm('ば')); assertNull(KanaFlick.nextForm('ん'))
    }

    @Test fun everyKanaCanBeTyped() {
        val can = HashSet<Char>()
        for (row in KanaFlick.rows(false, false)) for (k in row) for (i in 0..4) KanaFlick.typed(k.label, i).singleOrNull()?.let { can += it }
        var more = can.toSet()
        while (more.isNotEmpty()) { more = more.mapNotNull { KanaFlick.nextForm(it) }.filter { it !in can }.toSet(); can += more }
        assertEquals("", ('ぁ'..'ん').filter { it !in can && it !in "ゐゑ" }.joinToString(""))
    }

    @Test fun romajiStaysTheDefault() {
        val h = TypingHarness { enabledLanguages = listOf(LanguageLayout.JAPANESE); activeLanguage = LanguageLayout.JAPANESE }
        assertFalse(h.keyboard.layout!!.isFlick)
    }

    @Test fun marksAndCursorKeys() {
        val h = kana()
        h.flick("あ", 0); h.tapKey(h.keyOf(KeyType.RETURN)); h.settle()
        h.flick("、", 1); h.settle()
        assertEquals("あ。", h.text)
        h.tapKey(h.keyLabeled(KanaFlick.LEFT)); h.settle()
        assertEquals(1, h.field.selectionStart)
    }

    private fun shot(h: TypingHarness, name: String) {
        h.settle()
        val dir = System.getProperty("showcase.dir") ?: return
        val v: View = h.root
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b)); File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun pictures() {
        shot(kana(), "kana")
        val h = kana(); val k = h.keyLabeled("な").bounds
        h.keyboard.dispatchTouchEvent(MotionEvent.obtain(1, 1, MotionEvent.ACTION_DOWN, k.centerX(), k.centerY(), 0)); h.idle(600)
        h.keyboard.dispatchTouchEvent(MotionEvent.obtain(1, 700, MotionEvent.ACTION_MOVE, k.centerX() - 80, k.centerY(), 0)); h.idle(20)
        shot(h, "kana_held")
        h.keyboard.dispatchTouchEvent(MotionEvent.obtain(1, 720, MotionEvent.ACTION_CANCEL, 0f, 0f, 0))
    }

    @Test fun surfaceGoesThereAndBack() {
        val h = TypingHarness { showCommaKey = true; writingToolsEnabled = false }
        val p = h.service.getSharedPreferences("ios_keyboard_prefs", 0)
        val before = p.all.toMap()
        assertTrue(FlatLook.toggle(h.service)); h.idle(300)
        for (dark in listOf(false, true)) shot(TypingHarness { themeMode = if (dark) org.iosclone.keyboard.theme.ThemeMode.DARK else org.iosclone.keyboard.theme.ThemeMode.LIGHT }, "surface_$dark")
        p.edit().apply { if (before["theme_mode"] == null) remove("theme_mode") }.commit()
        assertFalse(FlatLook.toggle(h.service))
        assertEquals(before, p.all.filterKeys { it != "surface_b" })
    }
}
