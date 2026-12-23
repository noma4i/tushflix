package pub.tushflix.player

import android.os.SystemClock
import pub.tushflix.model.StreamUrls

/** Spec M1.1i: how long the hls4 master has before the reserve is asked. */
private const val RESERVE_AFTER_MS = 8_000L
/** Spec M1.1i: the limit of the one question to the reserve. */
internal const val RESERVE_ANSWER_LIMIT_MS = 10_000L
/** Spec M1.1i: how long the next films start with the reserve. */
private const val RESERVE_MEMORY_MS = 30 * 60_000L

/** Until when films start with hls at once. One per process; main thread only. */
internal class ReserveMemory(private val clock: () -> Long) {
    private var untilMs: Long? = null

    fun remember() {
        untilMs = clock() + RESERVE_MEMORY_MS
    }

    fun forget() {
        untilMs = null
    }

    fun active(): Boolean {
        val until = untilMs ?: return false
        return clock() < until
    }
}

internal val reserveMemory = ReserveMemory { SystemClock.elapsedRealtime() }

/** The streaming type of a start: hls4, except hls while [memory] holds and the file has that URL. */
internal fun defaultStreamType(streamUrls: StreamUrls, memory: ReserveMemory = reserveMemory): String =
    if (!streamUrls.hls.isNullOrEmpty() && memory.active()) "hls" else "hls4"

/** The reserve of a start with [chosen], or null: only hls4 has one, and only another hls URL is one. */
internal fun reserveUrl(streamUrls: StreamUrls, chosen: String): String? =
    streamUrls.hls?.takeIf { it.isNotEmpty() && chosen == streamUrls.hls4 && it != chosen }

/** The main stream of a start on the reserve with [chosen], or null when [chosen] is no reserve of it. */
internal fun mainUrl(streamUrls: StreamUrls, chosen: String): String? =
    streamUrls.hls4?.takeIf { it.isNotEmpty() && chosen == streamUrls.hls && it != chosen }

/**
 * One start of a film (spec M1.1i): the master playlist of its stream is pending, loaded or failed, and
 * the other stream is turned to once at most. Made right after prepare.
 */
internal class StreamStart(private val clock: () -> Long, private val memory: ReserveMemory) {
    private enum class Master { PENDING, LOADED, FAILED }
    private enum class Reserve { NOT_ASKED, ASKED, ANSWERED }

    private val startedAtMs = clock()
    private var master = Master.PENDING
    private var reserve = Reserve.NOT_ASKED

    fun msToAsk(): Long = (startedAtMs + RESERVE_AFTER_MS - clock()).coerceAtLeast(0L)

    fun masterLoaded() {
        master = Master.LOADED
    }

    fun masterFailed() {
        if (master == Master.PENDING) master = Master.FAILED
    }

    /** True once: the reserve is to be asked now. */
    fun ask(): Boolean {
        if (reserve != Reserve.NOT_ASKED || master == Master.LOADED) return false
        if (master == Master.PENDING && msToAsk() > 0) return false
        reserve = Reserve.ASKED
        return true
    }

    /**
     * For a start on the remembered reserve. True once, when its master is missing: the memory ends and
     * the player moves back to the main stream, which is not asked first.
     */
    fun giveUpReserve(): Boolean {
        if (!ask()) return false
        memory.forget()
        return true
    }

    /** True when the player moves to the reserve: it sent a [playlist] and the master is still missing. */
    fun answered(playlist: Boolean): Boolean {
        if (reserve != Reserve.ASKED) return false
        reserve = Reserve.ANSWERED
        if (!playlist || master == Master.LOADED) return false
        memory.remember()
        return true
    }
}
