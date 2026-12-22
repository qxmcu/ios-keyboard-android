package org.iosclone.keyboard.ui

import android.view.MotionEvent
import android.view.View
import org.iosclone.keyboard.layout.ButtonDrop
import org.iosclone.keyboard.layout.ButtonSpots
import org.iosclone.keyboard.layout.KeyDefinition
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.ui.dropped
import org.iosclone.keyboard.settings.ui.previewLayout
import org.iosclone.keyboard.view.IOSKeyboardView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 1.7.0 Move Buttons: comma, period, emoji, mic, globe, 123, space and return go where the user drops them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class MoveButtonsTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    @Before fun clean() { ctx.getSharedPreferences("ios_keyboard_prefs", 0).edit().clear().commit() }

    private fun ids(row: List<KeyDefinition>) = row.map { it.slotId ?: it.label }

    private fun harness(spots: String, setup: KeyboardPreferences.() -> Unit = {}) = TypingHarness {
        showCommaKey = true; showPeriodKey = true; setup(); buttonSpots = ButtonSpots.parse(spots)
    }.also { it.service.onModeChange(KeyboardMode.LOWERCASE); it.settle() }

    @Test fun untouched_isTheStandardRow() {
        val l = harness("").keyboard.layout!!
        assertEquals(listOf("123", "comma", "space", "period", "return"), ids(l.rows.last()))
        assertEquals(0, l.barLeftSlot); assertEquals(4, l.barMicSlot); assertTrue(l.barKeys.isEmpty())
        assertFalse(ctx.getSharedPreferences("ios_keyboard_prefs", 0).contains("button_spots"))
    }

    @Test fun bottomRow_anyOrder_onEveryPage() {
        val h = harness("order=return,comma,space,period,emoji,123")
        assertEquals(listOf("return", "comma", "space", "period", "123"), ids(h.keyboard.layout!!.rows.last()))
        h.service.onModeChange(KeyboardMode.NUMERIC); h.settle()
        assertEquals(listOf("return", "space", "period", "123"), ids(h.keyboard.layout!!.rows.last()))
    }

    @Test fun commaBetweenLetters_types_andLettersKeepTheirWidth() {
        val before = harness("").keyboard.layout!!.rows[0][0].bounds.width()
        clean()
        val h = harness("comma=u1:8")
        val l = h.keyboard.layout!!
        assertEquals("⇧ z x c v b n m comma ⌫".split(" "), ids(l.rows[2]))
        assertFalse("comma" in ids(l.rows.last()))
        assertEquals("the rows above stay as they are", before, l.rows[0][0].bounds.width(), 0.5f)
        h.tapType("hi"); h.tapKey(l.rows[2].first { it.slotId == "comma" }); h.settle()
        assertTrue(h.text, h.text.trim().endsWith(","))
        // Number page: comma has its own key there; nothing is lost or doubled.
        h.service.onModeChange(KeyboardMode.NUMERIC); h.settle()
        assertEquals(1, h.keyboard.layout!!.rows.flatten().count { it.label == "," })
    }

    @Test fun barButtons_swapSides_andTakeComma() {
        val h = harness("emoji=b4;mic=b0;comma=b2")
        val l = h.keyboard.layout!!
        assertTrue(l.barLeftKeyDefinition.bounds.centerX() > h.keyboard.width * 0.8f)
        assertTrue(l.dictationKeyDefinition.bounds.centerX() < h.keyboard.width * 0.2f)
        val comma = l.barKeys.single().second
        assertEquals(h.keyboard.width / 2f, comma.bounds.centerX(), 2f)
        assertTrue(l.findKeyAt(comma.bounds.centerX(), comma.bounds.centerY()) === comma)
        h.tapType("hi"); h.tapKey(comma); h.settle()
        assertTrue(h.text, h.text.trim().endsWith(","))
        // No bar any more: everything comes back to the row, nothing disappears.
        val off = harness("emoji=b4;mic=b0;comma=b2") { keysBelowKeyboard = false }.keyboard.layout!!
        assertEquals(listOf("123", "emoji", "mic", "comma", "space", "period", "return"), ids(off.rows.last()))
    }

    @Test fun emojiAndMic_leaveTheBar() {
        val l = harness("emoji=row;mic=u3:10").keyboard.layout!!
        assertTrue("emoji" in ids(l.rows.last())); assertEquals(null, l.barLeftKey)
        assertEquals("mic", l.rows[0].last().slotId); assertFalse(l.barShowsMic)
    }

    @Test fun theEmojiSwitchStillDecides() {
        val p = KeyboardPreferences(ctx)
        p.buttonSpots = ButtonSpots.parse("emoji=row;comma=b2")
        p.emojiKeyInRow = false
        assertEquals("comma=b2", p.buttonSpots.toString())
    }

    /** Every combination of switches × many places: each button is there exactly once and inside the keyboard. */
    @Test fun nothingLostOrOffScreen() {
        val spots = listOf("", "comma=u1:0;period=u1:99", "comma=b0;period=b0;emoji=b0;mic=b0;globe=b0", "emoji=u3:0;mic=u2:4;globe=u1:3;comma=u2:4;period=row",
            "order=space,return,123,mic,comma,period,emoji,globe;emoji=row;mic=row;globe=row")
        for (s in spots) for (below in listOf(true, false)) for (multi in listOf(true, false)) for (inRow in listOf(true, false)) for (lang in listOf(LanguageLayout.QWERTY, LanguageLayout.ARABIC, LanguageLayout.THAI)) {
            clean()
            val p = KeyboardPreferences(ctx)
            p.showCommaKey = true; p.showPeriodKey = true; p.keysBelowKeyboard = below; p.emojiKeyInRow = inRow
            p.enabledLanguages = if (multi) listOf(lang, LanguageLayout.SPANISH) else listOf(lang)
            p.activeLanguage = lang
            fun all(v: String) = previewLayout(p, ButtonSpots.parse(v)).let { l ->
                l.measure(1179f, 800f, 3f)
                val keys = l.rows.flatten() + l.barKeys.map { it.second } + listOfNotNull(l.barLeftKeyDefinition.takeIf { l.barLeftKey != null }, l.dictationKeyDefinition.takeIf { l.barShowsMic })
                for (k in keys) assertTrue("$s $below $multi $lang ${k.label} ${k.bounds}", k.bounds.width() > 20f && k.bounds.left >= -1f && k.bounds.right <= 1180f)
                val bar = keys.filter { it.bounds.top >= l.barArea.top && !l.barArea.isEmpty }.map { it.bounds.centerX() }
                assertEquals("$s: two buttons in one place", bar.size, bar.distinct().size)
                keys.mapNotNull { it.slotId }.sorted()
            }
            assertEquals("$s below=$below multi=$multi inRow=$inRow $lang", all(""), all(s))
        }
    }

    @Test fun savedValues_roundTrip_andJunkIsIgnored() {
        val s = ButtonSpots().move("comma", ButtonDrop.Letters(1, 7, null)).move("return", ButtonDrop.Row(null, "123")).move("mic", ButtonDrop.Bar(1))
        assertEquals(s, ButtonSpots.parse(s.toString()))
        assertEquals("return", s.order.first())
        assertTrue(ButtonSpots.parse("space=b1;x=row;comma=zz;;=;order=").isStandard)
        assertEquals("too wide for the letters", ButtonSpots(), ButtonSpots().move("space", ButtonDrop.Bar(1)))
    }

    private fun editor(p: KeyboardPreferences): IOSKeyboardView = IOSKeyboardView(ctx).apply {
        previewMode = true; preferences = p
        fun show() {
            layout = previewLayout(p)
            val w = (393 * resources.displayMetrics.density).toInt()
            measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            layout(0, 0, w, measuredHeight)
        }
        onButtonMove = { id, drop -> p.buttonSpots = dropped(p.buttonSpots, layout, id, drop); show() }
        show()
    }

    private fun IOSKeyboardView.drag(fx: Float, fy: Float, tx: Float, ty: Float) {
        dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, fx, fy, 0))
        dispatchTouchEvent(MotionEvent.obtain(0, 40, MotionEvent.ACTION_MOVE, tx, ty, 0))
        draw(android.graphics.Canvas(android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)))
        dispatchTouchEvent(MotionEvent.obtain(0, 80, MotionEvent.ACTION_UP, tx, ty, 0))
    }

    @Test fun dragging_inTheEditor() {
        val p = KeyboardPreferences(ctx).apply { showCommaKey = true }
        val kv = editor(p)
        fun key(id: String) = kv.layout!!.rows.flatten().first { (it.slotId ?: it.label) == id }.bounds
        // Comma: to the right of the space bar.
        var c = key("comma")
        kv.drag(c.centerX(), c.centerY(), key("return").left - 4f, c.centerY())
        assertEquals(listOf("123", "space", "comma", "return"), ids(kv.layout!!.rows.last()))
        // Comma: between n and m.
        c = key("comma")
        kv.drag(c.centerX(), c.centerY(), key("m").left - 4f, key("m").centerY())
        assertEquals("⇧ z x c v b n comma m ⌫".split(" "), ids(kv.layout!!.rows[2]))
        // Emoji: from the bar into the row, before the space bar.
        val e = kv.layout!!.barEmojiKeyDefinition.bounds
        kv.drag(e.centerX(), e.centerY(), key("space").left - 4f, key("space").centerY())
        assertEquals(listOf("123", "emoji", "space", "return"), ids(kv.layout!!.rows.last()))
        // …and into the mic's place: the mic moves next door.
        val em = key("emoji"); val m = kv.layout!!.dictationKeyDefinition.bounds.centerX(); val y = kv.layout!!.dictationKeyDefinition.bounds.centerY()
        kv.drag(em.centerX(), em.centerY(), m, y)
        assertEquals(4, kv.layout!!.barLeftSlot); assertEquals(3, kv.layout!!.barMicSlot)
        // Letters can't be dragged here; a drop on itself changes nothing.
        val before = p.buttonSpots
        kv.drag(key("q").centerX(), key("q").centerY(), key("p").centerX(), key("p").centerY())
        c = key("comma"); kv.drag(c.centerX(), c.centerY(), c.centerX() + 3f, c.centerY())
        assertEquals(before, p.buttonSpots)
    }
}
