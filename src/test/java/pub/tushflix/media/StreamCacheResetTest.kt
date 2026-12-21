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
