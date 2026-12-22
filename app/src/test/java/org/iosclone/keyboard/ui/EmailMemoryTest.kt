package org.iosclone.keyboard.ui

import android.view.inputmethod.EditorInfo
import org.iosclone.keyboard.layout.KeyboardMode
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The keyboard learns your email addresses and offers them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmailMemoryTest {

    private fun typeAddressTwice(h: TypingHarness) {
        h.ic.commitText("john.doe@example.com", 1)
        h.tapKey(h.keyOf(org.iosclone.keyboard.layout.KeyType.SPACE))
        h.ic.commitText("john.doe@example.com", 1)
        h.tapKey(h.keyOf(org.iosclone.keyboard.layout.KeyType.SPACE))
        h.settle()
    }

    @Test fun learnedAddressIsOfferedInEmailFields() {
        val h = TypingHarness { autocorrectEnabled = true }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        typeAddressTwice(h)
        assertEquals(listOf("john.doe@example.com"), h.service.emailMemoryForTest().known())

        // An email field: type "jo" and the address shows; tapping it fills the field.
        val email = TypingHarness(EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        email.service.onModeChange(KeyboardMode.LOWERCASE); email.settle()
        email.tapType("jo"); email.settle()
        assertTrue(email.suggestions.toString(), "john.doe@example.com" in email.suggestions)
        val st = email.strip
        val slot = email.suggestions.indexOf("john.doe@example.com")
        val x = st.width * (slot * 2 + 1) / 6f
        st.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, x, st.height / 2f, 0))
        st.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 40, android.view.MotionEvent.ACTION_UP, x, st.height / 2f, 0))
        email.idle(50)
        assertEquals("john.doe@example.com", email.text)
    }

    @Test fun onceIsNotEnoughAndIncognitoLearnsNothing() {
        val h = TypingHarness { incognitoMode = true }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        typeAddressTwice(h)
        assertTrue(h.service.emailMemoryForTest().known(minCount = 1).isEmpty())

        val once = TypingHarness { incognitoMode = false }
        once.ic.commitText("ana@site.org", 1)
        once.tapKey(once.keyOf(org.iosclone.keyboard.layout.KeyType.SPACE)); once.settle()
        assertTrue(once.service.emailMemoryForTest().known().isEmpty())
        assertEquals(listOf("ana@site.org"), once.service.emailMemoryForTest().known(minCount = 1))
    }

    @Test fun addressesAreNeverAutocorrected() {
        val h = TypingHarness { autocorrectEnabled = true }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        h.tapType("foo@bar.co "); h.settle()
        assertEquals("foo@bar.co ", h.text)
    }

    @Test fun knownAddressIsSuggestedInText() {
        val h = TypingHarness()
        h.service.emailMemoryForTest().add("maria.lopez@mail.com")
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        h.tapType("mari"); h.settle()
        assertEquals("maria.lopez@mail.com", h.suggestions[2])
    }
}
