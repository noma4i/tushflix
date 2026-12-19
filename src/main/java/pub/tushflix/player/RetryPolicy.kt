package pub.tushflix.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

private const val RETRY_BASE_MS = 1_000L
private const val RETRY_CAP_MS = 10_000L
private const val RETRY_MAX_SHIFT = 10
private const val MAX_LOAD_RETRIES = 20
private const val RELEASE_AFTER_STOP_MS = 60_000L

/** Delay before retry [attempt] (0-based): 1, 2, 4, 8 s, then capped at 10 s. */
internal fun retryDelayMs(attempt: Int): Long =
    minOf(RETRY_BASE_MS shl attempt.coerceIn(0, RETRY_MAX_SHIFT), RETRY_CAP_MS)

/** The player is released at once when the screen finishes, else after it stayed stopped for 60 s. */
internal fun shouldRelease(stoppedForMs: Long, finishing: Boolean): Boolean =
    finishing || stoppedForMs >= RELEASE_AFTER_STOP_MS

/** Start position passed to setMediaItem: the remembered one, else the item default. */
internal fun startPositionFor(startPositionMs: Long?): Long = startPositionMs ?: C.TIME_UNSET

/** After a stop the screen plays again only if it was playing at the stop; no stop seen yet = play. */
internal fun shouldResumeAfterStop(playWhenReadyAtStop: Boolean?): Boolean = playWhenReadyAtStop ?: true

internal const val RELEASE_DELAY_MS = RELEASE_AFTER_STOP_MS

/**
 * Keeps the Media3 exclusions for errors that a retry cannot fix, and retries the rest up to
 * [MAX_LOAD_RETRIES] times with [retryDelayMs], so a network drop of about 90 s does not end playback.
 */
@OptIn(UnstableApi::class)
internal class NetworkRetryPolicy : DefaultLoadErrorHandlingPolicy() {

    override fun getMinimumLoadableRetryCount(dataType: Int): Int = MAX_LOAD_RETRIES

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val base = super.getRetryDelayMsFor(loadErrorInfo)
        return if (base == C.TIME_UNSET) base else retryDelayMs(loadErrorInfo.errorCount - 1)
    }
}
