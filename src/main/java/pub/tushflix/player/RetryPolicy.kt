package pub.tushflix.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.SocketTimeoutException

private const val MAX_CAUSE_DEPTH = 8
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
 * The main HLS stream of the variants reports [C.TRACK_TYPE_DEFAULT]; sound and subtitle renditions
 * report their own type.
 */
@OptIn(UnstableApi::class)
private fun isVideoSegment(dataType: Int, trackType: Int): Boolean =
    dataType == C.DATA_TYPE_MEDIA && (trackType == C.TRACK_TYPE_VIDEO || trackType == C.TRACK_TYPE_DEFAULT)

/** A timeout, a reset connection or a stream that ended early, anywhere in the cause chain. */
@OptIn(UnstableApi::class)
private fun isBrokenTransfer(error: IOException): Boolean {
    if (error is ParserException) return false
    return generateSequence<Throwable>(error) { it.cause }.take(MAX_CAUSE_DEPTH).any { cause ->
        val message = cause.message.orEmpty()
        cause is SocketTimeoutException ||
            cause is EOFException ||
            (cause is InterruptedIOException && message == "timeout") ||
            (cause is SocketException && message.contains("reset", ignoreCase = true)) ||
            message.contains("unexpected end of stream")
    }
}

/**
 * Keeps the Media3 exclusions for errors that a retry cannot fix, and retries the rest up to
 * [MAX_LOAD_RETRIES] times with [retryDelayMs], so a network drop of about 90 s does not end playback.
 * A video segment on a broken transfer moves to another variant instead, while one is left
 * (spec M1.1d); a quality fixed by the viewer has none.
 */
@OptIn(UnstableApi::class)
internal class NetworkRetryPolicy : DefaultLoadErrorHandlingPolicy() {

    override fun getMinimumLoadableRetryCount(dataType: Int): Int = MAX_LOAD_RETRIES

    override fun getFallbackSelectionFor(
        fallbackOptions: LoadErrorHandlingPolicy.FallbackOptions,
        loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo,
    ): LoadErrorHandlingPolicy.FallbackSelection? {
        super.getFallbackSelectionFor(fallbackOptions, loadErrorInfo)?.let { return it }
        val load = loadErrorInfo.mediaLoadData
        // Excluding a chunk with 0 bytes makes Media3 reload from the last seek (HlsSampleStreamWrapper.java:979-983,
        // pendingResetPositionUs), so such a load is retried on its own variant.
        val fallBack = loadErrorInfo.loadEventInfo.bytesLoaded > 0 &&
            isVideoSegment(load.dataType, load.trackType) &&
            isBrokenTransfer(loadErrorInfo.exception) &&
            fallbackOptions.isFallbackAvailable(LoadErrorHandlingPolicy.FALLBACK_TYPE_TRACK)
        if (!fallBack) return null
        return LoadErrorHandlingPolicy.FallbackSelection(
            LoadErrorHandlingPolicy.FALLBACK_TYPE_TRACK,
            DEFAULT_TRACK_EXCLUSION_MS,
        )
    }

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val base = super.getRetryDelayMsFor(loadErrorInfo)
        return if (base == C.TIME_UNSET) base else retryDelayMs(loadErrorInfo.errorCount - 1)
    }
}
