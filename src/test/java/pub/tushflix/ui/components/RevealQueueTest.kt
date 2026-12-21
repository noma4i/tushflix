package pub.tushflix.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class RevealQueueTest {

    private var nowMs = 0L
    private var frameAsked = false
    private val ranks = HashMap<Int, RevealRank>()
    private val starts = mutableListOf<Pair<Int, Long>>()

    private val queue = RevealQueue<Int>(
        clock = { nanos(nowMs) },
        requestFrame = { frameAsked = true },
        rank = { ranks.getValue(it) },
    )

    private fun nanos(ms: Long) = ms * 1_000_000L

    private fun submit(card: Int, focused: Boolean = false, fromMemory: Boolean = false) {
        // Cards of a grid with 6 columns, numbered in screen order.
        ranks[card] = RevealRank(focused, top = card / 6 * 300, left = card % 6 * 200)
        queue.submit(card, fromMemory) { starts += card to nowMs }
    }

    /** Frames [stepMs] apart while the queue asks for them; the refresh period is 10 ms. */
    private fun runFrames(stepMs: Long = 10, untilMs: Long = 3000) {
        while (frameAsked && nowMs <= untilMs) {
            frameAsked = false
            queue.onFrame(nanos(nowMs), nanos(10))
            nowMs += stepMs
        }
    }

    @Test
    fun cardsReadyAtOnceStartInScreenOrderFortyMsApart() {
        (11 downTo 0).forEach { submit(it) }
        runFrames()
        assertEquals((0..11).map { it to it * 40L }, starts)
    }

    @Test
    fun frameRoundingDoesNotStretchTheWave() {
        (0..11).forEach { submit(it) }
        while (frameAsked) {
            frameAsked = false
            queue.onFrame(nanos(nowMs), nanos(16))
            nowMs += 16
        }
        assertEquals(listOf(0L, 48L, 80L, 128L), starts.take(4).map { it.second })
        assertEquals(448L, starts.last().second)
    }

    @Test
    fun lateFrameDelaysTheNextStartToAnOnTimeFrame() {
        (0..2).forEach { submit(it) }
        runFrames(untilMs = 30)
        // A stall after the frame at 30: the frame at 100 is late, the one at 110 is on time.
        nowMs = 100
        runFrames(untilMs = 100)
        assertEquals(listOf(0 to 0L), starts)
        runFrames()
        assertEquals(listOf(0 to 0L, 1 to 110L, 2 to 150L), starts)
    }

    @Test
    fun onlyLateFramesStillStartEveryCardAtTheHardLimit() {
        (0..3).forEach { submit(it) }
        runFrames(stepMs = 50)
        // The first frame after idle counts as on time.
        assertEquals(listOf(0 to 0L, 1 to 1000L, 2 to 1000L, 3 to 1000L), starts)
    }

    @Test
    fun cancelledCardNeverStarts() {
        (0..2).forEach { submit(it) }
        queue.cancel(1)
        runFrames()
        assertEquals(listOf(0 to 0L, 2 to 40L), starts)
    }

    @Test
    fun focusedCardStartsFirst() {
        (0..2).forEach { submit(it, focused = it == 2) }
        runFrames()
        assertEquals(listOf(2, 0, 1), starts.map { it.first })
    }

    @Test
    fun memoryCacheImageIsShownAtOnce() {
        submit(0)
        submit(1, fromMemory = true)
        assertEquals(listOf(1 to 0L), starts)
        runFrames()
        assertEquals(listOf(1 to 0L, 0 to 0L), starts)
    }

    @Test
    fun memoryCacheImageReplacesAWaitingOne() {
        submit(0)
        submit(0, fromMemory = true)
        runFrames()
        assertEquals(listOf(0 to 0L), starts)
    }
}
