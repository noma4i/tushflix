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
import pub.tushflix.BuildConfig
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
 * marked. A failure leaves the flag set, so the next app start runs the reset again. True = it went
 * through.
 */
internal suspend fun runReset(
    flag: PendingReset,
    clearVideo: suspend () -> Unit,
    markItems: suspend () -> Unit,
    onFailure: (Exception) -> Unit,
): Boolean = resetLock.withLock {
    try {
        flag.pending = true
        clearVideo()
        markItems()
        flag.pending = false
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onFailure(e)
        false
    }
}

/** The version code whose start reset went through; null = none stored. */
internal interface VersionStore {
    var code: Int?
}

private class PrefsVersionStore(context: Context) : VersionStore {
    private val prefs = context.getSharedPreferences("app_version", Context.MODE_PRIVATE)

    override var code: Int?
        get() = if (prefs.contains("code")) prefs.getInt("code", 0) else null
        set(value) {
            prefs.edit().apply { if (value == null) remove("code") else putInt("code", value) }.commit()
        }
}

/**
 * Spec 10 M3.11: a version code other than the stored one runs [versionReset]; [current] is stored only
 * after it went through, so a failure or a process death runs it again at the next start. No stored code
 * counts as a change, except on a first install. [resume] finishes a pending reset of M3.9.
 */
internal suspend fun startReset(
    current: Int,
    stored: VersionStore,
    firstInstall: () -> Boolean,
    versionReset: suspend () -> Boolean,
    resume: suspend () -> Unit,
) {
    val code = stored.code
    when {
        code == current -> resume()
        code == null && firstInstall() -> stored.code = current
        versionReset() -> stored.code = current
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

/** [lists] = the stored lists are marked too. True = the reset went through. */
suspend fun resetStreamCache(app: TushflixApp, lists: Boolean = false): Boolean = withContext(Dispatchers.IO) {
    runReset(
        PrefsPendingReset(app),
        clearVideo = {
            MediaLayerSetup.clear(Kind.VIDEO)
            // Chunks of a separate sound track: the core files them by their audio content type.
            MediaLayerSetup.clear(Kind.AUDIO)
        },
        markItems = {
            app.localCatalog.markAllItemsStale().getOrThrow()
            if (lists) app.localCatalog.markAllListsStale().getOrThrow()
        },
        onFailure = { Log.e("StreamCacheReset", "stream cache reset failed", it) },
    )
}

/**
 * App start, after the DB opens and before the prefetch: the reset of a new version (M3.11), else a
 * reset of M3.9 that failed or was cut off. The downloaded update file goes at every start
 * ([pub.tushflix.update.Updates.open]).
 */
suspend fun resetStreamCacheAtStart(app: TushflixApp) = withContext(Dispatchers.IO) {
    startReset(
        current = BuildConfig.VERSION_CODE,
        stored = PrefsVersionStore(app),
        firstInstall = {
            val info = app.packageManager.getPackageInfo(app.packageName, 0)
            info.firstInstallTime == info.lastUpdateTime
        },
        versionReset = { resetStreamCache(app, lists = true) },
        resume = { if (PrefsPendingReset(app).pending) resetStreamCache(app) },
    )
}
