package com.sappho.audiobooks.sync

import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.domain.model.Progress
import com.sappho.audiobooks.download.DownloadManager
import com.sappho.audiobooks.service.PlaybackController
import com.sappho.audiobooks.service.PlayerState
import javax.inject.Inject
import javax.inject.Singleton

/** Takes the finished mark off a book: on the server, and in everything this phone remembers of it. */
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
        downloadManager.onFinishedMarkRemoved(audiobookId, progress.position)

        // A player left at the end of the book would finish it again on the
        // next play. One that is playing keeps its own place.
        val isPlaying = if (playbackController.isCasting()) playbackController.castIsPlaying else playerState.isPlaying
        if (playerState.currentAudiobook.value?.id == audiobookId && !isPlaying.value) {
            playbackController.pauseAt(progress.position.toLong())
            playerState.updatePosition(progress.position.toLong())
        }
        return progress
    }
}
