package com.sappho.audiobooks.presentation.player

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.google.common.truth.Truth.assertThat
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.repository.AuthRepository
import com.sappho.audiobooks.domain.model.Audiobook
import com.sappho.audiobooks.domain.model.Progress
import com.sappho.audiobooks.service.AudioPlaybackService
import com.sappho.audiobooks.service.PlayerState
import com.sappho.audiobooks.download.DownloadManager
import com.sappho.audiobooks.download.PendingProgress
import com.sappho.audiobooks.cast.CastHelper
import com.sappho.audiobooks.cast.CastManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModelTest {

    @get:Rule
    val instantExecutorRule = InstantTaskExecutorRule()

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var application: Application
    private lateinit var api: SapphoApi
    private lateinit var authRepository: AuthRepository
    private lateinit var sharedPlayerState: PlayerState
    private lateinit var downloadManager: DownloadManager
    private lateinit var castHelper: CastHelper
    private lateinit var castManager: CastManager
    private lateinit var viewModel: PlayerViewModel
    private val waiting = MutableStateFlow<Map<Int, PendingProgress>>(emptyMap())

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        application = mockk(relaxed = true)
        api = mockk(relaxed = true)
        authRepository = mockk(relaxed = true)
        sharedPlayerState = PlayerState()
        downloadManager = mockk(relaxed = true)
        castHelper = mockk(relaxed = true)
        castManager = mockk(relaxed = true)

        every { authRepository.getServerUrlSync() } returns "https://test.com"
        every { downloadManager.pendingProgress } returns waiting

        viewModel = PlayerViewModel(
            application = application,
            api = api,
            authRepository = authRepository,
            sharedPlayerState = sharedPlayerState,
            downloadManager = downloadManager,
            castHelper = castHelper,
            castManager = castManager,
            playbackController = io.mockk.mockk(relaxed = true),
            downloadFreshnessChecker = io.mockk.mockk(relaxed = true)
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `should initialize with server URL from auth repository`() = runTest {
        // Then
        assertThat(viewModel.serverUrl.first()).isEqualTo("https://test.com")
    }

    @Test
    fun `should load audiobook details successfully`() = runTest {
        // Given
        val audiobook = Audiobook(
            id = 1,
            title = "Test Book",
            author = "Test Author",
            duration = 3600,
            coverImage = null,
            seriesPosition = null,
            publishYear = null,
            narrator = null,
            description = null,
            progress = null,
            isFavorite = false,
            series = null,
            genre = null,
            isbn = null,
            asin = null,
            fileCount = 1,
            createdAt = "2024-01-01"
        )
        coEvery { api.getAudiobook(1) } returns Response.success(audiobook)

        // When
        viewModel.loadAudiobookDetails(1)
        testDispatcher.scheduler.advanceUntilIdle()

        // Then
        assertThat(viewModel.audiobook.first()).isEqualTo(audiobook)
    }

    @Test
    fun `should handle loading error and fall back to offline data`() = runTest {
        // Given
        coEvery { api.getAudiobook(1) } throws Exception("Network error")
        every { downloadManager.getDownloadedBook(1) } returns null

        // When
        viewModel.loadAudiobookDetails(1)
        testDispatcher.scheduler.advanceUntilIdle()

        // Then
        assertThat(viewModel.audiobook.first()).isNull()
    }

    @Test
    fun `should load chapters successfully`() = runTest {
        // Given
        val chapters = listOf(
            mockk<com.sappho.audiobooks.domain.model.Chapter>(relaxed = true)
        )
        coEvery { api.getChapters(1) } returns Response.success(chapters)

        // When
        viewModel.loadChapters(1)
        testDispatcher.scheduler.advanceUntilIdle()

        // Then
        assertThat(viewModel.chapters.first()).isEqualTo(chapters)
    }

    // --- checkForUpdatedProgress tests ---

    @Test
    fun `checkForUpdatedProgress updates position when service is dead`() = runTest {
        // Given - service is null (dead), local position is 100
        sharedPlayerState.updatePosition(100L)
        val progress = Progress(position = 500, completed = 0)
        coEvery { api.getProgress(1) } returns Response.success(progress)

        // Ensure AudioPlaybackService.instance is null (default in tests)
        mockkObject(AudioPlaybackService.Companion)
        every { AudioPlaybackService.instance } returns null

        // When
        viewModel.checkForUpdatedProgress(1)
        testDispatcher.scheduler.advanceUntilIdle()

        // Then - PlayerState should be updated directly
        assertThat(sharedPlayerState.currentPosition.value).isEqualTo(500L)

        unmockkObject(AudioPlaybackService.Companion)
    }

    @Test
    fun `checkForUpdatedProgress does not interrupt active playback`() = runTest {
        // Given - service is playing, local position is 100
        sharedPlayerState.updatePosition(100L)
        val progress = Progress(position = 500, completed = 0)
        coEvery { api.getProgress(1) } returns Response.success(progress)

        val mockService = mockk<AudioPlaybackService>(relaxed = true)
        every { mockService.isCurrentlyPlaying() } returns true

        mockkObject(AudioPlaybackService.Companion)
        every { AudioPlaybackService.instance } returns mockService

        // When
        viewModel.checkForUpdatedProgress(1)
        testDispatcher.scheduler.advanceUntilIdle()

        // Then - position should NOT be changed, seekTo should NOT be called
        assertThat(sharedPlayerState.currentPosition.value).isEqualTo(100L)
        verify(exactly = 0) { mockService.seekTo(any()) }

        unmockkObject(AudioPlaybackService.Companion)
    }

    @Test
    fun `checkForUpdatedProgress skips completed books`() = runTest {
        // Given - server says book is completed
        sharedPlayerState.updatePosition(100L)
        val progress = Progress(position = 500, completed = 1)
        coEvery { api.getProgress(1) } returns Response.success(progress)

        mockkObject(AudioPlaybackService.Companion)
        every { AudioPlaybackService.instance } returns null

        // When
        viewModel.checkForUpdatedProgress(1)
        testDispatcher.scheduler.advanceUntilIdle()

        // Then - position should NOT be updated
        assertThat(sharedPlayerState.currentPosition.value).isEqualTo(100L)

        unmockkObject(AudioPlaybackService.Companion)
    }

    @Test
    fun `checkForUpdatedProgress handles network failure gracefully`() = runTest {
        // Given - network fails
        sharedPlayerState.updatePosition(100L)
        coEvery { api.getProgress(1) } throws Exception("Network error")

        mockkObject(AudioPlaybackService.Companion)
        every { AudioPlaybackService.instance } returns null

        // When
        viewModel.checkForUpdatedProgress(1)
        testDispatcher.scheduler.advanceUntilIdle()

        // Then - position unchanged, no crash
        assertThat(sharedPlayerState.currentPosition.value).isEqualTo(100L)

        unmockkObject(AudioPlaybackService.Companion)
    }

    private fun withService(service: AudioPlaybackService?, block: () -> Unit) {
        mockkObject(AudioPlaybackService.Companion)
        every { AudioPlaybackService.instance } returns service
        try {
            block()
            testDispatcher.scheduler.advanceUntilIdle()
        } finally {
            unmockkObject(AudioPlaybackService.Companion)
        }
    }

    private fun book(id: Int, progress: Progress? = null) = mockk<Audiobook>(relaxed = true) {
        every { this@mockk.id } returns id
        every { this@mockk.progress } returns progress
        every { coverImage } returns null
    }

    private fun waitsAt(position: Int) {
        waiting.value = mapOf(1 to PendingProgress(1, position, timestamp = 1))
    }

    @Test
    fun `checkForUpdatedProgress lets a paused service catch up, unless it has another book`() = runTest {
        val progress = Progress(position = 200, completed = 0)
        coEvery { api.getProgress(any()) } returns Response.success(progress)
        sharedPlayerState.updateAudiobook(book(1))
        val service = mockk<AudioPlaybackService>(relaxed = true)
        every { service.isCurrentlyPlaying() } returns false

        withService(service) {
            viewModel.checkForUpdatedProgress(1)
            viewModel.checkForUpdatedProgress(2)
        }

        verify(exactly = 1) { service.catchUp(progress) }
    }

    @Test
    fun `listening that waits to be sent is not replaced by the server's older place`() = runTest {
        sharedPlayerState.updatePosition(10_800)
        waitsAt(10_800)
        coEvery { api.getProgress(1) } returns Response.success(Progress(position = 3_600, completed = 0))

        withService(null) { viewModel.checkForUpdatedProgress(1) }

        assertThat(sharedPlayerState.currentPosition.value).isEqualTo(10_800L)
    }

    @Test
    fun `a book starts at the place that waits to be sent, but a chosen chapter where it starts`() = runTest {
        waitsAt(10_800)
        coEvery { api.getAudiobook(1) } returns Response.success(book(1, Progress(position = 3_600, completed = 0)))
        every { castManager.isCasting() } returns true // no service to start in a unit test

        viewModel.loadAndStartPlayback(1, null)
        viewModel.loadAndStartPlayback(1, 1_500)
        viewModel.loadAndStartPlayback(1, 0) // the first chapter
        testDispatcher.scheduler.advanceUntilIdle()

        coVerify { castManager.castAudiobook(any(), any(), any(), 10_800) }
        coVerify { castManager.castAudiobook(any(), any(), any(), 1_500) }
        coVerify { castManager.castAudiobook(any(), any(), any(), 0) }
    }

    @Test
    fun `a book the listener went back in offline goes on there after the service stopped`() = runTest {
        sharedPlayerState.updateAudiobook(book(1))
        sharedPlayerState.updatePosition(3_100)
        every { downloadManager.knownServerPlace(1) } returns 3_600
        val onServer = Progress(position = 3_600, completed = 0)
        coEvery { api.getProgress(1) } returns Response.success(onServer)
        coEvery { api.getAudiobook(1) } returns Response.success(book(1, onServer))
        every { castManager.isCasting() } returns true // no service to start in a unit test

        withService(null) { viewModel.checkForUpdatedProgress(1) }
        viewModel.loadAndStartPlayback(1, null)
        testDispatcher.scheduler.advanceUntilIdle()

        coVerify { castManager.castAudiobook(any(), any(), any(), 3_100) }
    }

    // --- togglePlayPauseWithGuard tests ---

    @Test
    fun `togglePlayPauseWithGuard leaves it to a running service`() = runTest {
        val service = mockk<AudioPlaybackService>(relaxed = true)
        every { service.togglePlayPause() } returns true

        withService(service) { viewModel.togglePlayPauseWithGuard(1) }

        verify { service.togglePlayPause() }
        coVerify(exactly = 0) { api.getProgress(any()) }
    }

    @Test
    fun `togglePlayPauseWithGuard starts again at the newest place when the service has no book`() = runTest {
        sharedPlayerState.updatePosition(3_600)
        coEvery { api.getProgress(1) } returns Response.success(Progress(position = 10_800, completed = 0))
        coEvery { api.getAudiobook(1) } returns Response.success(book(1))
        val service = mockk<AudioPlaybackService>(relaxed = true)
        every { service.togglePlayPause() } returns false
        every { castManager.isCasting() } returns true // no service to start in a unit test

        withService(service) { viewModel.togglePlayPauseWithGuard(1) }

        coVerify { castManager.castAudiobook(any(), any(), any(), 10_800) }
    }
}
