package pub.tushflix.tvhome

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import pub.tushflix.TushflixApp
import pub.tushflix.auth.SessionState
import java.util.concurrent.TimeUnit

/** Periodic home screen sync. Runs in the background: no browsable dialog here. */
class HomeChannelsWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as TushflixApp
        // The worker renews the session like the app does, and never opens UI: it only fails or retries.
        return when (app.authRepository.ensureSession()) {
            SessionState.Valid -> {
                app.apiClient.setAuthToken(app.authRepository.getAccessToken())
                HomeChannelsSync.refreshAndPublish(app)
                Result.success()
            }
            SessionState.Offline -> Result.retry()
            SessionState.NeedsActivation -> Result.success()
        }
    }

    companion object {
        private const val UNIQUE_NAME = "tvhome_sync"
        private const val PERIOD_HOURS = 6L

        /** Unique periodic work, network required. KEEP leaves a scheduled job as it is. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<HomeChannelsWorker>(PERIOD_HOURS, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
