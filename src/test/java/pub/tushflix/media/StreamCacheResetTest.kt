package pub.tushflix.media

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamCacheResetTest {

    private val flag = object : PendingReset {
        override var pending = false
    }
    private val calls = mutableListOf<String>()

    @Test
    fun flagSurvivesAFailedClearAndIsClearedAfterSuccess() = runBlocking {
        var coreUp = false
        val run = suspend {
            runReset(
                flag,
                clearVideo = { check(coreUp) { "core down" }; calls += "clear" },
                markItems = { calls += "mark" },
                onFailure = { calls += "failed" },
            )
        }

        run()
        assertTrue(flag.pending)

        coreUp = true
        run()
        assertFalse(flag.pending)
        assertEquals(listOf("failed", "clear", "mark"), calls)
    }

    private class Stored(override var code: Int?) : VersionStore

    private fun start(stored: VersionStore, firstInstall: Boolean, reset: suspend () -> Boolean) = runBlocking {
        startReset(2, stored, { firstInstall }, reset, resume = { calls += "resume" })
    }

    @Test
    fun aNewVersionResetsAndStoresItsCode() {
        listOf(
            // name, stored code, first install, expected calls
            listOf("first install", null, true, emptyList<String>()),
            listOf("same code", 2, false, listOf("resume")),
            listOf("new code", 1, false, listOf("reset")),
            listOf("update without a stored code", null, false, listOf("reset")),
        ).forEach { (name, code, firstInstall, expected) ->
            calls.clear()
            val stored = Stored(code as Int?)
            start(stored, firstInstall as Boolean) { calls += "reset"; true }
            assertEquals("$name", expected, calls)
            assertEquals("$name", 2, stored.code)
        }
    }

    @Test
    fun aFailedClearKeepsTheOldCode() = runBlocking {
        val stored = Stored(1)
        start(stored, firstInstall = false) {
            runReset(flag, clearVideo = { error("core down") }, markItems = {}, onFailure = { calls += "failed" })
        }

        assertEquals(1, stored.code)
        assertTrue(flag.pending)
        assertEquals(listOf("failed"), calls)
    }

    @Test
    fun aDeathBetweenTheClearAndTheStoreRunsTheResetAgain() {
        var dies = true
        val stored = object : VersionStore {
            override var code: Int? = 1
                set(value) {
                    check(!dies) { "process death" }
                    field = value
                }
        }
        val reset = suspend { calls += "reset"; true }

        assertTrue(runCatching { start(stored, false, reset) }.isFailure)
        dies = false
        start(stored, false, reset)

        assertEquals(listOf("reset", "reset"), calls)
        assertEquals(2, stored.code)
    }

    @Test
    fun resetRunsOnlyAfterAStoredAnswerWithOtherValues() = runBlocking {
        listOf(
            Triple("changed", 2, listOf("store", "reset")),
            Triple("unchanged", 1, listOf("store")),
        ).forEach { (name, answered, expected) ->
            calls.clear()
            changeStreamSettings(1, { it }, { answered }, { calls += "store" }, { calls += "reset" })
            assertEquals(name, expected, calls)
        }

        calls.clear()
        val failed = runCatching {
            changeStreamSettings(1, { it }, { error("POST failed") }, { calls += "store" }, { calls += "reset" })
        }
        assertTrue(failed.isFailure)
        assertEquals(emptyList<String>(), calls)
    }
}
