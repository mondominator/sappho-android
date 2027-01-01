package com.sappho.audiobooks.sync

import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.domain.model.Progress
import com.sappho.audiobooks.download.DownloadManager
import com.sappho.audiobooks.service.PlaybackController
import com.sappho.audiobooks.service.PlayerState
import javax.inject.Inject
import javax.inject.Singleton

/** Takes the finished mark or the progress off a book: on the server, and in everything this phone remembers of it. */
@Singleton
class FinishedMark @Inject constructor(
    private val api: SapphoApi,
    private val downloadManager: DownloadManager,
    private val playerState: PlayerState,
    private val playbackController: PlaybackController
) {
    /** Where the book is now, or null when the server refused (an older one has no such route). */
    suspend fun remove(audiobookId: Int): Progress? {
        val response = api.removeFinished(audiobookId)
        val progress = response.body()?.takeIf { response.isSuccessful } ?: return null
        bringBack(audiobookId, progress.position)
        return progress
    }

    /** Forgets how far the book was listened to. False when the server refused. */
    suspend fun clearProgress(audiobookId: Int): Boolean {
        if (!api.clearProgress(audiobookId).isSuccessful) return false
        bringBack(audiobookId, 0)
        return true
    }

    private fun bringBack(audiobookId: Int, position: Int) {
        downloadManager.onFinishedMarkRemoved(audiobookId, position)

        // A waiting player would put its old place back on the next play (at the
        // end of the book, finish it again). One that is playing keeps its place.
        val isPlaying = if (playbackController.isCasting()) playbackController.castIsPlaying else playerState.isPlaying
        if (playerState.currentAudiobook.value?.id == audiobookId && !isPlaying.value) {
            playbackController.pauseAt(position.toLong())
            playerState.updatePosition(position.toLong())
        }
    }
}
