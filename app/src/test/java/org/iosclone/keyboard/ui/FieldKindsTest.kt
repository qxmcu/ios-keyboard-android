package org.iosclone.keyboard.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.InputType
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import org.iosclone.keyboard.codes.CodeBox
import org.iosclone.keyboard.codes.CodeNotificationService
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.NumberPad
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 1.7.0: predictions in search boxes, the number pad, and codes from notifications. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class FieldKindsTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    @Before fun clean() { ctx.getSharedPreferences("ios_keyboard_prefs", 0).edit().clear().commit(); CodeBox.clear() }
    @After fun forget() = CodeBox.clear()

    private val text = InputType.TYPE_CLASS_TEXT
    private val quiet = text or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS

    private fun words(h: TypingHarness) = h.suggestions.filter { it.isNotBlank() }

    // ---- search boxes

    @Test fun googleSearch_predictsAndCorrects_butLearnsNothing() {
        val h = TypingHarness(quiet, EditorInfo.IME_ACTION_SEARCH)
        assertTrue("words before typing: ${h.suggestions}", words(h).isNotEmpty())
        h.tapType("tomorow")
        assertTrue(h.suggestions.toString(), h.suggestions.any { it.equals("tomorrow", true) })
        h.tapType(" ")
        assertEquals("tomorrow ", h.text.lowercase())
        // One backspace brings the typed word back, and the next space leaves it alone.
        h.type("\b"); h.type(" ")
        assertEquals("tomorow ", h.text.lowercase())
        h.type("tomorow ")
        assertEquals("nothing was learned", "tomorow tomorrow ", h.text.lowercase())
    }

    @Test fun quietFields_offerWords_neverReplaceThem() {
        val h = TypingHarness(quiet, EditorInfo.IME_ACTION_DONE)
        h.tapType("tomorow")
        assertTrue(h.suggestions.toString(), h.suggestions.any { it.equals("tomorrow", true) })
        h.tapType(" ")
        assertEquals("tomorow ", h.text.lowercase())
        for (v in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) {
            val p = TypingHarness(quiet or v, EditorInfo.IME_ACTION_SEARCH)
            p.tapType("tomorow ")
            assertTrue(words(p).isEmpty()); assertEquals("tomorow ", p.text)
        }
    }

    /** Comment and chat boxes that ask for no suggestions still get fixes (iOS). */
    @Test fun quietMessageBoxes_correct() {
        for ((type, action) in listOf(quiet or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE to EditorInfo.IME_ACTION_NONE,
            quiet to EditorInfo.IME_ACTION_SEND, quiet or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE to EditorInfo.IME_ACTION_DONE)) {
            val h = TypingHarness(type, action)
            h.tapType("see you tomorow ")
            assertEquals("see you tomorrow ", h.text.lowercase())
        }
    }

    /** Some apps restart the box after every letter; the bar and autocorrect go on. */
    @Test fun boxRestartedAfterEveryLetter_stillPredictsAndCorrects() {
        val h = TypingHarness(text, EditorInfo.IME_ACTION_DONE); h.reportSelectionChanges()
        fun type(s: String) = s.forEach { c ->
            h.tapType("$c"); h.service.onStartInput(h.info, true); h.service.onStartInputView(h.info, true); h.idle(30)
        }
        type("see you tomorow")
        assertTrue(h.suggestions.toString(), h.suggestions.any { it.equals("tomorrow", true) })
        type(" "); assertEquals("see you tomorrow ", h.text.lowercase())
        h.type("\b"); assertEquals("undo still works", "see you tomorow", h.text.lowercase())
        // The app empties the box: nothing is left over.
        h.field.setText(""); h.service.onStartInput(h.info, true); h.service.onStartInputView(h.info, true); h.idle(30)
        type("helo "); assertEquals("hello ", h.text.lowercase())
    }

    @Test fun cursorPutAtTheEndOfAWord_goesOnWithIt() {
        val h = TypingHarness(text, EditorInfo.IME_ACTION_DONE)
        h.field.setText("see tomoro"); h.field.setSelection(10); h.settle()
        h.tapType("w ")
        assertEquals("see tomorrow ", h.text.lowercase())
    }

    @Test fun addressBar_offersWords_neverCorrects() {
        val h = TypingHarness(text or InputType.TYPE_TEXT_VARIATION_URI, EditorInfo.IME_ACTION_GO)
        h.tapType("weath")
        assertTrue(h.suggestions.toString(), h.suggestions.any { it.startsWith("weather", true) })
        h.tapType("re ")
        assertEquals("weathre ", h.text)
    }

    // ---- number pad

    private fun labels(h: TypingHarness) = h.keyboard.layout!!.rows.map { r -> r.map { it.label } }
    private val number = InputType.TYPE_CLASS_NUMBER

    @Test fun numberFields_getThePad() {
        val h = TypingHarness(number, EditorInfo.IME_ACTION_DONE)
        assertEquals(listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("", "0", "⌫"), listOf("ABC", "↵")), labels(h))
        h.tapType("2580"); h.tapKey(h.keyOf(KeyType.DELETE)); h.settle()
        assertEquals("258", h.text)
        // ABC goes to the letters, and their 123 key back to the pad.
        h.tapKey(h.keyOf(KeyType.SWITCH_ALPHA)); h.settle()
        assertEquals("q", labels(h)[0][0].lowercase())
        h.tapKey(h.keyOf(KeyType.SWITCH_NUMERIC)); h.settle()
        assertTrue(h.keyboard.layout!!.isPad)
    }

    @Test fun everyKindOfNumberField() {
        fun corner(type: Int) = NumberPad.rows(NumberPad.kindFor(type)!!, false).let { r -> r[3][0].label + "|" + r[4].drop(1).dropLast(1).joinToString("") { it.label } }
        assertEquals("|", corner(number or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
        assertEquals(".|", corner(number or InputType.TYPE_NUMBER_FLAG_DECIMAL))
        assertEquals("-|", corner(number or InputType.TYPE_NUMBER_FLAG_SIGNED))
        assertEquals(".|-", corner(number or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED))
        assertEquals("+|*#", corner(InputType.TYPE_CLASS_PHONE))
        assertEquals("/|-:", corner(InputType.TYPE_CLASS_DATETIME))
        assertNull(NumberPad.kindFor(text)); assertNull(NumberPad.kindFor(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        for (k in NumberPad.Kind.entries) for (short in listOf(true, false)) {
            val all = NumberPad.rows(k, short).flatten()
            for (d in 0..9) assertEquals(1, all.count { it.label == "$d" })
            for (t in listOf(KeyType.DELETE, KeyType.RETURN, KeyType.SWITCH_ALPHA)) assertEquals("$k $short $t", 1, all.count { it.keyType == t })
            if (short) assertTrue(NumberPad.rows(k, true).all { it.size == 4 })
        }
    }

    @Test fun pad_isAsTallAsTheKeyboard_andKeysLineUp() {
        val usual = TypingHarness(text).root.height
        for (type in listOf(number, InputType.TYPE_CLASS_PHONE, number or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED)) {
            val h = TypingHarness(type, EditorInfo.IME_ACTION_NEXT)
            assertEquals(usual.toFloat(), h.root.height.toFloat(), 2f)
            val rows = h.keyboard.layout!!.rows
            for (r in rows) { assertEquals(rows[0][0].bounds.left, r[0].bounds.left.takeIf { r[0].label.isNotEmpty() } ?: rows[0][0].bounds.left, 1f); assertEquals(rows[0][2].bounds.right, r.last().bounds.right, 1f) }
            assertEquals(rows[0][1].bounds.centerX(), rows[3][1].bounds.centerX(), 1f)
            assertTrue(rows[0][0].bounds.height() > 36f * h.root.resources.displayMetrics.density)
            assertTrue(rows.last().last().bounds.bottom <= h.keyboard.height)
            // The empty corner types nothing.
            val b = rows[3]
            assertTrue(h.keyboard.layout!!.findKeyAt(rows[0][0].bounds.centerX(), b[1].bounds.centerY()).let { it == null || it.label == b[0].label && b[0].label.isNotEmpty() })
        }
    }

    @Test @Config(qualifiers = "w852dp-h393dp-land-xxhdpi") fun pad_landscape_fits() {
        val h = TypingHarness(InputType.TYPE_CLASS_PHONE, EditorInfo.IME_ACTION_NEXT)
        assertEquals(4, h.keyboard.layout!!.rows.size)
        h.tapType("+12*#"); assertEquals("+12*#", h.text)
        for (k in h.keyboard.layout!!.rows.flatten().filter { it.label.isNotEmpty() }) assertTrue(k.bounds.bottom <= h.keyboard.height && k.bounds.right <= h.keyboard.width)
        shot(h, "pad_phone_land")
    }

    @Test fun pad_canBeSwitchedOff() {
        val h = TypingHarness(number) { numberPad = false }
        assertEquals(KeyboardMode.NUMERIC, h.keyboard.layout!!.mode); assertFalse(h.keyboard.layout!!.isPad)
    }

    // ---- codes

    private fun tapChip(h: TypingHarness) {
        val r = h.strip.pasteRectForTest()
        h.strip.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, r.centerX(), r.centerY(), 0))
        h.strip.dispatchTouchEvent(MotionEvent.obtain(0, 40, MotionEvent.ACTION_UP, r.centerX(), r.centerY(), 0))
        h.idle(50)
    }

    @Test fun codeArrives_isOffered_andTyped() {
        val h = TypingHarness(number, EditorInfo.IME_ACTION_DONE) { codesFromNotifications = true }
        assertNull(h.strip.pasteLabelForTest())
        CodeNotificationService.take("482913 is your login code"); h.idle(20)
        assertEquals("Paste code 482913", h.strip.pasteLabelForTest())
        shot(h, "pad_code")
        tapChip(h)
        assertEquals("482913", h.text)
        assertNull("offered once", h.strip.pasteLabelForTest()); assertNull(CodeBox.current())
    }

    @Test fun codes_onlyWhenSwitchedOn_andNeverForever() {
        val h = TypingHarness(number)
        CodeNotificationService.take("482913 is your login code"); h.idle(20)
        assertNull(h.strip.pasteLabelForTest())
        clean()
        val on = TypingHarness(text) { codesFromNotifications = true; clipboardAutoSuggest = false }
        CodeNotificationService.take("482913 is your login code"); on.idle(20)
        assertEquals("Paste code 482913", on.strip.pasteLabelForTest())
        on.idle(CodeBox.KEEP_MS + 1000)
        assertNull(on.strip.pasteLabelForTest())
    }

    @Test fun notificationText_isRead_fromEveryStyle() {
        fun n(f: (android.app.Notification.Builder) -> Unit) = android.app.Notification.Builder(ctx, "c").setSmallIcon(1).also(f).build()
        assertEquals("Bank\n482913 is your code", CodeNotificationService.textOf(n { it.setContentTitle("Bank").setContentText("482913 is your code") }))
        assertTrue(CodeNotificationService.textOf(n { it.setContentText("short").setStyle(android.app.Notification.BigTextStyle().bigText("Your code is 482913")) }).contains("482913"))
        assertTrue(CodeNotificationService.textOf(n { it.setStyle(android.app.Notification.MessagingStyle("me").addMessage("Your code is 482913", 1, "Bank")) }).contains("482913"))
    }

    // ---- pictures (only with -Dshowcase.dir)

    private fun shot(h: TypingHarness, name: String) {
        val dir = System.getProperty("showcase.dir") ?: return
        val b = Bitmap.createBitmap(h.root.width, h.root.height, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(if (name.contains("dark")) 0xFF000000.toInt() else 0xFFF2F2F7.toInt()) }.also { h.root.draw(it) }
        java.io.File(dir, "$name.png").apply { parentFile?.mkdirs() }.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun pictures() {
        shot(TypingHarness(number, EditorInfo.IME_ACTION_DONE), "pad_number")
        shot(TypingHarness(InputType.TYPE_CLASS_PHONE, EditorInfo.IME_ACTION_NEXT), "pad_phone")
        shot(TypingHarness(number or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED, EditorInfo.IME_ACTION_SEARCH) { themeMode = org.iosclone.keyboard.theme.ThemeMode.DARK }, "pad_decimal_dark")
    }
}
