package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DelayedValueTest {

    /** A clock that runs a scheduled action when [pass] reaches its time. */
    private class Clock {
        private var now = 0L
        private val tasks = mutableListOf<Pair<Long, () -> Unit>>()

        fun schedule(delayMs: Long, action: () -> Unit): () -> Unit {
            val task = now + delayMs to action
            tasks += task
            return { tasks.remove(task) }
        }

        fun pass(ms: Long) {
            now += ms
            val due = tasks.filter { it.first <= now }
            tasks.removeAll(due)
            due.forEach { it.second() }
        }
    }

    private val clock = Clock()
    private var stored = 5
    private val calls = mutableListOf<Int>()
    private val value = DelayedValue(400, clock::schedule, { stored }) {
        calls += it
        stored = it
    }

    @Test
    fun quickStepsStoreTheLastValueOnce() {
        for (next in listOf(6, 7, 8)) {
            value.set(next)
            clock.pass(399)
            assertEquals("no store before the delay", emptyList<Int>(), calls)
            assertEquals("shown at once", next, value.value)
        }
        clock.pass(1)
        clock.pass(1000)
        assertEquals(listOf(8), calls)
    }

    @Test
    fun flushStoresAtOnceAndNotAgainLater() {
        value.set(6)
        value.flush()
        assertEquals(listOf(6), calls)
        clock.pass(1000)
        value.flush()
        assertEquals(listOf(6), calls)
    }

    @Test
    fun backToTheStoredValueStoresNothing() {
        value.set(6)
        value.set(5)
        clock.pass(400)
        assertEquals(emptyList<Int>(), calls)
    }
}
