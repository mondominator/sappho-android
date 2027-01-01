package com.sappho.audiobooks.download

import android.content.Context
import android.util.Log
import com.sappho.audiobooks.data.repository.AuthRepository
import com.sappho.audiobooks.service.DownloadService
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** A book that somebody wants on the phone. [account] is an AccountKey. */
class DownloadRequest(val audiobookId: Int, val title: String, val author: String, val account: String?) {
    val askedAt = System.nanoTime()
}

/**
 * Downloads that were not done when the server refused the sign-in, or when the
 * system stopped them. They go on when the same person signs in again or opens
 * the app, and end when somebody else signs in or when that person signs out.
 * Kept as long as the app runs, like the queue itself.
 */
@Singleton
class KeptDownloads @Inject constructor(
    @ApplicationContext private val context: Context,
    private val authRepository: AuthRepository
) {
    private val requests = mutableMapOf<Int, DownloadRequest>()

    /** Signed out by the person: what the service hands in after that is not kept. */
    private var isForgetting = false

    init {
        // AuthRepository calls it in its lock, so it is never asked in ours.
        authRepository.addAccountChangeListener { authRepository.getAccountKeySync()?.let(::signedIn) }
    }

    @Synchronized
    fun keep(request: DownloadRequest) {
        if (request.account != null && !isForgetting) requests[request.audiobookId] = request
    }

    /** It was asked for again. */
    @Synchronized
    fun started(audiobookId: Int) {
        requests.remove(audiobookId)
    }

    /** The person signs out. */
    @Synchronized
    fun forget() {
        isForgetting = true
        requests.clear()
    }

    /** The app is on screen: only then may a download start. */
    fun appOpened() {
        authRepository.getAccountKeySync()?.let(::startAgain)
    }

    private fun signedIn(account: String) {
        synchronized(this) { isForgetting = false }
        startAgain(account)
    }

    private fun startAgain(account: String) {
        val again = synchronized(this) {
            requests.values.filter { it.account == account }.sortedBy { it.askedAt }.also { requests.clear() }
        }
        for (request in again) {
            try {
                DownloadService.startDownload(context, request.audiobookId, request.title, request.author, account)
            } catch (e: IllegalStateException) {
                // Not allowed while the app is in the background; people sign in when it is open.
                Log.w(TAG, "Could not go on with the download of book ${request.audiobookId}", e)
            }
        }
    }

    private companion object {
        const val TAG = "KeptDownloads"
    }
}
