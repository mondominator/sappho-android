package com.sappho.audiobooks.cast

import android.app.Application
import android.os.Looper
import com.google.common.truth.Truth.assertThat
import com.sappho.audiobooks.data.remote.ProgressUpdateRequest
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.domain.model.Audiobook
import com.sappho.audiobooks.download.DownloadManager
import com.sappho.audiobooks.service.PlayerState
import com.sappho.audiobooks.sync.PendingProgressReplayer
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import retrofit2.Response
import java.time.Duration

/** The place of a book on a receiver, with a Chromecast played by [CastHelper]'s flows. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CastManagerTest {

    private val connected = MutableStateFlow(false)
    private val playing = MutableStateFlow(false)
    private val position = MutableStateFlow(0L)
    private val playedToEnd = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val helper = mockk<CastHelper>(relaxed = true) {
        every { isConnected } returns connected
        every { isPlayingFlow } returns playing
        every { currentPositionFlow } returns position
        every { connectedDeviceName } returns MutableStateFlow("TV")
        every { playedToEnd } returns this@CastManagerTest.playedToEnd
    }
    private val api = mockk<SapphoApi> {
        coEvery { updateProgress(any(), any()) } returns Response.success(Unit)
    }
    private val replayer = mockk<PendingProgressReplayer>(relaxed = true)
    private val state = PlayerState()
    private lateinit var manager: CastManager

    private fun book(id: Int) = mockk<Audiobook>(relaxed = true) {
        every { this@mockk.id } returns id
        every { duration } returns 36_000
    }

    private fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    @Before
    fun setup() {
        state.updateAudiobook(book(7))
        manager = CastManager(mockk(relaxed = true), helper, api, state, mockk<DownloadManager>(relaxed = true), replayer)
        pass(0)
        connected.value = true
        playing.value = true
        position.value = 3_600
        pass(1)
    }

    @Test
    fun `the last place is saved when the session ends`() {
        position.value = 3_605
        pass(0)
        connected.value = false
        pass(0)
        coVerify(exactly = 1) { api.updateProgress(7, ProgressUpdateRequest(3_605, 0, "paused")) }
        assertThat(state.currentPosition.value).isEqualTo(3_605)
    }

    @Test
    fun `a receiver paused long ago is not saved again when the session ends`() {
        playing.value = false
        pass(3_600)
        clearMocks(api, answers = false)
        runBlocking { manager.disconnect() }
        pass(0)
        coVerify(exactly = 0) { api.updateProgress(any(), any()) }
    }

    @Test
    fun `played to the end is finished, and the end is not saved as a place`() {
        position.value = 35_960
        pass(0)
        playedToEnd.tryEmit(Unit)
        playing.value = false
        pass(20)
        connected.value = false
        pass(1)
        coVerify(exactly = 1) { replayer.finish(7) }
        coVerify(exactly = 0) { api.updateProgress(any(), any()) }
        assertThat(state.currentPosition.value).isEqualTo(0)
    }

    @Test
    fun `a receiver that stops in the middle has not finished the book`() {
        playedToEnd.tryEmit(Unit)
        pass(0)
        coVerify(exactly = 0) { replayer.finish(any()) }
    }

    @Test
    fun `another book does not get the place of the one before`() {
        runBlocking { manager.castAudiobook(book(8), "http://x", null, positionSeconds = 60) }
        playing.value = false // the receiver still tells the old place
        pass(1)
        coVerify(exactly = 1) { api.updateProgress(7, ProgressUpdateRequest(3_600, 0, "paused")) }
        coVerify(exactly = 0) { api.updateProgress(8, any()) }

        position.value = 70
        playing.value = true
        pass(11)
        coVerify(exactly = 1) { api.updateProgress(8, ProgressUpdateRequest(70, 0, "playing")) }
    }
}
