package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekHoldTest {

    private var now = 10_000L
    private val seek = SeekHold { now }
    private val duration = 7_326_000L
    private val position = 600_000L

    private fun press(direction: Int = SEEK_FORWARD, from: Long = position) = seek.press(direction, from, duration)

    private fun tap(direction: Int = SEEK_FORWARD): SeekStatus {
        press(direction)
        now += 100
        return seek.release(direction)
    }

    @Test
    fun onePressAdds15SecondsAndCommitsAfterTheWindow() {
        val released = tap()
        assertEquals(SeekStatus(SeekState.COUNTING, 15_000, position + 15_000, duration), released)
        now += 599
        assertEquals(SeekState.COUNTING, seek.tick().state)
        now += 1
        assertEquals(SeekStatus(SeekState.COMMIT, 15_000, position + 15_000, duration), seek.tick())
        assertEquals(SeekState.IDLE, seek.tick().state)
    }

    @Test
    fun threePressesAddUp() {
        tap()
        now += 300
        tap()
        now += 300
        assertEquals(45_000, tap().deltaMs)
    }

    @Test
    fun pressToTheOtherSideSubtracts() {
        tap()
        now += 200
        tap()
        now += 200
        assertEquals(15_000, tap(SEEK_BACK).deltaMs)
    }

    @Test
    fun holdRunsOnByItsOwnClock() {
        press()
        now += 400
        assertEquals(30_000, seek.tick().deltaMs)
        now += 2_100
        assertEquals(210_000, seek.repeat().deltaMs)
        now += 3_500
        assertEquals(900_000, seek.tick().deltaMs)
    }

    @Test
    fun keyUpBefore400MsIsOnePress() {
        press()
        now += 390
        assertEquals(SeekStatus(SeekState.COUNTING, 15_000, position + 15_000, duration), seek.release(SEEK_FORWARD))
    }

    @Test
    fun keyUpAt400MsIsAHoldAndCommits() {
        press()
        now += 400
        assertEquals(SeekStatus(SeekState.COMMIT, 30_000, position + 30_000, duration), seek.release(SEEK_FORWARD))
    }

    @Test
    fun releaseOfAHoldCommitsOnce() {
        press()
        now += 400
        val released = seek.release(SEEK_FORWARD)
        assertEquals(SeekState.COMMIT, released.state)
        assertEquals(position + 30_000, released.targetMs)
        assertEquals(SeekState.IDLE, seek.release(SEEK_FORWARD).state)
        now += 1_000
        assertEquals(SeekState.IDLE, seek.tick().state)
    }

    @Test
    fun releaseOfAnotherKeyKeepsTheHold() {
        press(SEEK_BACK)
        press(SEEK_FORWARD)
        assertEquals(SeekState.COUNTING, seek.release(SEEK_BACK).state)
        now += 400
        assertEquals(15_000, seek.tick().deltaMs)
    }

    @Test
    fun targetStopsAtZeroAndAPressBackSubtractsFromTheLimit() {
        press(SEEK_BACK, from = 20_000)
        now += 1_000
        val held = seek.tick()
        assertEquals(0, held.targetMs)
        assertEquals(-20_000, held.deltaMs)
        assertEquals(15_000, press(SEEK_FORWARD).targetMs)
    }

    @Test
    fun targetStopsFiveSecondsBeforeTheEnd() {
        press(from = duration - 30_000)
        now += 1_000
        assertEquals(duration - 5_000, seek.tick().targetMs)
    }

    @Test
    fun forwardPastTheEndLimitDoesNotJumpBack() {
        assertEquals(0, press(from = duration - 2_000).deltaMs)
    }

    @Test
    fun cancelDropsTheSeek() {
        press()
        assertEquals(SeekState.IDLE, seek.cancel().state)
        assertFalse(seek.counting)
        now += 1_000
        assertEquals(SeekState.IDLE, seek.tick().state)
        assertEquals(SeekState.IDLE, seek.release(SEEK_FORWARD).state)
    }

    @Test
    fun commitSeeksAtOnce() {
        tap()
        assertTrue(seek.counting)
        assertEquals(SeekStatus(SeekState.COMMIT, 15_000, position + 15_000, duration), seek.commit())
        assertEquals(SeekState.IDLE, seek.commit().state)
    }

    @Test
    fun unknownDurationDoesNotSeek() {
        assertEquals(SeekState.IDLE, seek.press(SEEK_FORWARD, position, Long.MIN_VALUE + 1).state)
        assertFalse(seek.counting)
    }

    @Test
    fun labels() {
        assertEquals("+1:45", seekDeltaLabel(105_000))
        assertEquals("-0:30", seekDeltaLabel(-30_000))
        assertEquals("34:17", seekClock(2_057_000))
        assertEquals("2:02:06", seekClock(duration))
        assertEquals("0:00", seekClock(0))
    }
}
