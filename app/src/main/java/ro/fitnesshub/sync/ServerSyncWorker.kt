package ro.fitnesshub.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ro.fitnesshub.FitnessHubApp
import java.util.concurrent.TimeUnit

/**
 * Runs [ServerSync] in the background with WorkManager:
 *  - [syncSoon] after every change on the phone and at every sign-in,
 *  - [schedulePeriodic] every few hours, to get what other devices changed.
 * Both wait until there is a network connection (the constraint), and a failed pass is retried
 * later with growing pauses (30 s, 1 min, 2 min, …), even if the app was closed meanwhile.
 */
class ServerSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val sync = (applicationContext as FitnessHubApp).container.serverSync
        return when (sync.sync()) {
            ServerSync.Result.Done, ServerSync.Result.Skipped -> Result.success()
            ServerSync.Result.RetryLater -> if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
            ServerSync.Result.Failed -> Result.failure()
        }
    }

    companion object {
        private const val ONE_OFF = "server-sync"
        private const val PERIODIC = "server-sync-periodic"
        private const val MAX_ATTEMPTS = 10

        private val needsNetwork = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /**
         * Asks for a sync as soon as there is a network. APPEND_OR_REPLACE: if a sync is already
         * running, this one runs after it, so a change saved during a sync isn't left behind.
         */
        fun syncSoon(context: Context) {
            val request = OneTimeWorkRequestBuilder<ServerSyncWorker>()
                .setConstraints(needsNetwork)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(ONE_OFF, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }

        /** Safe to call on every start: an existing schedule is kept. */
        fun schedulePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<ServerSyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(needsNetwork)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
