package pub.tushflix.ui.components

/** Where a waiting card is on screen, and whether it has the focus. */
data class RevealRank(val focused: Boolean, val top: Int, val left: Int)

private val REVEAL_ORDER: Comparator<RevealRank> =
    compareBy<RevealRank>({ !it.focused }, { it.top }, { it.left })

/**
 * The wave between "image decoded" and "image shown" (spec 07 W7.4), free of Android types.
 * Waiting cards start one per on-time frame, [SPACING_NANOS] apart, focused first, then top to
 * bottom and left to right. A card that waited [MAX_WAIT_NANOS] starts on any frame.
 * Not thread safe: every call comes from the main thread.
 *
 * [requestFrame] asks for one [onFrame] call; [rank] is read when the next card is picked.
 */
class RevealQueue<K : Any>(
    private val clock: () -> Long,
    private val requestFrame: () -> Unit,
    private val rank: (K) -> RevealRank,
) {

    private class Waiting(val since: Long, val reveal: () -> Unit)

    private val waiting = LinkedHashMap<K, Waiting>()
    private var framePending = false
    private var lastFrame: Long? = null
    private var nextStart: Long? = null

    /** A memory cache image is shown at once; any other one waits for its turn. Replaces the key. */
    fun submit(key: K, fromMemory: Boolean, reveal: () -> Unit) {
        waiting.remove(key)
        if (fromMemory) {
            reveal()
            return
        }
        waiting[key] = Waiting(clock(), reveal)
        nextFrame()
    }

    fun cancel(key: K) {
        waiting.remove(key)
    }

    /** One display frame at [now]; [period] is the refresh period, both in nanoseconds. */
    fun onFrame(now: Long, period: Long) {
        framePending = false
        val onTime = lastFrame?.let { (now - it) * 2 <= period * 3 } ?: true
        lastFrame = now

        val expired = waiting.filterValues { now - it.since >= MAX_WAIT_NANOS }.keys
        if (expired.isNotEmpty()) {
            expired.sortedWith(compareBy(REVEAL_ORDER, rank)).forEach { start(it, now, period) }
        } else if (onTime && nextStart?.let { now >= it } != false) {
            waiting.keys.minWithOrNull(compareBy(REVEAL_ORDER, rank))?.let { start(it, now, period) }
        }

        // Frames stop with an empty queue, so the next gap says nothing about lateness.
        if (waiting.isEmpty()) lastFrame = null else nextFrame()
    }

    private fun start(key: K, now: Long, period: Long) {
        val entry = waiting.remove(key) ?: return
        // The slots form a grid, so frame rounding does not add up; after a stall the grid restarts.
        val slot = nextStart?.takeIf { now - it in 0 until period } ?: now
        nextStart = slot + SPACING_NANOS
        entry.reveal()
    }

    private fun nextFrame() {
        if (framePending) return
        framePending = true
        requestFrame()
    }

    companion object {
        const val SPACING_NANOS = 40_000_000L
        const val MAX_WAIT_NANOS = 1_000_000_000L
    }
}
