package pub.tushflix.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerLifecycleTest {

    @Test
    fun finishingReleasesAtOnce() {
        assertTrue(shouldRelease(stoppedForMs = 0, finishing = true))
    }

    @Test
    fun stoppedUnder60sKeepsPlayer() {
        assertFalse(shouldRelease(stoppedForMs = 59_999, finishing = false))
    }

    @Test
    fun stopped60sReleases() {
        assertTrue(shouldRelease(stoppedForMs = 60_000, finishing = false))
    }

    @Test
    fun retryDelayDoublesThenCaps() {
        assertEquals(listOf(1000L, 2000L, 4000L, 8000L, 10000L), (0..4).map { retryDelayMs(it) })
        assertEquals(10_000L, retryDelayMs(30))
    }

    @Test
    fun rememberedPositionIsPassedToSetMediaItem() {
        assertEquals(75_000L, startPositionFor(75_000L))
        assertEquals(androidx.media3.common.C.TIME_UNSET, startPositionFor(null))
    }

    @Test
    fun resumeFollowsTheIntentAtStop() {
        assertTrue(shouldResumeAfterStop(true))
        assertFalse(shouldResumeAfterStop(false))
        assertTrue(shouldResumeAfterStop(null))
    }

    @Test
    fun negativeAttemptUsesBaseDelay() {
        assertEquals(1000L, retryDelayMs(-1))
    }
}
