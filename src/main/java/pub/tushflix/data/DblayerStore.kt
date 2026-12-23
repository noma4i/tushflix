package pub.tushflix.data

import android.util.Log
import com.noma4i.dblayer.DBlayer
import com.noma4i.dblayer.UploadNotification
import com.noma4i.dblayer.models.modelsJSON
import pub.tushflix.R
import pub.tushflix.TushflixApp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** The database file never shrinks by itself; above this size the store is deleted, spec 10 M3.8a. */
internal const val STORE_MAX_BYTES = 80L * 1024 * 1024

/**
 * Deletes the store folder [dir] when its database file is above [STORE_MAX_BYTES]; every row in it
 * comes again from the server. A failed delete is reported to [log] and the caller opens the store as it is.
 */
internal fun dropOversizedStore(dir: File, log: (String) -> Unit) {
    val bytes = File(dir, "db.sqlite").length()
    if (bytes <= STORE_MAX_BYTES) return
    val deleted = dir.deleteRecursively()
    log("oversized store: bytes=$bytes deleted=$deleted")
}

/**
 * Opens the local DBlayer database once at app start. Local-only mode:
 * no endpoint, no transport, rows live in SQLite. Screens wait on [ready];
 * a failed open completes it anyway so screens show their error state.
 */
object DblayerStore {

    private const val TAG = "TushflixDblayer"
    private var readyDeferred = CompletableDeferred<Unit>()

    val ready: CompletableDeferred<Unit> get() = readyDeferred

    suspend fun open(app: TushflixApp) {
        val dir = File(app.filesDir, "dblayer")
        val path = File(dir, "db.sqlite").absolutePath
        try {
            withContext(Dispatchers.IO) { dropOversizedStore(dir) { Log.w(TAG, it) } }
            DBlayer.open(
                context = app,
                modelsJson = modelsJSON,
                path = path,
                uploadNotification = UploadNotification(
                    app.getString(R.string.upload_channel_title),
                    app.getString(R.string.upload_channel_text),
                    android.R.drawable.ic_menu_upload,
                ),
            )
            Log.i(TAG, "opened: path=$path")
        } catch (e: Exception) {
            Log.e(TAG, "open failed: path=$path", e)
        } finally {
            readyDeferred.complete(Unit)
        }
    }
}