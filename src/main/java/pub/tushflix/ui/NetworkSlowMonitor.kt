package pub.tushflix.ui

import androidx.media3.common.Player

/** Reserve ahead below which a falling reserve counts, and how long it must fall (W4.7.14 a). */
private const val LOW_RESERVE_MS = 30_000L
private const val FALLING_MS = 5_000L

/** A stall counts after this long (W4.7.14 b). */
private const val STALL_MS = 3_000L

/** A wait after a seek or a track change counts after this long: a normal one takes 1-7 s (W4.7.14 c). */
private const val WAITING_MS = 12_000L

/** A wait that begins this soon after a track change belongs to the change, not to the network. */
private const val TRACK_CHANGE_MS = 1_000L

/** The sign of a falling reserve stays this long after the last slow sample, so it does not flicker. */
private const val HOLD_MS = 3_000L

/** The buffered position may stop a little short of the duration when the film is loaded to its end. */
private const val END_SLACK_MS = 1_000L

/**
 * The player at one moment. [playbackState] is a `Player.STATE_*` value, [firstPictureShown] the first
 * READY of the media, [epoch] changes with every new media and every seek, [tracksChangedAtMs] is the
 * time of the last track selection change.
 */
internal data class NetworkSlowSample(
    val elapsedMs: Long,
    val playbackState: Int,
    val playWhenReady: Boolean,
    val isLoading: Boolean,
    val positionMs: Long,
    val bufferedMs: Long,
    val durationMs: Long,
    val firstPictureShown: Boolean,
    val waitingForNetwork: Boolean,
    val countdownActive: Boolean,
    val epoch: Int,
    val tracksChangedAtMs: Long?,
) {
    val reserveMs: Long get() = bufferedMs - positionMs
    val loadingWhilePlaying: Boolean get() = playbackState == Player.STATE_READY && isLoading
    val restLoaded: Boolean get() = durationMs > 0 && bufferedMs >= durationMs - END_SLACK_MS
}

/**
 * The condition that holds the sign up: the network notice, a stall, a wait after a seek or a track change
 * (or before any READY sample), a falling low reserve.
 */
internal enum class SlowReason { NO_NETWORK, STALL, WAIT, RESERVE }

/** W4.7.14: decides from a sample per second and per state change whether the slow network sign is up. */
internal class NetworkSlowMonitor {
    private var previous: NetworkSlowSample? = null
    private var fallingSinceMs: Long? = null
    private var waitingSinceMs: Long? = null
    private var stalled = false
    private var slowAtMs: Long? = null

    /** Null while the sign is down; after the last slow sample, its condition while the sign stays. */
    var reason: SlowReason? = null
        private set

    fun reset() {
        previous = null
        fallingSinceMs = null
        waitingSinceMs = null
        slowAtMs = null
        reason = null
    }

    /** True while the sign is up. */
    fun update(sample: NetworkSlowSample): Boolean {
        if (previous?.epoch != sample.epoch) reset()
        val never = !sample.firstPictureShown || !sample.playWhenReady || sample.countdownActive || sample.restLoaded
        if (never) {
            reset()
            return false
        }
        val now = sample.elapsedMs
        val before = previous
        val falling = before != null && before.loadingWhilePlaying && sample.loadingWhilePlaying &&
            sample.reserveMs < before.reserveMs
        fallingSinceMs = if (falling) fallingSinceMs ?: before?.elapsedMs else null
        val changedAt = sample.tracksChangedAtMs
        val trackChange = changedAt != null && now - changedAt <= TRACK_CHANGE_MS
        val stall = before?.playbackState == Player.STATE_READY && !trackChange
        if (waitingSinceMs == null) stalled = stall
        waitingSinceMs = if (sample.playbackState == Player.STATE_BUFFERING) waitingSinceMs ?: now else null
        previous = sample

        val runsOut = sample.reserveMs < LOW_RESERVE_MS && lasted(fallingSinceMs, now, FALLING_MS)
        val holds = when {
            sample.waitingForNetwork -> SlowReason.NO_NETWORK
            lasted(waitingSinceMs, now, if (stalled) STALL_MS else WAITING_MS) ->
                if (stalled) SlowReason.STALL else SlowReason.WAIT
            runsOut -> SlowReason.RESERVE
            else -> null
        }
        if (holds != null) {
            slowAtMs = now
            reason = holds
            return true
        }
        // Only a falling reserve is held; the other signs go as soon as the film plays again.
        val up = when (reason) {
            null -> false
            SlowReason.RESERVE -> lasted(slowAtMs, now, HOLD_MS).not()
            else -> sample.playbackState != Player.STATE_READY
        }
        if (!up) reason = null
        return up
    }

    private fun lasted(sinceMs: Long?, now: Long, durationMs: Long): Boolean =
        sinceMs != null && now - sinceMs >= durationMs
}
