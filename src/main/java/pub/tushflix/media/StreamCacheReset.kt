package pub.tushflix.media

import android.content.Context
import android.util.Log
import com.noma4i.medialayer.Kind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pub.tushflix.TushflixApp

/** "A stream cache reset is not finished", kept across app starts. */
internal interface PendingReset {
    var pending: Boolean
}

private class PrefsPendingReset(context: Context) : PendingReset {
    private val prefs = context.getSharedPreferences("stream_cache_reset", Context.MODE_PRIVATE)

    override var pending: Boolean
        get() = prefs.getBoolean("pending", false)
        // commit, not apply: the flag is on disk before the clear starts.
        set(value) {
            prefs.edit().putBoolean("pending", value).commit()
        }
}

private val resetLock = Mutex()

/**
 * Spec 10 M3.9: playlists and chunks are cleared (MediaLayer video kind), then the stored items are
 * marked. A failure leaves the flag set, so the next app start runs the reset again.
 */
internal suspend fun runReset(
    flag: PendingReset,
    clearVideo: suspend () -> Unit,
    markItems: suspend () -> Unit,
    onFailure: (Exception) -> Unit,
) = resetLock.withLock {
    try {
        flag.pending = true
        clearVideo()
        markItems()
        flag.pending = false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onFailure(e)
    }
}

/**
 * The answer of the server is stored; [reset] runs only when its [values] differ from those of
 * [previous]. A failed [post] does nothing. After the answer a closed screen cancels nothing.
 */
internal suspend fun <S, V> changeStreamSettings(
    previous: S,
    values: (S) -> V,
    post: suspend () -> S,
    store: suspend (S) -> Unit,
    reset: suspend () -> Unit,
) {
    val answered = post()
    withContext(NonCancellable) {
        store(answered)
        if (values(answered) != values(previous)) reset()
    }
}

suspend fun resetStreamCache(app: TushflixApp) = withContext(Dispatchers.IO) {
    runReset(
        PrefsPendingReset(app),
        clearVideo = {
            MediaLayerSetup.clear(Kind.VIDEO)
            // Chunks of a separate sound track: the core files them by their audio content type.
            MediaLayerSetup.clear(Kind.AUDIO)
        },
        markItems = { app.localCatalog.markAllItemsStale().getOrThrow() },
        onFailure = { Log.e("StreamCacheReset", "stream cache reset failed", it) },
    )
}

/** App start, after the DB opens: finishes a reset that failed or was cut off. */
suspend fun resumeStreamCacheReset(app: TushflixApp) = withContext(Dispatchers.IO) {
    if (PrefsPendingReset(app).pending) resetStreamCache(app)
}
