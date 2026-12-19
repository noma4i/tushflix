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
import pub.tushflix.data.TokenStore
import java.util.concurrent.TimeUnit

/** Periodic home screen sync. Runs in the background: no browsable dialog here. */
class HomeChannelsWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as TushflixApp
        if (!app.authRepository.isTokenValid()) return Result.success()
        HomeChannels(app, app.apiClient.catalog, TokenStore(app)).sync(requestBrowsable = false)
        return Result.success()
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
