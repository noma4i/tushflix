package pub.tushflix.tvhome

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import pub.tushflix.TushflixApp
import pub.tushflix.auth.SessionState
import java.util.concurrent.TimeUnit

/** Periodic and one-time home screen sync. Runs in the background: no browsable dialog here. */
class HomeChannelsWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as TushflixApp
        // Spec M3.10: the app may be closed for days; the job keeps the cache inside the free space.
        app.cacheKeeper.check()
        // The worker renews the session like the app does, and never opens UI: it only fails or retries.
        return when (app.authRepository.ensureSession()) {
            SessionState.Valid -> {
                app.apiClient.setAuthToken(app.authRepository.getAccessToken())
                HomeChannelsSync.refreshAndPublish(app)
                HomeChannelsSync.refreshDetails(app)
                Result.success()
            }
            SessionState.Offline -> Result.retry()
            SessionState.NeedsActivation -> Result.success()
        }
    }

    companion object {
        private const val UNIQUE_NAME = "tvhome_sync"
        private const val PERIOD_HOURS = 3L
        private const val ONCE_NAME = "tvhome_sync_once"
        private const val ONCE_DELAY_SEC = 10L

        private val networkRequired = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** The same work once, 10 s from now, network required; a pending one is kept. */
        fun runOnce(context: Context) {
            val request = OneTimeWorkRequestBuilder<HomeChannelsWorker>()
                .setInitialDelay(ONCE_DELAY_SEC, TimeUnit.SECONDS)
                .setConstraints(networkRequired)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(ONCE_NAME, ExistingWorkPolicy.KEEP, request)
        }

        /** Unique periodic work, network required. UPDATE changes the period of an older scheduled job. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<HomeChannelsWorker>(PERIOD_HOURS, TimeUnit.HOURS)
                .setConstraints(networkRequired)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
