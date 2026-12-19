package pub.tushflix.tvhome

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.tvprovider.media.tv.TvContractCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import pub.tushflix.TushflixApp
import pub.tushflix.data.TokenStore

/** What the launcher's INITIALIZE_PROGRAMS broadcast triggers. */
enum class InitializeAction { FULL_SYNC, DEFAULT_CHANNEL_ONLY }

/** A valid token -> sync rows too; otherwise only the empty default channel the launcher can show. */
fun initializeAction(hasValidToken: Boolean): InitializeAction =
    if (hasValidToken) InitializeAction.FULL_SYNC else InitializeAction.DEFAULT_CHANNEL_ONLY

/**
 * The launcher sends INITIALIZE_PROGRAMS after install: a default channel created here is shown on Home.
 * PREVIEW_PROGRAM_ADDED_TO_WATCH_NEXT needs no work, the launcher adds the program itself.
 */
class InitializeProgramsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            TvContractCompat.ACTION_INITIALIZE_PROGRAMS -> initialize(context)
            TvContractCompat.ACTION_PREVIEW_PROGRAM_ADDED_TO_WATCH_NEXT ->
                Log.i(TAG, "preview program added to watch next: no-op")
        }
    }

    private fun initialize(context: Context) {
        val app = context.applicationContext as TushflixApp
        val pending = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                val channels = HomeChannels(app, app.apiClient.catalog, TokenStore(app))
                if (initializeAction(app.authRepository.isTokenValid()) == InitializeAction.FULL_SYNC) {
                    channels.sync(requestBrowsable = false)
                }
                // sync() skips the channel when the fetch fails: ensure it exists in both cases.
                Log.i(TAG, "initialize programs: channel=${channels.ensureChannel()}")
            } catch (e: Exception) {
                Log.w(TAG, "initialize programs failed", e)
            } finally {
                pending.finish()
                scope.cancel()
            }
        }
    }

    private companion object {
        const val TAG = "InitPrograms"
    }
}
