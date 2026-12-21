package pub.tushflix.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ProtocolException
import java.net.SocketException
import java.net.SocketTimeoutException

/** The policy never reads the request; a real one needs android.net.Uri, which a JVM test lacks. */
@Suppress("UNCHECKED_CAST")
private fun <T> unused(): T = null as T

@OptIn(UnstableApi::class)
class RetryPolicyTest {

    private val policy = NetworkRetryPolicy()

    private val broken: List<IOException> = listOf(
        SocketTimeoutException("timeout"),
        InterruptedIOException("timeout"),
        SocketException("Connection reset"),
        EOFException(),
        ProtocolException("unexpected end of stream"),
        IOException("unexpected end of stream on http://localhost/"),
    )

    private fun wrapped(cause: IOException): IOException = HttpDataSource.HttpDataSourceException(
        cause,
        unused(),
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        HttpDataSource.HttpDataSourceException.TYPE_READ,
    )

    private fun http(code: Int): IOException =
        HttpDataSource.InvalidResponseCodeException(code, null, null, emptyMap(), unused(), ByteArray(0))

    private fun errorInfo(
        error: IOException,
        trackType: Int = C.TRACK_TYPE_DEFAULT,
        dataType: Int = C.DATA_TYPE_MEDIA,
        errorCount: Int = 1,
        bytesLoaded: Long = 737_046L,
    ) = LoadErrorHandlingPolicy.LoadErrorInfo(
        LoadEventInfo(0L, unused(), unused(), emptyMap(), 0L, 0L, bytesLoaded),
        MediaLoadData(dataType, trackType, null, C.SELECTION_REASON_ADAPTIVE, null, 0L, 0L),
        error,
        errorCount,
    )

    /** Type and exclusion of the fallback, with [tracks] variants of which none is excluded yet. */
    private fun fallback(info: LoadErrorHandlingPolicy.LoadErrorInfo, tracks: Int = 3): Pair<Int, Long>? =
        policy.getFallbackSelectionFor(LoadErrorHandlingPolicy.FallbackOptions(1, 0, tracks, 0), info)
            ?.let { it.type to it.exclusionDurationMs }

    private val trackFallback = LoadErrorHandlingPolicy.FALLBACK_TYPE_TRACK to 60_000L

    @Test
    fun brokenVideoSegmentFallsToAnotherVariant() {
        for (error in broken + broken.map(::wrapped)) {
            for (trackType in listOf(C.TRACK_TYPE_DEFAULT, C.TRACK_TYPE_VIDEO)) {
                assertEquals("$error", trackFallback, fallback(errorInfo(error, trackType)))
            }
        }
    }

    @Test
    fun segmentWithoutAByteIsRetriedOnItsVariant() {
        for (error in broken) assertNull("$error", fallback(errorInfo(wrapped(error), bytesLoaded = 0L)))
        assertEquals(trackFallback, fallback(errorInfo(http(404), bytesLoaded = 0L)))
    }

    @Test
    fun fixedQualityHasNoFallback() {
        for (error in broken) assertNull("$error", fallback(errorInfo(wrapped(error)), tracks = 1))
    }

    @Test
    fun soundTextAndPlaylistsNeverFall() {
        for (error in broken) {
            assertNull(fallback(errorInfo(error, trackType = C.TRACK_TYPE_AUDIO)))
            assertNull(fallback(errorInfo(error, trackType = C.TRACK_TYPE_TEXT)))
            assertNull(fallback(errorInfo(error, dataType = C.DATA_TYPE_MANIFEST)))
        }
    }

    @Test
    fun otherErrorsKeepTheBaseRules() {
        assertEquals(trackFallback, fallback(errorInfo(http(404))))
        assertEquals(trackFallback, fallback(errorInfo(http(404), trackType = C.TRACK_TYPE_AUDIO)))
        assertNull(fallback(errorInfo(http(401))))
        assertNull(fallback(errorInfo(IOException("no route"))))
        val parser = ParserException.createForMalformedContainer("bad", EOFException())
        assertNull(fallback(errorInfo(parser)))
        assertEquals(C.TIME_UNSET, policy.getRetryDelayMsFor(errorInfo(parser)))
    }

    @Test
    fun retryDelaysAreUnchanged() {
        val timeout = wrapped(SocketTimeoutException("timeout"))
        assertEquals(
            listOf(1000L, 2000L, 4000L),
            (1..3).map { policy.getRetryDelayMsFor(errorInfo(timeout, errorCount = it)) },
        )
        assertEquals(20, policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA))
    }
}
