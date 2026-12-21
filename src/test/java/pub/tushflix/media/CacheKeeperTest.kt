package pub.tushflix.media

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class CacheKeeperTest {

    private val total = 4 * GB
    private var free = 1524 * MB
    private var coreUp = true
    private val given = mutableListOf<CacheLimits>()
    private var drops = 0
    private var failures = 0

    /** The fake clock: one element ends one pause of the foreground tick. */
    private val clock = Channel<Unit>(Channel.UNLIMITED)

    private val keeper = CacheKeeper(
        scope = CoroutineScope(Job() + Dispatchers.Unconfined),
        read = { SpaceReading(autoLimits(free, total), usableBytes(free, total) == 0L) },
        give = { check(coreUp) { "core down" }; given += it },
        dropUpdateFile = { drops++ },
        onFailure = { failures++ },
        pause = { clock.receive() },
    )

    private val normal = CacheLimits(256 * MB, 51 * MB)
    private val low = CacheLimits(0L, 30 * MB)

    @Test
    fun lowSpaceIsGivenOnceAndTheOldLimitsComeBack() = runBlocking {
        keeper.check()
        free = 400 * MB
        keeper.check()
        keeper.check()
        free = 1524 * MB
        keeper.check()

        assertEquals(listOf(normal, low, normal), given)
        // Every moment under low space drops the file, also without a change of the limits.
        assertEquals(2, drops)
    }

    @Test
    fun aFailureIsRetriedAtTheNextMoment() = runBlocking {
        coreUp = false
        keeper.check()
        assertEquals(1, failures)

        coreUp = true
        keeper.check()
        assertEquals(listOf(normal), given)
    }

    @Test
    fun theTickRunsInTheForegroundOnly() {
        keeper.foreground()
        keeper.foreground()
        assertEquals(listOf(normal), given)

        free = 400 * MB
        clock.trySend(Unit)
        assertEquals(listOf(normal, low), given)

        keeper.background()
        free = 1524 * MB
        clock.trySend(Unit)
        assertEquals(listOf(normal, low), given)

        keeper.foreground()
        assertEquals(listOf(normal, low, normal), given)
        keeper.background()
    }
}
