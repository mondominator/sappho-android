package com.sappho.audiobooks.presentation.player

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.repository.AuthRepository
import com.sappho.audiobooks.domain.model.Audiobook
import com.sappho.audiobooks.domain.model.Chapter
import com.sappho.audiobooks.domain.model.ListeningSession
import com.sappho.audiobooks.domain.model.Progress
import com.sappho.audiobooks.download.DownloadManager
import com.sappho.audiobooks.service.AudioPlaybackService
import com.sappho.audiobooks.service.PlayerState
import com.sappho.audiobooks.sync.ProgressPolicy
import com.sappho.audiobooks.cast.CastHelper
import com.sappho.audiobooks.cast.CastManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PlayerViewModel @Inject constructor(
    application: Application,
    private val api: SapphoApi,
    private val authRepository: AuthRepository,
    private val sharedPlayerState: PlayerState,
    private val downloadManager: DownloadManager,
    private val castHelper: CastHelper,
    private val castManager: CastManager,
    /** Routes transport controls to the cast receiver or the local player. */
    val playbackController: com.sappho.audiobooks.service.PlaybackController,
    private val downloadFreshnessChecker: com.sappho.audiobooks.download.DownloadFreshnessChecker
) : AndroidViewModel(application) {

    private val _audiobook = MutableStateFlow<Audiobook?>(null)
    val audiobook: StateFlow<Audiobook?> = _audiobook

    private val _chapters = MutableStateFlow<List<Chapter>>(emptyList())
    val chapters: StateFlow<List<Chapter>> = _chapters

    private val _playerState = MutableStateFlow<PlayerState?>(null)
    val playerState: StateFlow<PlayerState?> = _playerState

    private val _serverUrl = MutableStateFlow<String?>(null)
    val serverUrl: StateFlow<String?> = _serverUrl

    private val _listeningSessions = MutableStateFlow<List<ListeningSession>>(emptyList())
    val listeningSessions: StateFlow<List<ListeningSession>> = _listeningSessions

    private val _historyLoading = MutableStateFlow(false)
    val historyLoading: StateFlow<Boolean> = _historyLoading

    init {
        _serverUrl.value = authRepository.getServerUrlSync()
        _playerState.value = sharedPlayerState
    }

    /**
     * [startPosition] null means the saved progress, or [offlinePosition] when
     * the server doesn't answer. 0 is the start of the book.
     */
    fun loadAndStartPlayback(audiobookId: Int, startPosition: Int?, offlinePosition: Int = 0) {
        viewModelScope.launch {
            var book: Audiobook? = null
            // Where the book is by what the server says now
            var onServer: Progress? = null

            // Try to load from server first
            try {
                val response = api.getAudiobook(audiobookId)
                if (response.isSuccessful) {
                    book = response.body()
                    onServer = book?.progress
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
            }

            // Online and downloaded: make sure the local file still matches the
            // server's (bounded probe). A stale copy is skipped for streaming.
            if (book != null && downloadManager.isDownloaded(audiobookId)) {
                authRepository.getServerUrlSync()?.let { url ->
                    downloadFreshnessChecker.checkAndMark(url, audiobookId)
                }
            }

            // Fall back to downloaded data if server failed
            if (book == null) {
                val downloadedBook = downloadManager.getDownloadedBook(audiobookId)
                book = downloadedBook?.audiobook
            }

            // Defense-in-depth: if we still have no position, fetch progress separately
            if (startPosition == null && book?.progress == null) {
                try {
                    val progressResponse = api.getProgress(audiobookId)
                    if (progressResponse.isSuccessful) {
                        onServer = progressResponse.body()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }

            val actualStartPosition = startPosition
                ?: offlinePosition.takeIf { it > 0 && onServer == null }
                ?: savedPlace(audiobookId, onServer, book?.progress)
            onServer?.let { downloadManager.onServerPlace(audiobookId, it.position) }

            _audiobook.value = book

            book?.let {

                // Check if we're currently casting
                if (castManager.isCasting()) {
                    val serverUrl = authRepository.getServerUrlSync()
                    if (serverUrl != null) {
                        // Load the new audiobook on the cast device
                        castManager.castAudiobook(
                            audiobook = it,
                            streamUrl = "$serverUrl/api/audiobooks/${it.id}/stream",
                            coverUrl = if (it.coverImage != null) com.sappho.audiobooks.util.buildCoverUrl(serverUrl, it.id) else null,
                            positionSeconds = actualStartPosition.toLong()
                        )
                        // Also update the shared player state with the new audiobook info
                        sharedPlayerState.updateAudiobook(it)
                    }
                } else {
                    // Not casting - use local playback
                    // Start the service
                    val context = getApplication<Application>()
                    // ACTION_PREPARE_PLAYBACK makes the service call startForeground()
                    // immediately in onStartCommand, before anything can bail out.
                    val serviceIntent = Intent(context, AudioPlaybackService::class.java)
                        .setAction(AudioPlaybackService.ACTION_PREPARE_PLAYBACK)
                    context.startForegroundService(serviceIntent)

                    // Wait for service to be ready with retry logic
                    var retries = 0
                    val maxRetries = 20 // 2 seconds max wait
                    while (AudioPlaybackService.instance == null && retries < maxRetries) {
                        kotlinx.coroutines.delay(100)
                        retries++
                    }

                    val service = AudioPlaybackService.instance
                    if (service != null) {
                        service.loadAndPlay(it, actualStartPosition, isConfirmed = startPosition != null || onServer != null)
                    } else {
                        android.util.Log.e("PlayerViewModel", "Failed to get AudioPlaybackService instance after ${retries * 100}ms")
                    }
                }
            }
        }
    }

    /** Where the player stopped in the book, or 0 when it had another one. */
    private fun placeHere(audiobookId: Int): Int =
        if (sharedPlayerState.currentAudiobook.value?.id == audiobookId) sharedPlayerState.currentPosition.value.toInt() else 0

    /** Where the book goes on: [stored] is what this phone has, for when the server didn't answer. */
    private fun savedPlace(audiobookId: Int, onServer: Progress?, stored: Progress?): Int {
        val waiting = downloadManager.pendingProgress.value[audiobookId]
        val latest = ProgressPolicy.latestPlace(onServer ?: stored, waiting)
        val here = placeHere(audiobookId)
        if (onServer == null || latest?.completed == 1 || here == 0) return latest?.position ?: 0
        return ProgressPolicy.placeToResume(here, null, downloadManager.knownServerPlace(audiobookId), onServer, waiting)
    }

    fun loadAudiobookDetails(audiobookId: Int) {
        viewModelScope.launch {
            var book: Audiobook? = null

            // Try to load from server first
            try {
                val response = api.getAudiobook(audiobookId)
                if (response.isSuccessful) {
                    book = response.body()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
            }

            // Fall back to downloaded data if server failed
            if (book == null) {
                val downloadedBook = downloadManager.getDownloadedBook(audiobookId)
                book = downloadedBook?.audiobook
            }

            _audiobook.value = book
        }
    }

    fun checkForUpdatedProgress(audiobookId: Int) {
        viewModelScope.launch {
            try {
                val response = api.getProgress(audiobookId)
                if (!response.isSuccessful) return@launch
                val onServer = response.body() ?: return@launch
                val progress = ProgressPolicy.latestPlace(
                    onServer,
                    downloadManager.pendingProgress.value[audiobookId]
                ) ?: return@launch

                // Don't override display for completed books
                if (progress.completed == 1) return@launch

                val localPosition = sharedPlayerState.currentPosition.value
                val service = AudioPlaybackService.instance

                // If actively playing, don't interrupt
                if (service != null && service.isCurrentlyPlaying()) return@launch

                // Service is dead — update PlayerState directly so UI shows
                // correct position and play button restart uses the right value
                if (service == null) {
                    val serverPosition = savedPlace(audiobookId, onServer, stored = null).toLong()
                    downloadManager.onServerPlace(audiobookId, onServer.position)
                    if (serverPosition > 0 && serverPosition != localPosition) {
                        sharedPlayerState.updatePosition(serverPosition)
                    }
                    // Restore duration if missing (e.g. PlayerState was fully cleared)
                    if (sharedPlayerState.duration.value == 0L) {
                        val book = _audiobook.value
                        if (book?.duration != null && book.duration > 0) {
                            sharedPlayerState.updateDuration(book.duration.toLong())
                        }
                    }
                    // Mark state as freshly reconciled so togglePlayPauseWithGuard
                    // doesn't redundantly fetch progress again
                    sharedPlayerState.updateLastActiveTimestamp()
                    return@launch
                }

                // Service alive but paused — it may still hold another book
                if (sharedPlayerState.currentAudiobook.value?.id == audiobookId) service.catchUp(onServer)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Network failure — keep showing current state
            }
        }
    }

    fun togglePlayPauseWithGuard(audiobookId: Int) {
        // A running service asks the server itself after a longer pause
        if (AudioPlaybackService.instance?.togglePlayPause() == true) return

        // The service was stopped — fetch server progress first, then play
        viewModelScope.launch {
            val here = placeHere(audiobookId)
            val progress = try {
                api.getProgress(audiobookId).takeIf { it.isSuccessful }?.body()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null // Network failed — use local position
            }
            if (progress == null) {
                loadAndStartPlayback(audiobookId, null, offlinePosition = here)
                return@launch
            }
            val place = ProgressPolicy.placeToResume(
                here = here,
                saved = null,
                known = downloadManager.knownServerPlace(audiobookId),
                server = progress,
                waiting = downloadManager.pendingProgress.value[audiobookId]
            )
            downloadManager.onServerPlace(audiobookId, progress.position)
            loadAndStartPlayback(audiobookId, place.takeIf { it > 0 })
        }
    }

    fun loadListeningSessions(audiobookId: Int) {
        viewModelScope.launch {
            _historyLoading.value = true
            try {
                val response = api.getListeningSessions(audiobookId)
                if (response.isSuccessful) {
                    _listeningSessions.value = response.body()?.sessions ?: emptyList()
                }
            } catch (e: CancellationException) {
                _historyLoading.value = false
                throw e
            } catch (_: Exception) { }
            _historyLoading.value = false
        }
    }

    fun loadChapters(audiobookId: Int) {
        viewModelScope.launch {
            try {
                val response = api.getChapters(audiobookId)
                if (response.isSuccessful) {
                    _chapters.value = response.body() ?: emptyList()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Offline - try to load chapters from downloaded data
                val downloadedBook = downloadManager.getDownloadedBook(audiobookId)
                if (downloadedBook != null && downloadedBook.chapters.isNotEmpty()) {
                    _chapters.value = downloadedBook.chapters
                }
            }
        }
    }
}
