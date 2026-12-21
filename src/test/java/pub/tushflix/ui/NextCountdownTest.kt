package pub.tushflix.ui

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pub.tushflix.model.Episode
import pub.tushflix.model.FileQuality
import pub.tushflix.model.Item
import pub.tushflix.model.Season
import pub.tushflix.model.StreamUrls

class NextCountdownTest {

    private var now = 1_000L
    private val countdown = NextCountdown { now }
    private val next = PickedMedia(Episode(id = 12, number = 2), Season(number = 1))

    private fun counting() = countdown.apply { ended(next) }

    @Test
    fun countsFifteenToOneAndStartsOnceAtZero() {
        counting()
        val seen = mutableListOf<Int>()
        var started: PickedMedia? = null
        while (started == null) {
            seen += countdown.secondsLeft()
            now += countdown.msToNextSecond()
            started = countdown.tick()
        }
        assertEquals((15 downTo 1).toList(), seen)
        assertEquals(COUNTDOWN_MS, now - 1_000L)
        assertEquals(next, started)
        assertNull(countdown.tick())
        assertNull(countdown.start())
        assertFalse(countdown.active)
    }

    @Test
    fun aKeyStopsAndASecondOkStarts() {
        counting()
        assertEquals(CountdownKey.STOPPED, countdown.press(KeyEvent.KEYCODE_DPAD_CENTER))
        now += COUNTDOWN_MS
        assertNull(countdown.tick())
        assertEquals(CountdownKey.EAT, countdown.press(KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(CountdownKey.START, countdown.press(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(next, countdown.start())
        assertNull(countdown.start())
    }

    @Test
    fun volumeMuteAndPowerPass() {
        counting()
        listOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_POWER)
            .forEach { assertEquals(CountdownKey.PASS, countdown.press(it)) }
        assertTrue(countdown.state is CountdownState.Counting)
    }

    @Test
    fun backStopsAndASecondBackLeaves() {
        counting()
        assertEquals(CountdownKey.STOPPED, countdown.press(KeyEvent.KEYCODE_BACK))
        assertFalse(countdown.consumes(KeyEvent.KEYCODE_BACK))
        assertEquals(CountdownKey.PASS, countdown.press(KeyEvent.KEYCODE_BACK))
    }

    @Test
    fun aStoppedScreenStopsTheCountdown() {
        counting()
        countdown.stop()
        now += COUNTDOWN_MS
        assertNull(countdown.tick())
        assertEquals(CountdownState.Stopped(next), countdown.state)
    }

    @Test
    fun aNewIntentDropsTheCountdown() {
        counting()
        countdown.reset()
        now += COUNTDOWN_MS
        assertNull(countdown.tick())
        assertNull(countdown.start())
        assertEquals(CountdownState.Hidden, countdown.state)
    }

    @Test
    fun noCountdownWithTheSettingOffOrAfterTheLastEpisode() {
        val urls = StreamUrls(hls4 = "https://example.test/a")
        val episodes = listOf(11, 12).map { Episode(id = it, files = listOf(FileQuality(height = 1080, urls = urls))) }
        val serial = Item(id = 1, videos = emptyList(), seasons = listOf(Season(number = 1, episodes = episodes)))
        val gate = NextEpisodeGate()
        gate.started(11)
        assertNull(gate.ended(serial, enabled = false, stopped = false))
        gate.started(12)
        assertNull(gate.ended(serial, enabled = true, stopped = false))
    }
}
