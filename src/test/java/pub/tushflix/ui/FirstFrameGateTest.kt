package pub.tushflix.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstFrameGateTest {

    private var now = 1_000L
    private val gate = FirstFrameGate({ now })

    @Test
    fun doesNotHoldBeforeStart() {
        assertFalse(gate.holds())
    }

    @Test
    fun holdsFromStartUntilReady() {
        gate.start()
        now += 100
        assertTrue(gate.holds())
        gate.ready()
        assertFalse(gate.holds())
    }

    @Test
    fun releasesOnTimeout() {
        gate.start()
        now += FirstFrameGate.TIMEOUT_MS - 1
        assertTrue(gate.holds())
        now += 1
        assertFalse(gate.holds())
    }

    @Test
    fun readyBeforeStartNeverHolds() {
        gate.ready()
        gate.start()
        assertFalse(gate.holds())
    }

    @Test
    fun secondStartKeepsTheFirstClock() {
        gate.start()
        now += 200
        gate.start()
        now += 100
        assertFalse(gate.holds())
    }
}
