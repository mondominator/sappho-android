package com.sappho.audiobooks.sync

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.NetworkType
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

@HiltWorker
class ProgressSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val replayer: PendingProgressReplayer
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "ProgressSyncWorker"
        private const val WORK_NAME = "progress_sync"

        /**
         * One run sends the whole queue, so one waiting job is enough. [now] is
         * for when the server is known to be reachable: it replaces a job that
         * waits out its delay after a failure.
         */
        fun enqueue(context: Context, now: Boolean = false) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val workRequest = OneTimeWorkRequestBuilder<ProgressSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    30000L, // 30 seconds minimum backoff
                    TimeUnit.MILLISECONDS
                )
                .build()

            WorkManager.getInstance(context)
                .enqueueUniqueWork(
                    WORK_NAME,
                    // Cancelling a run is harmless: an entry stays queued until the
                    // server confirmed it, and sending it twice changes nothing.
                    if (now) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                    workRequest
                )
        }
    }

    override suspend fun doWork(): Result {
        return try {
            var outcome = replayer.replayAll()
            // Queued while this run was sending: nothing else was scheduled for it.
            if (!outcome.needsRetry && replayer.hasWaiting()) outcome = replayer.replayAll()
            Log.d(TAG, "Progress sync: ${outcome.synced} synced, ${outcome.dropped} dropped, ${outcome.retryable} to retry")
            // Unreachable server / 5xx: retry with backoff instead of FAILED,
            // which would strand the queue until something new is enqueued.
            if (outcome.needsRetry) Result.retry() else Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Progress sync worker failed", e)
            Result.retry()
        }
    }
}
