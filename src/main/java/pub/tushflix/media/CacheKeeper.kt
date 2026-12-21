package pub.tushflix.media

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Period of the foreground check. */
internal const val CACHE_TICK_MS = 5 * 60_000L

/** What one moment reads from the storage; [low] = free space is not above the reserve. */
internal data class SpaceReading(val limits: CacheLimits, val low: Boolean)

/**
 * Spec 10 M3.10: the one owner of the cache limits. Every moment (app start, foreground, film start,
 * the foreground tick, the home channels job, a Settings change) computes them from the free space of
 * that moment and gives them to the core. Calls are serialized; unchanged limits give no call. Under
 * low space the downloaded update file goes too.
 */
internal class CacheKeeper(
    private val scope: CoroutineScope,
    private val read: suspend () -> SpaceReading,
    private val give: suspend (CacheLimits) -> Unit,
    private val dropUpdateFile: suspend () -> Unit,
    private val onFailure: (Exception) -> Unit,
    private val pause: suspend () -> Unit = { delay(CACHE_TICK_MS) },
) {
    private val lock = Mutex()

    /** The limits the core took last; null until the first call that went through. */
    private var given: CacheLimits? = null
    private var ticks: Job? = null

    /** One moment; throws when the storage read or the core fails. */
    suspend fun apply() = lock.withLock {
        val space = read()
        if (space.low) dropUpdateFile()
        if (space.limits != given) {
            give(space.limits)
            given = space.limits
        }
    }

    /** One moment whose failure is logged: the next moment tries again. */
    suspend fun check() {
        try {
            apply()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onFailure(e)
        }
    }

    /** One moment off the caller's thread; the caller does not wait. */
    fun trigger() {
        scope.launch { check() }
    }

    /** The app is in front: a check now and one after every pause. Main thread only, as [background]. */
    fun foreground() {
        if (ticks?.isActive == true) return
        ticks = scope.launch {
            while (true) {
                check()
                pause()
            }
        }
    }

    fun background() {
        ticks?.cancel()
        ticks = null
    }
}
