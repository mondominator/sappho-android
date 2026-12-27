package com.sappho.audiobooks.notifications

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

/** Runs every now and then while [PhoneNotifications] is on. */
@HiltWorker
class NotificationCheckWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val phoneNotifications: PhoneNotifications
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        try {
            phoneNotifications.check()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The server is out of reach or restarting: the next check is soon enough.
            Log.d(TAG, "Check failed: ${e.javaClass.simpleName}")
        }
        return Result.success()
    }

    private companion object {
        const val TAG = "NotificationCheck"
    }
}
