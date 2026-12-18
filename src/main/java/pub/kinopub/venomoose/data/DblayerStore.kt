package pub.kinopub.venomoose.data

import android.util.Log
import com.noma4i.dblayer.DBlayer
import com.noma4i.dblayer.UploadNotification
import com.noma4i.dblayer.models.modelsJSON
import pub.kinopub.venomoose.R
import pub.kinopub.venomoose.VenomooseApp
import kotlinx.coroutines.CompletableDeferred
import java.io.File

/**
 * Opens the local DBlayer database once at app start. Local-only mode:
 * no endpoint, no transport, rows live in SQLite. Screens wait on [ready];
 * a failed open completes it anyway so screens show their error state.
 */
object DblayerStore {

    private const val TAG = "VenomooseDblayer"
    private var readyDeferred = CompletableDeferred<Unit>()

    val ready: CompletableDeferred<Unit> get() = readyDeferred

    suspend fun open(app: VenomooseApp) {
        val path = File(app.filesDir, "dblayer/db.sqlite").absolutePath
        try {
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