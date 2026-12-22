package org.iosclone.keyboard.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.audio.AudioHapticFeedback
import org.iosclone.keyboard.audio.SoundType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.7.0: the first key after the keyboard opens clicks even while the sound is still loading. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FirstKeySoundTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private var now = 1_000L
    private fun feedback() = AudioHapticFeedback(ctx) { now }

    @Test fun playBeforeLoadPlaysOnceLoaded() {
        val fb = feedback()
        val id = fb.standardSoundIdForTest()
        assertTrue("click sample requested", id != 0)
        fb.playKeystrokeSound(SoundType.STANDARD, true, 80)
        assertEquals("nothing played before the sample loaded", 0, fb.playedForTest.size)
        now += 120
        fb.onSampleLoaded(id)
        assertEquals(listOf(id to 0.8f), fb.playedForTest.toList())
        // Only once.
        fb.onSampleLoaded(id)
        assertEquals(1, fb.playedForTest.size)
    }

    @Test fun staleClickIsDropped() {
        val fb = feedback()
        val id = fb.standardSoundIdForTest()
        fb.playKeystrokeSound(SoundType.STANDARD, true, 80)
        now += 400
        fb.onSampleLoaded(id)
        assertEquals("a click older than 250 ms never plays", 0, fb.playedForTest.size)
    }

    @Test fun loadedClickPlaysAtOnce() {
        val fb = feedback()
        val id = fb.standardSoundIdForTest()
        fb.onSampleLoaded(id)
        fb.playKeystrokeSound(SoundType.STANDARD, true, 50)
        assertEquals(listOf(id to 0.5f), fb.playedForTest.toList())
    }

    @Test fun warmUpIsInaudibleAndRateLimited() {
        val fb = feedback()
        val id = fb.standardSoundIdForTest()
        fb.warmUp()
        assertEquals("not loaded yet: nothing", 0, fb.playedForTest.size)
        fb.onSampleLoaded(id)
        fb.warmUp()
        assertEquals(listOf(id to 0.001f), fb.playedForTest.toList())
        now += 500
        fb.warmUp()
        assertEquals("at most once every 2 s", 1, fb.playedForTest.size)
        now += 2_000
        fb.warmUp()
        assertEquals(2, fb.playedForTest.size)
    }

    @Test fun soundOffPlaysNothing() {
        val fb = feedback()
        fb.onSampleLoaded(fb.standardSoundIdForTest())
        fb.playKeystrokeSound(SoundType.STANDARD, false, 80)
        fb.playKeystrokeSound(SoundType.STANDARD, true, 0)
        assertEquals(0, fb.playedForTest.size)
    }
}
