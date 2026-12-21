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
import kotlinx.coroutines.withTimeoutOrNull
import pub.tushflix.TushflixApp

/** What the launcher's INITIALIZE_PROGRAMS broadcast triggers. */
enum class InitializeAction { FULL_SYNC, DEFAULT_CHANNEL_ONLY }

/** A valid token -> sync rows too; otherwise only the empty default channel the launcher can show. */
fun initializeAction(hasValidToken: Boolean): InitializeAction =
    if (hasValidToken) InitializeAction.FULL_SYNC else InitializeAction.DEFAULT_CHANNEL_ONLY

/**
 * Launcher broadcasts: INITIALIZE_PROGRAMS after install (a default channel created here is shown on
 * Home) and the removals of rows by the user. PREVIEW_PROGRAM_ADDED_TO_WATCH_NEXT needs no work.
 */
class InitializeProgramsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as TushflixApp
        val work: suspend () -> Unit = when (intent.action) {
            TvContractCompat.ACTION_INITIALIZE_PROGRAMS -> ({ initialize(app) })
            TvContractCompat.ACTION_WATCH_NEXT_PROGRAM_BROWSABLE_DISABLED ->
                removal(app, intent, TvContractCompat.EXTRA_WATCH_NEXT_PROGRAM_ID, playNext = true)
            TvContractCompat.ACTION_PREVIEW_PROGRAM_BROWSABLE_DISABLED ->
                removal(app, intent, TvContractCompat.EXTRA_PREVIEW_PROGRAM_ID, playNext = false)
            else -> return
        }
        val pending = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                HomeChannels.guardProvider("receiver ${intent.action}") { work() }
            } finally {
                pending.finish()
                scope.cancel()
            }
        }
    }

    private fun removal(app: TushflixApp, intent: Intent, extra: String, playNext: Boolean): suspend () -> Unit = {
        val programId = intent.getLongExtra(extra, -1L)
        if (programId >= 0) HomeChannelsSync.channels(app).remove(programId, playNext)
    }

    private suspend fun initialize(app: TushflixApp) {
        val channels = HomeChannelsSync.channels(app)
        if (initializeAction(app.authRepository.isTokenValid()) == InitializeAction.FULL_SYNC) {
            // A broadcast must finish in time: a slow network is left to the periodic job.
            withTimeoutOrNull(REFRESH_BUDGET_MS) { HomeChannelsSync.refreshAndPublish(app) }
        }
        // A sync without a session creates nothing: ensure the default channel in both cases.
        Log.i(TAG, "initialize programs: channels=${channels.ensureChannels(listOf(HomeChannel.NEW))}")
    }

    private companion object {
        const val TAG = "InitPrograms"
        const val REFRESH_BUDGET_MS = 8_000L
    }
}
