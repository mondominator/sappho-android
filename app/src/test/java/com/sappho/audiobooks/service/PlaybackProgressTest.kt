package com.sappho.audiobooks.service

import android.app.Application
import android.os.Looper
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.repository.AuthRepository
import com.sappho.audiobooks.data.repository.Session
import com.sappho.audiobooks.domain.model.Audiobook
import com.sappho.audiobooks.download.DownloadManager
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import retrofit2.Response
import java.io.IOException

/** A position leaves the queue on this phone only when the server has it. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PlaybackProgressTest {

    private val api = mockk<SapphoApi>()
    private val auth = mockk<AuthRepository>(relaxed = true)
    private val downloads = mockk<DownloadManager>(relaxed = true)
    private var account = "https://books.example#1"

    @Before
    fun setup() {
        every { auth.getAccountKeySync() } answers { account }
        every { auth.currentSession() } answers { Session("https://books.example", "token", account) }
    }

    private fun stopAt(position: Long) {
        val service = Robolectric.buildService(AudioPlaybackService::class.java).get()
        service.api = api
        service.authRepository = auth
        service.downloadManager = downloads
        service.playerState = PlayerState().apply {
            updateAudiobook(
                Audiobook(
                    id = 7, title = "Tin Harbour", author = null, narrator = null, series = null,
                    seriesPosition = null, duration = 3600, genre = null, publishYear = null, isbn = null,
                    asin = null, description = null, coverImage = null, progress = null
                )
            )
            updateDuration(3600)
            updatePosition(position)
        }
        service.stopPlayback()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `sent, so nothing waits any more`() {
        coEvery { api.updateProgress(any(), any()) } returns Response.success(Unit)
        stopAt(1200)
        verify { downloads.clearPendingProgress(7) }
    }

    @Test
    fun `refused or out of reach, so it waits`() {
        val answers = listOf(401, 429, 500, 503).map { code -> { Response.error<Unit>(code, "{}".toResponseBody()) } } +
            { throw IOException("offline") }
        for (answer in answers) {
            clearMocks(downloads, answers = false)
            coEvery { api.updateProgress(any(), any()) } answers { answer() }
            stopAt(1200)
            verify(exactly = 0) { downloads.clearPendingProgress(any()) }
            verify { downloads.saveOfflineProgress(7, 1200) }
        }
    }

    @Test
    fun `an answer after somebody else signed in changes nothing of theirs`() {
        for (code in listOf(200, 500)) {
            account = "https://books.example#1"
            clearMocks(downloads, answers = false)
            coEvery { api.updateProgress(any(), any()) } answers {
                account = "https://books.example#2"
                if (code == 200) Response.success(Unit) else Response.error(code, "{}".toResponseBody())
            }
            stopAt(1200)
            verify(exactly = 1) { downloads.saveOfflineProgress(7, 1200) } // before it was sent
            verify(exactly = 0) { downloads.clearPendingProgress(any()) }
        }
    }
}
