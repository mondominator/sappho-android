package com.sappho.audiobooks.data.repository

import android.content.Context
import coil.Coil
import coil.ImageLoader
import coil.annotation.ExperimentalCoilApi
import com.sappho.audiobooks.data.remote.LogoutRequest
import com.sappho.audiobooks.data.remote.MessageResponse
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.download.DownloadManager
import com.sappho.audiobooks.download.KeptDownloads
import com.sappho.audiobooks.notifications.PhoneNotifications
import com.sappho.audiobooks.service.PlaybackController
import com.sappho.audiobooks.service.PlayerState
import com.sappho.audiobooks.sync.PendingProgressReplayer
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.Response
import java.io.IOException

class SessionTeardownTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val context = mockk<Context>(relaxed = true)
    private val api = mockk<SapphoApi>()
    private val auth = mockk<AuthRepository>(relaxed = true)
    private val downloads = mockk<DownloadManager>(relaxed = true)
    private val playerState = mockk<PlayerState>(relaxed = true)
    private val playback = mockk<PlaybackController>(relaxed = true)
    private val phoneNotifications = mockk<PhoneNotifications>(relaxed = true)
    private val kept = mockk<KeptDownloads>(relaxed = true)
    private val replayer = mockk<PendingProgressReplayer>(relaxed = true)
    private val covers = mockk<ImageLoader>(relaxed = true)
    private lateinit var teardown: SessionTeardown

    @Before
    fun setup() {
        Coil.setImageLoader(covers)
        every { context.cacheDir } returns tmp.root
        every { auth.getAccountKeySync() } returns "https://s#1"
        every { auth.getRefreshTokenSync() } returns "refresh-123"
        teardown = SessionTeardown(context, api, auth, downloads, playerState, playback, phoneNotifications, kept, replayer)
    }

    @After
    fun tearDown() = Coil.reset()

    @Test
    fun `logout stops playback, revokes server-side, then clears queue and tokens`() = runTest {
        coEvery { api.logout(any()) } returns Response.success(MessageResponse("ok", null))

        teardown.logout()

        coVerifyOrder {
            playback.stopAllForLogout(true)
            api.logout(LogoutRequest("refresh-123"))
            downloads.clearPendingProgressForAccount("https://s#1")
            kept.forget()
            auth.clearToken()
        }
        verify { auth.clearUserInfo() }
        verify { downloads.onAccountChanged() }
        // Downloads are kept (scoped to the account), never deleted at logout
        verify(exactly = 0) { downloads.deleteDownload(any()) }
    }

    @OptIn(ExperimentalCoilApi::class)
    @Test
    fun `the covers go with the session`() = runTest {
        teardown.logout()
        verify { covers.memoryCache!!.clear() }
        verify(timeout = 2_000) { covers.diskCache!!.clear() }
    }

    @Test
    fun `what waited for a connection is sent once more before the sign-in ends`() = runTest {
        every { replayer.hasWaiting() } returns true
        teardown.logout()
        coVerifyOrder {
            playback.stopAllForLogout(true)
            replayer.replayAll()
            api.logout(any())
            downloads.clearPendingProgressForAccount("https://s#1")
        }
    }

    @Test
    fun `a server that doesn't answer doesn't hold the logout up`() = runTest {
        every { replayer.hasWaiting() } returns true
        coEvery { replayer.replayAll() } coAnswers { awaitCancellation() }
        teardown.logout()
        verify { auth.clearToken() }
    }

    @Test
    fun `logout still completes locally when the server is unreachable`() = runTest {
        coEvery { api.logout(any()) } throws IOException("offline")

        teardown.logout()

        verify { downloads.clearPendingProgressForAccount("https://s#1") }
        verify { auth.clearToken() }
    }

    @Test
    fun `session expiry keeps the account-scoped queue and does not call the server`() = runTest {
        teardown.onSessionExpired()

        coVerify { playback.stopAllForLogout(false) }
        coVerify(exactly = 0) { api.logout(any()) }
        verify(exactly = 0) { downloads.clearPendingProgressForAccount(any()) }
        verify(exactly = 0) { kept.forget() }
        verify { auth.clearToken() }
    }

    @Test
    fun `only a logout by the person turns the phone's notifications off`() = runTest {
        coEvery { api.logout(any()) } returns Response.success(MessageResponse("ok", null))

        teardown.onSessionExpired()
        verify { phoneNotifications.signedOut() }
        verify(exactly = 0) { phoneNotifications.turnOff() }

        teardown.logout()
        verify { phoneNotifications.turnOff() }
    }
}
