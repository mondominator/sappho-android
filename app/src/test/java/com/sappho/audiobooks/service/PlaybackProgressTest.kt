package com.sappho.audiobooks.service

import android.app.Application
import android.content.Intent
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaLibraryService
import com.google.common.truth.Truth.assertThat
import com.sappho.audiobooks.cast.CastManager
import com.sappho.audiobooks.data.remote.ProgressUpdateRequest
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.repository.AuthRepository
import com.sappho.audiobooks.data.repository.Session
import com.sappho.audiobooks.data.repository.UserPreferencesRepository
import com.sappho.audiobooks.domain.model.Audiobook
import com.sappho.audiobooks.domain.model.Progress
import com.sappho.audiobooks.download.DownloadManager
import com.sappho.audiobooks.download.PendingProgress
import com.sappho.audiobooks.sync.PendingProgressReplayer
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.runs
import io.mockk.unmockkAll
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import retrofit2.Response
import java.io.IOException
import java.time.Duration

/**
 * A position leaves the queue on this phone only when the server has it, and a
 * player that waits doesn't overwrite what was listened to elsewhere.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PlaybackProgressTest {

    private val api = mockk<SapphoApi>()
    private val auth = mockk<AuthRepository>(relaxed = true)
    private val downloads = mockk<DownloadManager>(relaxed = true)
    private val replayer = mockk<PendingProgressReplayer>(relaxed = true)
    private val waiting = MutableStateFlow<Map<Int, PendingProgress>>(emptyMap())
    private val known = mutableMapOf<Int, Int>()
    private val state = PlayerState()
    private val castPlaying = MutableStateFlow(false)
    private val castManager = mockk<CastManager>(relaxed = true) {
        every { isCasting() } returns false
        every { isPlaying } returns castPlaying
    }
    private var account = "https://books.example#1"

    // The phone's player, as far as the service looks at it
    private val exo = mockk<ExoPlayer>(relaxed = true)
    private var playing = false
    private var playbackState = Player.STATE_READY
    private lateinit var service: AudioPlaybackService
    private lateinit var listener: Player.Listener

    @Before
    fun setup() {
        every { auth.getAccountKeySync() } answers { account }
        every { auth.currentSession() } answers { Session("https://books.example", "token", account) }
        every { auth.getServerUrlSync() } returns "https://books.example"
        every { auth.getTokenSync() } returns "token"
        every { auth.getPlaybackSpeed() } returns 1.5f
        every { downloads.pendingProgress } returns waiting
        every { downloads.getLocalFilePath(any()) } returns null
        every { downloads.knownServerPlace(any()) } answers { known[firstArg()] }
        every { downloads.onServerPlace(any(), any()) } answers { known[firstArg()] = secondArg() }
        coEvery { api.updateProgress(any(), any()) } returns Response.success(Unit)

        service = Robolectric.buildService(AudioPlaybackService::class.java).get()
        service.api = api
        service.authRepository = auth
        service.downloadManager = downloads
        service.playerState = state
        service.pendingProgressReplayer = replayer
        service.castManager = castManager
        service.networkMonitor = mockk(relaxed = true)
        service.okHttpClient = okhttp3.OkHttpClient()
        service.userPreferences = mockk<UserPreferencesRepository> {
            every { skipBackwardSeconds } returns MutableStateFlow(15)
            every { skipForwardSeconds } returns MutableStateFlow(15)
            every { bufferSizeSeconds } returns MutableStateFlow(60)
            every { rewindOnResumeSeconds } returns MutableStateFlow(0)
            every { dataSaverStreaming } returns MutableStateFlow(false)
        }
        service.playbackController = PlaybackController(castManager, service.userPreferences)
            .apply { localPlayback = { service } }
    }

    @After
    fun tearDown() {
        service.stopPlayback() // a second session of the same name is refused
        unmockkAll()
    }

    private fun book(id: Int) = Audiobook(
        id = id, title = "Tin Harbour", author = null, narrator = null, series = null,
        seriesPosition = null, duration = 36_000, genre = null, publishYear = null, isbn = null,
        asin = null, description = null, coverImage = null, progress = null
    )

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    /** Starts a service whose player is [exo], with book 7 playing from [position]. */
    private fun play(position: Int) {
        every { exo.isPlaying } answers { playing }
        every { exo.playWhenReady } answers { playing }
        every { exo.playbackState } answers { playbackState }
        every { exo.mediaItemCount } returns 1
        every { exo.currentMediaItem } returns null
        every { exo.canAdvertiseSession() } returns true
        every { exo.currentPosition } answers { state.currentPosition.value * 1000 }
        every { exo.play() } answers { if (playbackState == Player.STATE_READY) playingChanged(true) }
        every { exo.pause() } answers { playingChanged(false) }
        every { exo.stop() } answers { playingChanged(false) }
        every { exo.prepare() } answers { playbackState = Player.STATE_READY }
        every { exo.addListener(any()) } answers { listener = firstArg() }
        every { exo.seekTo(any<Long>()) } answers {
            val now = Player.PositionInfo(null, 0, null, null, 0, firstArg(), firstArg(), -1, -1)
            listener.onPositionDiscontinuity(now, now, Player.DISCONTINUITY_REASON_SEEK)
        }
        mockkConstructor(ExoPlayer.Builder::class)
        every { anyConstructed<ExoPlayer.Builder>().build() } returns exo
        // No session with the system: it wants a real player
        mockkConstructor(MediaLibraryService.MediaLibrarySession.Builder::class)
        val session = mockk<MediaLibraryService.MediaLibrarySession.Builder> {
            every { build() } returns mockk(relaxed = true)
        }
        every {
            anyConstructed<MediaLibraryService.MediaLibrarySession.Builder>().setCustomLayout(any<List<CommandButton>>())
        } returns session
        service.loadAndPlay(book(7), position)
        idle()
        clearMocks(api, answers = false)
    }

    private fun playingChanged(now: Boolean) {
        if (playing == now) return
        playing = now
        listener.onIsPlayingChanged(now)
    }

    private fun serverHasItAt(position: Int) {
        coEvery { api.getProgress(7) } returns Response.success(Progress(position = position, completed = 0))
    }

    private fun stopAt(position: Long) {
        state.updateAudiobook(book(7))
        state.updateDuration(3600)
        state.updatePosition(position)
        service.stopPlayback()
        idle()
    }

    @Test
    fun `sent, so nothing waits any more`() {
        stopAt(1200)
        verify(timeout = 2_000) { downloads.onPlaceSaved(7, 1200, any()) }
    }

    @Test
    fun `refused or out of reach, so it waits`() {
        val answers = listOf(401, 429, 500, 503).map { code -> { Response.error<Unit>(code, "{}".toResponseBody()) } } +
            { throw IOException("offline") }
        for ((index, answer) in answers.withIndex()) {
            clearMocks(downloads, answers = false)
            coEvery { api.updateProgress(any(), any()) } answers { answer() }
            stopAt(1200L + index)
            verify(exactly = 0) { downloads.onPlaceSaved(any(), any(), any()) }
            verify { downloads.saveOfflineProgress(7, 1200 + index) }
        }
    }

    @Test
    fun `an answer after somebody else signed in changes nothing of theirs`() {
        for ((index, code) in listOf(200, 500).withIndex()) {
            account = "https://books.example#1"
            clearMocks(downloads, answers = false)
            coEvery { api.updateProgress(any(), any()) } answers {
                account = "https://books.example#2"
                if (code == 200) Response.success(Unit) else Response.error(code, "{}".toResponseBody())
            }
            stopAt(1200L + index)
            verify(exactly = 1) { downloads.saveOfflineProgress(7, 1200 + index) } // before it was sent
            verify(exactly = 0) { downloads.onPlaceSaved(any(), any(), any()) }
        }
    }

    @Test
    fun `a paused player says so once and then stays quiet until the service stops`() {
        play(3_600)
        state.updatePosition(3_700)
        service.togglePlayPause()
        pass(31 * 60)

        coVerify(exactly = 1) { api.updateProgress(7, any()) }
        coVerify { api.updateProgress(7, ProgressUpdateRequest(3_700, 0, "paused")) }
    }

    @Test
    fun `a playing one is saved every ten seconds`() {
        play(3_600)
        // The first 20 seconds of a book don't count, by the clock of the computer
        val field = AudioPlaybackService::class.java.getDeclaredField("playbackSessionStartTime")
        field.isAccessible = true
        field.set(service, 0L)
        every { exo.currentPosition } answers { 3_600_000L + android.os.SystemClock.uptimeMillis() }
        pass(35)
        coVerify(exactly = 3) { api.updateProgress(7, match { it.state == "playing" }) }
    }

    @Test
    fun `a move while paused is saved`() {
        play(3_600)
        service.togglePlayPause()
        idle()
        clearMocks(api, answers = false)
        service.seekTo(5_000)
        idle()
        coVerify(exactly = 1) { api.updateProgress(7, ProgressUpdateRequest(5_000, 0, "paused")) }
    }

    @Test
    fun `playing on after a long pause goes to where the book went elsewhere`() {
        play(3_600)
        service.togglePlayPause()
        serverHasItAt(10_800)
        pass(60)
        clearMocks(api, answers = false)
        service.togglePlayPause()
        idle()

        verifyOrder {
            exo.seekTo(10_800_000)
            exo.play()
        }
        assertThat(playing).isTrue()
        coVerify(exactly = 0) { api.updateProgress(any(), any()) }
    }

    @Test
    fun `playing on after a short pause asks nobody`() {
        play(3_600)
        service.togglePlayPause()
        pass(5)
        service.togglePlayPause()
        idle()
        assertThat(playing).isTrue()
        coVerify(exactly = 0) { api.getProgress(any()) }
    }

    @Test
    fun `playing on works when the server does not answer`() {
        play(3_600)
        service.togglePlayPause()
        coEvery { api.getProgress(7) } coAnswers { kotlinx.coroutines.awaitCancellation() }
        pass(60)
        service.togglePlayPause()
        pass(4)
        assertThat(playing).isTrue()
        assertThat(state.currentPosition.value).isEqualTo(3_600)
    }

    @Test
    fun `play works again after a stream error`() {
        play(3_600)
        playbackState = Player.STATE_IDLE
        playingChanged(false)
        listener.onPlayerError(PlaybackException("gone", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        idle()

        assertThat(service.togglePlayPause()).isTrue()
        assertThat(playing).isTrue()
    }

    @Test
    fun `a player without a book asks the caller to start it`() {
        play(3_600)
        every { exo.mediaItemCount } returns 0
        assertThat(service.togglePlayPause()).isFalse()
    }

    @Test
    fun `starting another book saves the place of the one before, not under the new one`() {
        play(3_600)
        state.updatePosition(4_000)
        service.loadAndPlay(book(8), 60)
        idle()
        coVerify(exactly = 1) { api.updateProgress(any(), any()) }
        coVerify { api.updateProgress(7, ProgressUpdateRequest(4_000, 0, "paused")) }
    }

    @Test
    fun `heard to the end is reported as finished, and no place after that`() {
        play(3_600)
        state.updatePosition(35_990)
        every { exo.currentPosition } returns 35_999_000
        playbackState = Player.STATE_ENDED
        listener.onPlaybackStateChanged(Player.STATE_ENDED)
        playingChanged(false)
        pass(31 * 60)
        coVerify(exactly = 1) { replayer.finish(7) }
        coVerify(exactly = 0) { api.updateProgress(any(), any()) }
    }

    private fun serverIsSlow() {
        coEvery { api.getProgress(7) } coAnswers { kotlinx.coroutines.awaitCancellation() }
    }

    /** The first 20 seconds of a book don't count, by the clock of the computer. */
    private fun listenedForAWhile() {
        AudioPlaybackService::class.java.getDeclaredField("playbackSessionStartTime")
            .apply { isAccessible = true }.set(service, 0L)
    }

    @Test
    fun `playing on from a place the server could not confirm never takes the book back`() {
        play(500)
        known[7] = 500
        service.togglePlayPause()
        serverIsSlow() // it has 2000 by now
        pass(60)
        service.togglePlayPause()
        pass(4)
        assertThat(playing).isTrue()
        listenedForAWhile()
        clearMocks(api, exo, answers = false)
        every { exo.currentPosition } returns 520_000
        pass(14)
        serverHasItAt(2_000)
        every { exo.currentPosition } returns 540_000
        pass(20)

        coVerify { api.updateProgress(7, match { it.position == 540 && it.isReplay }) }
        coVerify(exactly = 0) { api.updateProgress(7, match { !it.isReplay }) }
        verify(exactly = 0) { exo.seekTo(any<Long>()) } // nobody is moved while listening

        // Past it: an ordinary player again
        every { exo.currentPosition } returns 2_010_000
        pass(20)
        coVerify { api.updateProgress(7, match { it.position == 2_010 && !it.isReplay }) }
    }

    @Test
    fun `going back while offline stays, and is saved once the server answers`() {
        play(3_600)
        known[7] = 3_600
        service.togglePlayPause()
        coEvery { api.updateProgress(any(), any()) } throws IOException("offline")
        coEvery { api.getProgress(7) } throws IOException("offline")
        service.seekTo(3_000)
        idle()
        serverHasItAt(3_600)
        coEvery { api.updateProgress(any(), any()) } returns Response.success(Unit)
        pass(60)
        service.togglePlayPause()
        idle()
        assertThat(playing).isTrue()
        assertThat(state.currentPosition.value).isEqualTo(3_000)

        listenedForAWhile()
        every { exo.currentPosition } returns 3_020_000
        pass(20)
        coVerify { api.updateProgress(7, match { it.position == 3_020 && !it.isReplay }) }
    }

    @Test
    fun `a rewind on a player that waited for long asks first`() {
        play(500)
        known[7] = 500
        service.togglePlayPause()
        serverHasItAt(2_000)
        pass(60)
        clearMocks(api, answers = false)
        service.skipBackward()
        idle()
        coVerify(exactly = 0) { api.updateProgress(7, match { !it.isReplay }) }

        service.togglePlayPause()
        idle()
        assertThat(state.currentPosition.value).isEqualTo(2_000)
    }

    @Test
    fun `a rewind after a long wait is saved when nothing happened elsewhere`() {
        play(500)
        known[7] = 500
        service.togglePlayPause()
        serverHasItAt(500)
        pass(60)
        service.skipBackward()
        idle()
        coVerify { api.updateProgress(7, ProgressUpdateRequest(485, 0, "paused")) }
    }

    @Test
    fun `with a server that never answers the place waits on the phone`() {
        play(3_600)
        listenedForAWhile()
        coEvery { api.updateProgress(any(), any()) } coAnswers { kotlinx.coroutines.awaitCancellation() }
        every { exo.currentPosition } answers { 3_600_000L + android.os.SystemClock.uptimeMillis() }
        pass(35)
        verify(timeout = 2_000) { downloads.saveOfflineProgress(7, any()) }
    }

    @Test
    fun `play while it plays moves nobody`() {
        play(3_600)
        serverHasItAt(9_000)
        pass(60)
        (privateField("forwardingPlayer") as Player).play()
        idle()
        coVerify(exactly = 0) { api.getProgress(any()) }
        assertThat(state.currentPosition.value).isEqualTo(3_600)
    }

    @Test
    fun `a second tap while the server is asked stops it`() {
        play(3_600)
        service.togglePlayPause()
        serverIsSlow()
        pass(60)
        service.togglePlayPause()
        pass(1)
        assertThat(service.togglePlayPause()).isTrue()
        pass(10)
        assertThat(playing).isFalse()
        assertThat(state.isLoading.value).isFalse()
    }

    @Test
    fun `a book started in the car without an answer from the server is not confirmed`() {
        coEvery { api.getAudiobook(7) } returns Response.success(book(7))
        serverHasItAt(3_600)
        assertThat(requestInTheCar(7, "isConfirmed")).isEqualTo(true)
        coEvery { api.getProgress(7) } throws IOException("offline")
        assertThat(requestInTheCar(7, "isConfirmed")).isEqualTo(false)
    }

    private fun privateField(name: String): Any? =
        AudioPlaybackService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service)

    private fun castsFromThePhone() {
        play(3_600)
        service.togglePlayPause()
        idle()
        every { castManager.isCasting() } returns true
        castPlaying.value = true
        clearMocks(exo, answers = false)
    }

    @Test
    fun `the buttons of the notification go to the receiver while casting`() {
        castsFromThePhone()
        AudioPlaybackService::class.java.getDeclaredMethod("registerNotificationActionReceiver")
            .apply { isAccessible = true }.invoke(service)
        fun tap(action: String) {
            service.sendBroadcast(Intent(action).setPackage(service.packageName))
            idle()
        }

        tap(AudioPlaybackService.ACTION_PLAY_PAUSE)
        coVerify(exactly = 1) { castManager.pause() }
        castPlaying.value = false
        tap(AudioPlaybackService.ACTION_PLAY_PAUSE)
        coVerify(exactly = 1) { castManager.play() }
        tap(AudioPlaybackService.ACTION_SKIP_FORWARD)
        coVerify(exactly = 1) { castManager.skipBy(15) }

        verify(exactly = 0) { exo.play() }
        verify(exactly = 0) { exo.seekTo(any<Long>()) }
    }

    @Test
    fun `the system's play button pauses a playing receiver`() {
        castsFromThePhone()
        val system = privateField("forwardingPlayer") as Player

        system.play() // all it can ask for: the phone's own player is paused
        idle()
        coVerify(exactly = 1) { castManager.pause() }

        castPlaying.value = false
        system.pause() // would start a receiver that toggles
        idle()
        coVerify(exactly = 1) { castManager.pause() }
        coVerify(exactly = 0) { castManager.play() }

        system.seekBack()
        idle()
        coVerify(exactly = 1) { castManager.skipBy(-15) }
    }

    /** What Android Auto does: ask for a book by its id. */
    private fun startSecondsInTheCar(id: Int) = requestInTheCar(id, "startSeconds") as Int

    private fun requestInTheCar(id: Int, field: String): Any? {
        val method = AudioPlaybackService::class.java.declaredMethods.single { it.name == "resolveRequestedItem" }
        method.isAccessible = true
        val request = kotlinx.coroutines.runBlocking {
            kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn<Any?> { continuation ->
                method.invoke(service, MediaItem.Builder().setMediaId(id.toString()).build(), continuation)
            }
        }!!
        return request.javaClass.getDeclaredField(field).apply { isAccessible = true }.get(request)
    }

    @Test
    fun `going back to a book in the car starts at its newest place, not at the one in the list`() {
        coEvery { api.getAudiobook(7) } returns
            Response.success(book(7).copy(progress = Progress(position = 3_600, completed = 0)))
        serverHasItAt(3_600)
        assertThat(startSecondsInTheCar(7)).isEqualTo(3_600)

        serverHasItAt(7_200)
        assertThat(startSecondsInTheCar(7)).isEqualTo(7_200)

        // No signal: what was listened to here since counts
        coEvery { api.getProgress(7) } throws IOException("offline")
        waiting.value = mapOf(7 to PendingProgress(7, 9_000, timestamp = 1))
        assertThat(startSecondsInTheCar(7)).isEqualTo(9_000)
    }
}
