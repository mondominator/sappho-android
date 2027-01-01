package com.sappho.audiobooks.presentation.detail

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sappho.audiobooks.data.remote.AudiobookRecapResponse
import com.sappho.audiobooks.data.remote.AudiobookUpdateRequest
import com.sappho.audiobooks.data.remote.AverageRating
import com.sappho.audiobooks.data.remote.ChapterUpdate
import com.sappho.audiobooks.data.remote.ChapterUpdateRequest
import com.sappho.audiobooks.data.remote.Collection
import com.sappho.audiobooks.data.remote.FetchChaptersRequest
import com.sappho.audiobooks.data.remote.MetadataSearchResult
import com.sappho.audiobooks.data.remote.RatingRequest
import com.sappho.audiobooks.data.remote.ReviewItem
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.domain.model.DeleteFileRequest
import com.sappho.audiobooks.data.remote.UserRating
import com.sappho.audiobooks.data.repository.AuthRepository
import com.sappho.audiobooks.domain.model.Audiobook
import com.sappho.audiobooks.domain.model.DirectoryFile
import com.sappho.audiobooks.domain.model.Chapter
import com.sappho.audiobooks.domain.model.Progress
import com.sappho.audiobooks.service.DownloadService
import com.sappho.audiobooks.service.PlayerState
import com.sappho.audiobooks.sync.ProgressPolicy
import com.sappho.audiobooks.download.DownloadManager
import com.sappho.audiobooks.util.NetworkMonitor
import com.sappho.audiobooks.util.parseApiErrorMessage
import com.sappho.audiobooks.domain.model.ConversionJob
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AudiobookDetailViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: SapphoApi,
    private val authRepository: AuthRepository,
    val playerState: PlayerState,
    private val downloadManager: DownloadManager,
    private val networkMonitor: NetworkMonitor,
    private val downloadFreshnessChecker: com.sappho.audiobooks.download.DownloadFreshnessChecker,
    /** Routes play/pause and seeks to the cast receiver or the local player. */
    val playbackController: com.sappho.audiobooks.service.PlaybackController,
    private val finishedMark: com.sappho.audiobooks.sync.FinishedMark,
    private val pendingProgressReplayer: com.sappho.audiobooks.sync.PendingProgressReplayer
) : ViewModel() {

    companion object {
        private const val TAG = "AudiobookDetailVM"
    }

    // Expose only the download state the UI needs — not the manager itself
    val downloadStates: StateFlow<Map<Int, com.sappho.audiobooks.download.DownloadState>> =
        downloadManager.downloadStates

    fun isDownloaded(audiobookId: Int): Boolean = downloadManager.isDownloaded(audiobookId)

    private val _audiobook = MutableStateFlow<Audiobook?>(null)
    val audiobook: StateFlow<Audiobook?> = _audiobook

    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress

    // Track if progress has been confirmed (loaded from server or merged with pending)
    private val _isProgressLoading = MutableStateFlow(true)
    val isProgressLoading: StateFlow<Boolean> = _isProgressLoading

    private val _chapters = MutableStateFlow<List<Chapter>>(emptyList())
    val chapters: StateFlow<List<Chapter>> = _chapters

    private val _files = MutableStateFlow<List<DirectoryFile>>(emptyList())
    val files: StateFlow<List<DirectoryFile>> = _files

    private val _serverUrl = MutableStateFlow<String?>(null)
    val serverUrl: StateFlow<String?> = _serverUrl

    // Cover version for cache busting - increment after metadata updates
    private val _coverVersion = MutableStateFlow(0L)
    val coverVersion: StateFlow<Long> = _coverVersion

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading

    private val _isOffline = MutableStateFlow(!networkMonitor.isOnline.value)
    val isOffline: StateFlow<Boolean> = _isOffline

    private val _isFavorite = MutableStateFlow(false)
    val isFavorite: StateFlow<Boolean> = _isFavorite

    private val _isTogglingFavorite = MutableStateFlow(false)
    val isTogglingFavorite: StateFlow<Boolean> = _isTogglingFavorite

    private val _userRating = MutableStateFlow<Int?>(null)
    val userRating: StateFlow<Int?> = _userRating

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage

    private val _averageRating = MutableStateFlow<AverageRating?>(null)
    val averageRating: StateFlow<AverageRating?> = _averageRating

    private val _reviews = MutableStateFlow<List<ReviewItem>>(emptyList())
    val reviews: StateFlow<List<ReviewItem>> = _reviews

    private val _userReviewText = MutableStateFlow("")
    val userReviewText: StateFlow<String> = _userReviewText

    private val _currentUserId = MutableStateFlow<Int?>(null)
    val currentUserId: StateFlow<Int?> = _currentUserId

    private val _isUpdatingRating = MutableStateFlow(false)
    val isUpdatingRating: StateFlow<Boolean> = _isUpdatingRating

    private val _isSavingMetadata = MutableStateFlow(false)
    val isSavingMetadata: StateFlow<Boolean> = _isSavingMetadata

    private val _metadataSaveResult = MutableStateFlow<String?>(null)
    val metadataSaveResult: StateFlow<String?> = _metadataSaveResult

    private val _isSearchingMetadata = MutableStateFlow(false)
    val isSearchingMetadata: StateFlow<Boolean> = _isSearchingMetadata

    private val _metadataSearchResults = MutableStateFlow<List<MetadataSearchResult>>(emptyList())
    val metadataSearchResults: StateFlow<List<MetadataSearchResult>> = _metadataSearchResults

    private val _metadataSearchError = MutableStateFlow<String?>(null)
    val metadataSearchError: StateFlow<String?> = _metadataSearchError

    private val _isEmbeddingMetadata = MutableStateFlow(false)
    val isEmbeddingMetadata: StateFlow<Boolean> = _isEmbeddingMetadata

    private val _embedMetadataResult = MutableStateFlow<String?>(null)
    val embedMetadataResult: StateFlow<String?> = _embedMetadataResult

    private val _isSavingChapters = MutableStateFlow(false)
    val isSavingChapters: StateFlow<Boolean> = _isSavingChapters

    private val _chapterSaveResult = MutableStateFlow<String?>(null)
    val chapterSaveResult: StateFlow<String?> = _chapterSaveResult

    private val _isFetchingChapters = MutableStateFlow(false)
    val isFetchingChapters: StateFlow<Boolean> = _isFetchingChapters

    private val _fetchChaptersResult = MutableStateFlow<String?>(null)
    val fetchChaptersResult: StateFlow<String?> = _fetchChaptersResult

    // Collection picker state and actions shared with other screens (L3 dedup)
    private val bookCollectionsController =
        com.sappho.audiobooks.presentation.components.BookCollectionsController(api, viewModelScope, TAG)
    val collections: StateFlow<List<Collection>> = bookCollectionsController.collections
    val bookCollections: StateFlow<Set<Int>> = bookCollectionsController.bookCollections
    val lockedCollections: StateFlow<Set<Int>> = bookCollectionsController.lockedCollections
    val isLoadingCollections: StateFlow<Boolean> = bookCollectionsController.isLoadingCollections

    fun loadCollectionsForBook(bookId: Int) =
        bookCollectionsController.loadCollectionsForBook(bookId)

    fun toggleBookInCollection(collectionId: Int, bookId: Int) =
        bookCollectionsController.toggleBookInCollection(collectionId, bookId)

    fun createCollectionAndAddBook(name: String, bookId: Int, isPublic: Boolean = false, allowAdds: Boolean = false) =
        bookCollectionsController.createCollectionAndAddBook(name, bookId, isPublic, allowAdds)

    // AI Recap (Catch Up)
    private val _isAiConfigured = MutableStateFlow(false)
    val isAiConfigured: StateFlow<Boolean> = _isAiConfigured

    private val _recap = MutableStateFlow<AudiobookRecapResponse?>(null)
    val recap: StateFlow<AudiobookRecapResponse?> = _recap

    private val _isLoadingRecap = MutableStateFlow(false)
    val isLoadingRecap: StateFlow<Boolean> = _isLoadingRecap

    private val _recapError = MutableStateFlow<String?>(null)
    val recapError: StateFlow<String?> = _recapError

    private val _previousBookCompleted = MutableStateFlow(false)
    val previousBookCompleted: StateFlow<Boolean> = _previousBookCompleted

    init {
        _serverUrl.value = authRepository.getServerUrlSync()
        observeNetwork()
    }

    private fun observeNetwork() {
        viewModelScope.launch {
            networkMonitor.isOnline.collectLatest { isOnline ->
                _isOffline.value = !isOnline
            }
        }
    }

    fun loadAudiobook(id: Int) {
        viewModelScope.launch {
            _isLoading.value = true
            _isProgressLoading.value = true

            // Seed from downloaded data first (if we have it) so a downloaded
            // book's detail screen is usable immediately — even when the device
            // is online but the SERVER is unreachable, where the refresh below
            // would otherwise block on a long socket timeout and hang the screen.
            val downloadedBook = downloadManager.getDownloadedBook(id)
            if (downloadedBook != null) {
                _audiobook.value = downloadedBook.audiobook
                _chapters.value = downloadedBook.chapters

                // Check for pending progress that may be more recent than downloaded data
                val pendingProgress = downloadManager.pendingProgress.value[id]
                if (pendingProgress != null) {
                    // Use pending progress if it exists (more recent than downloaded data)
                    _progress.value = Progress(
                        position = pendingProgress.position,
                        completed = downloadedBook.audiobook.progress?.completed ?: 0
                    )
                } else {
                    _progress.value = downloadedBook.audiobook.progress
                }
                _isProgressLoading.value = false
                _isLoading.value = false
            }

            // Device offline — nothing to refresh from the server.
            if (!networkMonitor.isOnline.value) {
                _isProgressLoading.value = false
                _isLoading.value = false
                return@launch
            }

            try {
                // Load audiobook
                val response = api.getAudiobook(id)
                if (response.isSuccessful) {
                    response.body()?.let { book ->
                        _audiobook.value = book
                        _isFavorite.value = book.isFavorite
                        if (downloadManager.isDownloaded(book.id)) refreshIfStale(book)
                    } ?: run {
                        _errorMessage.value = "Invalid response from server"
                    }
                } else {
                    val remoteMessage = com.sappho.audiobooks.util.RemoteErrors.messageFor(
                        com.sappho.audiobooks.util.parseApiErrorCode(response.errorBody()?.string())
                    )
                    _errorMessage.value = remoteMessage ?: when (response.code()) {
                        404 -> "Audiobook not found"
                        401 -> "Authentication required"
                        else -> "Failed to load audiobook (${response.code()})"
                    }
                }

                // Load user's rating
                try {
                    val ratingResponse = api.getUserRating(id)
                    if (ratingResponse.isSuccessful) {
                        val userRatingData = ratingResponse.body()
                        _userRating.value = userRatingData?.rating
                        _userReviewText.value = userRatingData?.review ?: ""
                        _currentUserId.value = userRatingData?.userId
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Rating is optional, don't show error to user
                    Log.e(TAG, "Failed to load rating", e)
                }

                // Load average rating
                try {
                    val avgResponse = api.getAverageRating(id)
                    if (avgResponse.isSuccessful) {
                        _averageRating.value = avgResponse.body()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to load average rating", e)
                }

                // Load reviews
                loadReviews(id)

                // Load progress separately - this is the authoritative source
                try {
                    val progressResponse = api.getProgress(id)
                    if (progressResponse.isSuccessful) {
                        _progress.value = ProgressPolicy.latestPlace(
                            progressResponse.body(),
                            downloadManager.pendingProgress.value[id]
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // If progress endpoint fails, check for pending progress
                    val pendingProgress = downloadManager.pendingProgress.value[id]
                    if (pendingProgress != null) {
                        _progress.value = Progress(
                            position = pendingProgress.position,
                            completed = _audiobook.value?.progress?.completed ?: 0
                        )
                    }
                } finally {
                    _isProgressLoading.value = false
                }

                // Load chapters
                try {
                    val chaptersResponse = api.getChapters(id)
                    if (chaptersResponse.isSuccessful) {
                        _chapters.value = chaptersResponse.body() ?: emptyList()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to load chapters", e)
                }

                // Load files
                try {
                    val filesResponse = api.getFiles(id)
                    if (filesResponse.isSuccessful) {
                        _files.value = filesResponse.body() ?: emptyList()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to load files", e)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Network error - fall back to the downloaded data seeded above
                // (if any), refreshing pending progress in case it changed.
                if (downloadedBook != null) {
                    _audiobook.value = downloadedBook.audiobook
                    _chapters.value = downloadedBook.chapters

                    // Check for pending progress that may be more recent
                    val pendingProgress = downloadManager.pendingProgress.value[id]
                    if (pendingProgress != null) {
                        _progress.value = Progress(
                            position = pendingProgress.position,
                            completed = downloadedBook.audiobook.progress?.completed ?: 0
                        )
                    } else {
                        _progress.value = downloadedBook.audiobook.progress
                    }
                }
                _isProgressLoading.value = false
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun markFinished() {
        viewModelScope.launch {
            _audiobook.value?.let { book ->
                try {
                    pendingProgressReplayer.finish(book.id)
                    loadAudiobook(book.id) // Reload to get updated progress
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to mark book as finished", e)
                }
            }
        }
    }

    /** Takes the finished mark off again; the book goes back to the place it was at. */
    fun markNotFinished(onFailed: () -> Unit = {}) {
        viewModelScope.launch {
            _audiobook.value?.let { book ->
                try {
                    val progress = finishedMark.remove(book.id)
                    if (progress == null) {
                        onFailed()
                        return@launch
                    }
                    _progress.value = progress
                    _audiobook.value = book.copy(progress = progress)
                    loadAudiobook(book.id) // Reload to get updated progress
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to mark book as not finished", e)
                    onFailed()
                }
            }
        }
    }

    fun clearProgress() {
        viewModelScope.launch {
            _audiobook.value?.let { book ->
                try {
                    finishedMark.clearProgress(book.id)
                    loadAudiobook(book.id) // Reload to get updated progress
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to clear progress", e)
                }
            }
        }
    }

    fun deleteAudiobook(onDeleted: () -> Unit) {
        viewModelScope.launch {
            _audiobook.value?.let { book ->
                try {
                    val response = api.deleteAudiobook(book.id)
                    if (response.isSuccessful) {
                        onDeleted()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to delete audiobook", e)
                }
            }
        }
    }

    private val _isRefreshingMetadata = MutableStateFlow(false)
    val isRefreshingMetadata: StateFlow<Boolean> = _isRefreshingMetadata

    private val _refreshMetadataResult = MutableStateFlow<String?>(null)
    val refreshMetadataResult: StateFlow<String?> = _refreshMetadataResult

    fun refreshMetadata() {
        viewModelScope.launch {
            _audiobook.value?.let { book ->
                if (_isRefreshingMetadata.value) return@launch
                _isRefreshingMetadata.value = true
                _refreshMetadataResult.value = null
                try {
                    val response = api.refreshMetadata(book.id)
                    if (response.isSuccessful) {
                        response.body()?.audiobook?.let { updatedBook ->
                            _audiobook.value = updatedBook
                            // Increment cover version to bust image cache
                            _coverVersion.value = System.currentTimeMillis()
                        }
                        _refreshMetadataResult.value = response.body()?.message ?: "Metadata refreshed"
                    } else {
                        _refreshMetadataResult.value = "Failed to refresh metadata"
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _refreshMetadataResult.value = e.message ?: "Error refreshing metadata"
                } finally {
                    _isRefreshingMetadata.value = false
                }
            }
        }
    }

    fun clearRefreshMetadataResult() {
        _refreshMetadataResult.value = null
    }

    private val _isConverting = MutableStateFlow(false)
    val isConverting: StateFlow<Boolean> = _isConverting

    private val _convertResult = MutableStateFlow<String?>(null)
    val convertResult: StateFlow<String?> = _convertResult

    private val _conversionProgress = MutableStateFlow<ConversionJob?>(null)
    val conversionProgress: StateFlow<ConversionJob?> = _conversionProgress

    private var conversionPollingJob: Job? = null

    fun convertToM4B() {
        viewModelScope.launch {
            _audiobook.value?.let { book ->
                if (_isConverting.value) return@launch
                _isConverting.value = true
                _convertResult.value = null
                _conversionProgress.value = null
                try {
                    val response = api.convertToM4B(book.id)
                    if (response.isSuccessful) {
                        val body = response.body()
                        val jobId = body?.jobId
                        if (jobId != null) {
                            // Show initial progress immediately
                            _conversionProgress.value = ConversionJob(
                                jobId = jobId,
                                status = body.status ?: "starting",
                                progress = 0,
                                message = body.message ?: "Conversion started",
                                audiobookTitle = book.title,
                                audiobookId = book.id,
                                error = null
                            )
                            // Start polling for progress
                            startConversionPolling(book.id)
                        } else {
                            // Fallback: no jobId returned, treat as immediate
                            _convertResult.value = body?.message ?: "Conversion started"
                            _isConverting.value = false
                        }
                    } else {
                        val errorMessage = parseApiErrorMessage(response)
                        _convertResult.value = "Failed to convert: ${errorMessage ?: "Unknown error"}"
                        _isConverting.value = false
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _convertResult.value = e.message ?: "Error converting to M4B"
                    _isConverting.value = false
                }
            }
        }
    }

    private fun startConversionPolling(audiobookId: Int) {
        conversionPollingJob?.cancel()
        conversionPollingJob = viewModelScope.launch {
            while (true) {
                delay(3000)
                try {
                    val response = api.getConversionStatus(audiobookId)
                    if (response.isSuccessful) {
                        val body = response.body()
                        if (body?.active == true && body.job != null) {
                            _conversionProgress.value = body.job
                            val status = body.job.status
                            if (status == "completed" || status == "failed" || status == "cancelled") {
                                handleConversionFinished(body.job, audiobookId)
                                break
                            }
                        } else {
                            // No active job — conversion finished between polls
                            _conversionProgress.value = null
                            _convertResult.value = "Conversion completed"
                            _isConverting.value = false
                            loadAudiobook(audiobookId)
                            break
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Network error during poll — keep trying
                    Log.w(TAG, "Conversion poll failed: ${e.message}")
                }
            }
        }
    }

    private fun handleConversionFinished(job: ConversionJob, audiobookId: Int) {
        _isConverting.value = false
        when (job.status) {
            "completed" -> {
                _convertResult.value = "Conversion completed successfully"
                loadAudiobook(audiobookId)
            }
            "failed" -> {
                _convertResult.value = "Conversion failed: ${job.error ?: job.message ?: "Unknown error"}"
            }
            "cancelled" -> {
                _convertResult.value = "Conversion cancelled"
            }
        }
        // Clear progress after a delay so the UI can show final state
        viewModelScope.launch {
            delay(3000)
            _conversionProgress.value = null
        }
    }

    fun cancelConversion() {
        viewModelScope.launch {
            val jobId = _conversionProgress.value?.jobId ?: return@launch
            try {
                api.cancelConversionJob(jobId)
                // Polling will pick up the cancelled status
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _convertResult.value = "Failed to cancel: ${e.message}"
            }
        }
    }

    fun clearConvertResult() {
        _convertResult.value = null
    }

    /**
     * Check if there's already an active conversion for this audiobook on load.
     */
    fun checkExistingConversion(audiobookId: Int) {
        viewModelScope.launch {
            try {
                val response = api.getConversionStatus(audiobookId)
                if (response.isSuccessful) {
                    val body = response.body()
                    if (body?.active == true && body.job != null) {
                        _conversionProgress.value = body.job
                        _isConverting.value = true
                        startConversionPolling(audiobookId)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Not critical — just means we won't show existing progress
            }
        }
    }

    /**
     * The server's file may have changed since this book was downloaded (e.g.
     * a multi-file book merged into one m4b, where the old download is part 1
     * only). If so, playback streams and a fresh copy downloads in the
     * background; the old file is replaced only once the new one is complete.
     */
    private fun refreshIfStale(book: Audiobook) {
        val serverUrl = authRepository.getServerUrlSync() ?: return
        viewModelScope.launch {
            val verdict = downloadFreshnessChecker.checkAndMark(serverUrl, book.id)
            if (verdict == com.sappho.audiobooks.download.DownloadFreshness.Verdict.STALE) {
                DownloadService.startDownload(context, book)
            }
        }
    }

    fun downloadAudiobook() {
        _audiobook.value?.let { book ->
            // Use foreground service for downloads to prevent cancellation on background
            DownloadService.startDownload(context, book)
        }
    }

    fun deleteDownload() {
        _audiobook.value?.let { book ->
            downloadManager.deleteDownload(book.id)
        }
    }

    fun clearDownloadError(audiobookId: Int) {
        // Remove the error state from download manager
        downloadManager.clearDownloadError(audiobookId)
    }

    fun toggleFavorite() {
        viewModelScope.launch {
            _audiobook.value?.let { book ->
                if (_isTogglingFavorite.value) return@launch
                _isTogglingFavorite.value = true
                try {
                    val response = api.toggleFavorite(book.id)
                    if (response.isSuccessful) {
                        response.body()?.let { result ->
                            _isFavorite.value = result.isFavorite
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to toggle favorite", e)
                } finally {
                    _isTogglingFavorite.value = false
                }
            }
        }
    }

    fun setRating(rating: Int, review: String? = null) {
        viewModelScope.launch {
            _audiobook.value?.let { book ->
                if (_isUpdatingRating.value) return@launch
                _isUpdatingRating.value = true
                try {
                    val reviewText = review?.takeIf { it.isNotBlank() }
                    val response = api.setRating(book.id, RatingRequest(rating, reviewText))
                    if (response.isSuccessful) {
                        _userRating.value = rating
                        _currentUserId.value = response.body()?.userId
                        // Refresh average rating
                        try {
                            val avgResponse = api.getAverageRating(book.id)
                            if (avgResponse.isSuccessful) {
                                _averageRating.value = avgResponse.body()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to refresh average rating", e)
                        }
                        // Refresh reviews list
                        loadReviews(book.id)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to set rating", e)
                } finally {
                    _isUpdatingRating.value = false
                }
            }
        }
    }

    fun updateUserReviewText(text: String) {
        _userReviewText.value = text
    }

    private suspend fun loadReviews(audiobookId: Int) {
        try {
            val response = api.getAllRatings(audiobookId)
            if (response.isSuccessful) {
                _reviews.value = response.body() ?: emptyList()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load reviews", e)
        }
    }

    fun clearRating() {
        viewModelScope.launch {
            _audiobook.value?.let { book ->
                if (_isUpdatingRating.value) return@launch
                _isUpdatingRating.value = true
                try {
                    val response = api.deleteRating(book.id)
                    if (response.isSuccessful) {
                        _userRating.value = null
                        // Refresh average rating
                        try {
                            val avgResponse = api.getAverageRating(book.id)
                            if (avgResponse.isSuccessful) {
                                _averageRating.value = avgResponse.body()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to refresh average rating after clear", e)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to clear rating", e)
                } finally {
                    _isUpdatingRating.value = false
                }
            }
        }
    }

    fun updateMetadata(request: AudiobookUpdateRequest, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _audiobook.value?.let { book ->
                if (_isSavingMetadata.value) return@launch
                _isSavingMetadata.value = true
                _metadataSaveResult.value = null
                try {
                    val response = api.updateAudiobook(book.id, request)
                    if (response.isSuccessful) {
                        _metadataSaveResult.value = "Metadata saved successfully"
                        // Increment cover version to bust image cache
                        _coverVersion.value = System.currentTimeMillis()
                        // Reload audiobook to get updated data
                        loadAudiobook(book.id)
                        onSuccess()
                    } else {
                        _metadataSaveResult.value = "Failed to save metadata: ${response.code()}"
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _metadataSaveResult.value = "Error: ${e.message}"
                } finally {
                    _isSavingMetadata.value = false
                }
            }
        }
    }

    fun clearMetadataSaveResult() {
        _metadataSaveResult.value = null
    }

    fun searchMetadata(title: String?, author: String?, asin: String? = null) {
        viewModelScope.launch {
            _audiobook.value?.let { book ->
                if (_isSearchingMetadata.value) return@launch
                _isSearchingMetadata.value = true
                _metadataSearchError.value = null
                _metadataSearchResults.value = emptyList()
                try {
                    val response = api.searchMetadata(
                        id = book.id,
                        title = title?.takeIf { it.isNotBlank() },
                        author = author?.takeIf { it.isNotBlank() },
                        asin = asin?.takeIf { it.isNotBlank() }
                    )
                    if (response.isSuccessful) {
                        _metadataSearchResults.value = response.body()?.results ?: emptyList()
                        if (_metadataSearchResults.value.isEmpty()) {
                            _metadataSearchError.value = "No results found"
                        }
                    } else {
                        _metadataSearchError.value = "Search failed: ${response.code()}"
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _metadataSearchError.value = "Error: ${e.message}"
                } finally {
                    _isSearchingMetadata.value = false
                }
            }
        }
    }

    fun clearMetadataSearchResults() {
        _metadataSearchResults.value = emptyList()
        _metadataSearchError.value = null
    }

    fun embedMetadata() {
        viewModelScope.launch {
            _audiobook.value?.let { book ->
                if (_isEmbeddingMetadata.value) return@launch
                _isEmbeddingMetadata.value = true
                _embedMetadataResult.value = null
                try {
                    val response = api.embedMetadata(book.id)
                    if (response.isSuccessful) {
                        _embedMetadataResult.value = response.body()?.message ?: "Metadata embedded successfully"
                        // Increment cover version to bust image cache
                        _coverVersion.value = System.currentTimeMillis()
                        // Reload audiobook to refresh any updated data
                        loadAudiobook(book.id)
                    } else {
                        val errorMessage = parseApiErrorMessage(response)

                        _embedMetadataResult.value = when {
                            response.code() == 500 && errorMessage != null -> "Server error: $errorMessage"
                            response.code() == 500 -> "Server error: Embedding tools (tone/ffmpeg) may not be configured on server"
                            else -> "Failed to embed: ${response.code()} ${errorMessage ?: ""}"
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _embedMetadataResult.value = "Error: ${e.message}"
                } finally {
                    _isEmbeddingMetadata.value = false
                }
            }
        }
    }

    fun clearEmbedMetadataResult() {
        _embedMetadataResult.value = null
    }

    fun updateChapters(chapters: List<ChapterUpdate>, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _audiobook.value?.let { book ->
                if (_isSavingChapters.value) return@launch
                _isSavingChapters.value = true
                _chapterSaveResult.value = null
                try {
                    val response = api.updateChapters(book.id, ChapterUpdateRequest(chapters))
                    if (response.isSuccessful) {
                        _chapterSaveResult.value = response.body()?.message ?: "Chapters updated successfully"
                        // Reload chapters to get updated data
                        loadAudiobook(book.id)
                        onSuccess()
                    } else {
                        _chapterSaveResult.value = "Failed to update chapters: ${response.code()}"
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _chapterSaveResult.value = "Error: ${e.message}"
                } finally {
                    _isSavingChapters.value = false
                }
            }
        }
    }

    fun fetchChaptersFromAudnexus(asin: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _audiobook.value?.let { book ->
                if (_isFetchingChapters.value) return@launch
                _isFetchingChapters.value = true
                _fetchChaptersResult.value = null
                try {
                    val response = api.fetchChapters(book.id, FetchChaptersRequest(asin))
                    if (response.isSuccessful) {
                        _fetchChaptersResult.value = response.body()?.message ?: "Chapters fetched successfully"
                        // Reload chapters to get the new data
                        loadAudiobook(book.id)
                        onSuccess()
                    } else {
                        _fetchChaptersResult.value = when (response.code()) {
                            404 -> "No chapters found for this ASIN"
                            else -> "Failed to fetch chapters: ${response.code()}"
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _fetchChaptersResult.value = "Error: ${e.message}"
                } finally {
                    _isFetchingChapters.value = false
                }
            }
        }
    }

    fun clearChapterSaveResult() {
        _chapterSaveResult.value = null
    }

    fun clearFetchChaptersResult() {
        _fetchChaptersResult.value = null
    }

    private val _isDeletingFile = MutableStateFlow(false)
    val isDeletingFile: StateFlow<Boolean> = _isDeletingFile

    private val _deleteFileError = MutableStateFlow<String?>(null)
    val deleteFileError: StateFlow<String?> = _deleteFileError

    fun deleteFile(audiobookId: Int, filePath: String) {
        viewModelScope.launch {
            if (_isDeletingFile.value) return@launch
            _isDeletingFile.value = true
            _deleteFileError.value = null
            try {
                val response = api.deleteFile(audiobookId, DeleteFileRequest(filePath))
                if (response.isSuccessful) {
                    // Refresh file list
                    try {
                        val filesResponse = api.getFiles(audiobookId)
                        if (filesResponse.isSuccessful) {
                            _files.value = filesResponse.body() ?: emptyList()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // File was deleted, but refresh failed - still ok
                    }
                } else {
                    val errorMessage = parseApiErrorMessage(response)
                    _deleteFileError.value = errorMessage ?: "Failed to delete file"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _deleteFileError.value = e.message ?: "Error deleting file"
            } finally {
                _isDeletingFile.value = false
            }
        }
    }

    fun clearDeleteFileError() {
        _deleteFileError.value = null
    }

    fun checkAiStatus() {
        viewModelScope.launch {
            try {
                val response = api.getAiStatus()
                if (response.isSuccessful) {
                    _isAiConfigured.value = response.body()?.configured ?: false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _isAiConfigured.value = false
            }
        }
    }

    fun loadRecap() {
        viewModelScope.launch {
            _audiobook.value?.let { book ->
                if (_isLoadingRecap.value) return@launch
                _isLoadingRecap.value = true
                _recapError.value = null
                try {
                    val response = api.getAudiobookRecap(book.id)
                    if (response.isSuccessful) {
                        _recap.value = response.body()
                    } else {
                        val errorMessage = parseApiErrorMessage(response)
                        _recapError.value = errorMessage ?: "Failed to load recap"
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _recapError.value = e.message ?: "Error loading recap"
                } finally {
                    _isLoadingRecap.value = false
                }
            }
        }
    }

    fun clearRecap() {
        viewModelScope.launch {
            _audiobook.value?.let { book ->
                try {
                    api.clearAudiobookRecap(book.id)
                    _recap.value = null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to clear recap", e)
                }
            }
        }
    }

    fun dismissRecap() {
        _recap.value = null
        _recapError.value = null
    }

    fun checkPreviousBookStatus(audiobookId: Int) {
        viewModelScope.launch {
            try {
                val response = api.getPreviousBookStatus(audiobookId)
                if (response.isSuccessful) {
                    _previousBookCompleted.value = response.body()?.previousBookCompleted ?: false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _previousBookCompleted.value = false
            }
        }
    }
}
