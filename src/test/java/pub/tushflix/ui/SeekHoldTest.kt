package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekHoldTest {

    private var now = 10_000L
    private var step = SEEK_STEP_DEFAULT_SECONDS * 1000L
    private val seek = SeekHold({ now }) { step }
    private val duration = 7_326_000L
    private val position = 600_000L

    private fun press(direction: Int = SEEK_FORWARD, from: Long = position) = seek.press(direction, from, duration)

    private fun tap(direction: Int = SEEK_FORWARD): SeekStatus {
        press(direction)
        now += 100
        return seek.release(direction)
    }

    @Test
    fun onePressAddsOneStepAndCommitsAfterTheWindow() {
        val released = tap()
        assertEquals(SeekStatus(SeekState.COUNTING, 10_000, position + 10_000, duration), released)
        now += 599
        assertEquals(SeekState.COUNTING, seek.tick().state)
        now += 1
        assertEquals(SeekStatus(SeekState.COMMIT, 10_000, position + 10_000, duration), seek.tick())
        assertEquals(SeekState.IDLE, seek.tick().state)
    }

    @Test
    fun threePressesAddUp() {
        tap()
        now += 300
        tap()
        now += 300
        assertEquals(30_000, tap().deltaMs)
    }

    @Test
    fun pressToTheOtherSideSubtracts() {
        tap()
        now += 200
        tap()
        now += 200
        assertEquals(10_000, tap(SEEK_BACK).deltaMs)
    }

    @Test
    fun holdRunsOnByItsOwnClock() {
        press()
        now += 400
        assertEquals(20_000, seek.tick().deltaMs)
        now += 2_100
        assertEquals(140_000, seek.repeat().deltaMs)
        now += 3_500
        assertEquals(600_000, seek.tick().deltaMs)
    }

    @Test
    fun pressHoldAndGrowthUseTheStepOfTheSetting() {
        step = 5_000
        assertEquals(5_000, press().deltaMs)
        now += 400
        assertEquals(10_000, seek.tick().deltaMs)
        now += 2_100
        assertEquals(70_000, seek.tick().deltaMs)
        now += 3_500
        assertEquals(300_000, seek.tick().deltaMs)
    }

    @Test
    fun aNewStepIsUsedFromTheNextSeek() {
        tap()
        step = 30_000
        assertEquals(20_000, tap().deltaMs)
        seek.commit()
        assertEquals(30_000, tap().deltaMs)
    }

    @Test
    fun keyUpBefore400MsIsOnePress() {
        press()
        now += 390
        assertEquals(SeekStatus(SeekState.COUNTING, 10_000, position + 10_000, duration), seek.release(SEEK_FORWARD))
    }

    @Test
    fun keyUpAt400MsIsAHoldAndCommits() {
        press()
        now += 400
        assertEquals(SeekStatus(SeekState.COMMIT, 20_000, position + 20_000, duration), seek.release(SEEK_FORWARD))
    }

    @Test
    fun releaseOfAHoldCommitsOnce() {
        press()
        now += 400
        val released = seek.release(SEEK_FORWARD)
        assertEquals(SeekState.COMMIT, released.state)
        assertEquals(position + 20_000, released.targetMs)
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
        assertEquals(10_000, seek.tick().deltaMs)
    }

    @Test
    fun targetStopsAtZeroAndAPressBackSubtractsFromTheLimit() {
        press(SEEK_BACK, from = 20_000)
        now += 1_000
        val held = seek.tick()
        assertEquals(0, held.targetMs)
        assertEquals(-20_000, held.deltaMs)
        assertEquals(10_000, press(SEEK_FORWARD).targetMs)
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
        assertEquals(SeekStatus(SeekState.COMMIT, 10_000, position + 10_000, duration), seek.commit())
        assertEquals(SeekState.IDLE, seek.commit().state)
    }

    @Test
    fun unknownDurationDoesNotSeek() {
        assertEquals(SeekState.IDLE, seek.press(SEEK_FORWARD, position, Long.MIN_VALUE + 1).state)
        assertFalse(seek.counting)
    }

    /** Latin stand-ins of the string resources: the test checks which form and which parts are taken. */
    private val words = SeekWords(
        forwardBy = "fwd %1\$s",
        backBy = "back %1\$s",
        minutes = PluralForms("%1\$d minutu", "%1\$d minuty", "%1\$d minut"),
        seconds = PluralForms("%1\$d sekundu", "%1\$d sekundy", "%1\$d sekund"),
        shortHours = "%1\$d ch",
        shortMinutes = "%1\$d min",
        shortSeconds = "%1\$d sek",
    )

    @Test
    fun stepTexts() {
        val expected = mapOf(
            10L to "fwd 10 sekund",
            60L to "fwd 1 minutu",
            90L to "fwd 1 min 30 sek",
            120L to "fwd 2 minuty",
            300L to "fwd 5 minut",
            21L to "fwd 21 sekundu",
            3_900L to "fwd 1 ch 5 min",
            -30L to "back 30 sekund",
            0L to "fwd 0 sekund",
        )
        assertEquals(expected, expected.mapValues { seekStepText(it.key * 1000, words) })
    }

    @Test
    fun targetTexts() {
        val expected = mapOf(0L to "0 sek", 40L to "40 sek", 3_130L to "52 min 10 sek", 4_510L to "1 ch 15 min 10 sek")
        assertEquals(expected, expected.mapValues { seekFromStartText(it.key * 1000, words) })
    }

    @Test
    fun remainingTexts() {
        val expected = mapOf(59L to "59 sek", 6_180L to "1 ch 43 min", 6_239L to "1 ch 43 min")
        assertEquals(expected, expected.mapValues { seekRemainingText(it.key * 1000, words) })
    }

    @Test
    fun knobTextStaysInsideTheInsets() {
        fun x(fraction: Float) = seekLabelX(fraction, textWidth = 300, stripWidth = 1920, inset = 96, linePad = 16)
        assertEquals(96, x(0f))
        assertEquals(810, x(0.5f))
        assertEquals(1920 - 96 - 300, x(1f))
    }
}
