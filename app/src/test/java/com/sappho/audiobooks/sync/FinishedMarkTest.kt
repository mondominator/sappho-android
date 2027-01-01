package com.sappho.audiobooks.sync

import com.google.common.truth.Truth.assertThat
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.domain.model.Audiobook
import com.sappho.audiobooks.domain.model.Progress
import com.sappho.audiobooks.download.DownloadManager
import com.sappho.audiobooks.service.PlaybackController
import com.sappho.audiobooks.service.PlayerState
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import retrofit2.Response

class FinishedMarkTest {

    private val api = mockk<SapphoApi>()
    private val downloads = mockk<DownloadManager>(relaxed = true)
    private val playerState = PlayerState()
    private val controller = mockk<PlaybackController>(relaxed = true) { every { isCasting() } returns false }
    private val mark = FinishedMark(api, downloads, playerState, controller)

    private fun load(id: Int) {
        playerState.updateAudiobook(mockk<Audiobook>(relaxed = true) { every { this@mockk.id } returns id })
        playerState.updatePosition(3_600)
    }

    private fun serverPutsItBackTo(position: Int) {
        coEvery { api.removeFinished(7) } returns Response.success(Progress(position = position, completed = 0))
    }

    @Test
    fun `a player left at the end goes back too, without playing`() = runTest {
        load(7)
        serverPutsItBackTo(1_200)

        assertThat(mark.remove(7)?.position).isEqualTo(1_200)

        verify { downloads.onFinishedMarkRemoved(7, 1_200) }
        verify { controller.pauseAt(1_200) }
        assertThat(playerState.currentPosition.value).isEqualTo(1_200)
    }

    @Test
    fun `a playing book and another book keep their place`() = runTest {
        serverPutsItBackTo(1_200)
        load(7)
        playerState.updatePlayingState(true)
        mark.remove(7)
        load(8)
        playerState.updatePlayingState(false)
        mark.remove(7)

        verify(exactly = 0) { controller.pauseAt(any()) }
        assertThat(playerState.currentPosition.value).isEqualTo(3_600)
    }

    @Test
    fun `a book playing on a receiver keeps its place`() = runTest {
        every { controller.isCasting() } returns true
        every { controller.castIsPlaying } returns MutableStateFlow(true)
        serverPutsItBackTo(1_200)
        load(7)

        mark.remove(7)

        verify(exactly = 0) { controller.pauseAt(any()) }
    }

    @Test
    fun `nothing changes here when the server refuses`() = runTest {
        load(7)
        coEvery { api.removeFinished(7) } returns Response.error(404, "".toResponseBody())

        assertThat(mark.remove(7)).isNull()

        verify(exactly = 0) { downloads.onFinishedMarkRemoved(any(), any()) }
        assertThat(playerState.currentPosition.value).isEqualTo(3_600)
    }

    @Test
    fun `cleared progress is forgotten here too`() = runTest {
        load(7)
        coEvery { api.clearProgress(7) } returns Response.success(Unit)

        assertThat(mark.clearProgress(7)).isTrue()

        verify { downloads.onFinishedMarkRemoved(7, 0) }
        verify { controller.pauseAt(0) }
        assertThat(playerState.currentPosition.value).isEqualTo(0)
    }

    @Test
    fun `progress the server did not clear stays here`() = runTest {
        load(7)
        coEvery { api.clearProgress(7) } returns Response.error(500, "".toResponseBody())

        assertThat(mark.clearProgress(7)).isFalse()
        verify(exactly = 0) { downloads.onFinishedMarkRemoved(any(), any()) }
    }
}
