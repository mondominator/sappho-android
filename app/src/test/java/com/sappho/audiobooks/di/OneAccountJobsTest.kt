package com.sappho.audiobooks.di

import android.app.Application
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.repository.AuthRepository
import com.sappho.audiobooks.data.repository.Session
import com.sappho.audiobooks.data.repository.UserPreferencesRepository
import com.sappho.audiobooks.download.DownloadManager
import com.sappho.audiobooks.download.KeptDownloads
import com.sappho.audiobooks.download.PendingProgress
import com.sappho.audiobooks.presentation.library.LibraryViewModel
import com.sappho.audiobooks.service.DownloadService
import com.sappho.audiobooks.service.UploadService
import com.sappho.audiobooks.service.UploadStatus
import com.sappho.audiobooks.sync.PendingProgressReplayer
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Work that takes several requests, through the production client: it belongs
 * to the person it was started for, and ends when they are not signed in any
 * more.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class OneAccountJobsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()
    private val auth = mockk<AuthRepository>(relaxed = true)
    private val downloads = mockk<DownloadManager>(relaxed = true)
    private val isAuthenticated = MutableStateFlow(true)
    private val authError = MutableStateFlow(false)
    private val accountListeners = mutableListOf<() -> Unit>()
    private lateinit var kept: KeptDownloads
    private lateinit var client: OkHttpClient
    private lateinit var api: SapphoApi

    @Volatile private var token: String? = "mine"
    private val account get() = token?.let { "${address()}#${if (it == "theirs") 2 else 1}" }

    /** "METHOD /path token" of each request. */
    private val asked = Collections.synchronizedList(mutableListOf<String>())
    @Volatile private var onRequest: (Int) -> Unit = {}
    @Volatile private var answer: () -> MockResponse = { MockResponse().setBody("{}") }

    @Before
    fun setup() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                asked += "${request.method} ${request.path} ${request.getHeader("Authorization")?.removePrefix("Bearer ")}"
                onRequest(asked.size)
                return answer()
            }
        }
        every { auth.getServerUrlSync() } answers { address() }
        every { auth.getTokenSync() } answers { token }
        every { auth.getAccountKeySync() } answers { account }
        every { auth.currentSession() } answers { token?.let { Session(address(), it, account) } }
        every { auth.isAuthenticated } returns isAuthenticated
        every { auth.authError } returns authError
        every { auth.addAccountChangeListener(capture(accountListeners)) } returns Unit
        kept = KeptDownloads(context, auth)
        val gson = NetworkModule.provideGson()
        client = NetworkModule.provideOkHttpClient(context, auth, mockk())
        api = NetworkModule.provideSapphoApi(NetworkModule.provideRetrofit(client, gson, context))
    }

    @After
    fun tearDown() {
        client.dispatcher.cancelAll()
        server.shutdown()
        UploadService.resetState()
    }

    /** Of another server. */
    @Volatile private var otherAddress: String? = null
    private fun address() = otherAddress ?: server.url("/").toString().trimEnd('/')

    private fun signIn(next: String?) {
        token = next
        isAuthenticated.value = next != null
        accountListeners.forEach { it() }
    }

    private fun waitUntil(condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (!condition() && System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        assertThat(condition()).isTrue()
    }

    // Positions that waited for a connection

    private val waiting = listOf(7, 8, 9).map { PendingProgress(it, 1200, 1L, "") }

    private fun replay() = runBlocking {
        val mine = waiting.map { it.copy(accountKey = account!!) }
        every { downloads.getPendingProgressList() } returns mine
        PendingProgressReplayer(api, downloads, auth).replayAll()
    }

    @Test
    fun `the queue is sent`() {
        assertThat(replay().synced).isEqualTo(3)
        assertThat(asked).hasSize(3)
    }

    @Test
    fun `the rest of the queue stays when somebody else signs in`() {
        for (next in listOf("theirs", null)) {
            token = "mine"
            asked.clear()
            onRequest = { token = next }
            replay()
            assertThat(asked).containsExactly("POST /api/audiobooks/7/progress mine")
        }
        verify(exactly = 0) { downloads.clearPendingProgressIfUnchanged(match { it.audiobookId != 7 }) }
    }

    // Files that are uploaded one after another

    private lateinit var uploads: UploadService

    private fun upload(files: Int) {
        val uris = (1..files).map { number ->
            Uri.parse("content://files/$number").also {
                shadowOf(context.contentResolver).registerInputStream(it, "audio $number".byteInputStream())
            }
        }
        val service = Robolectric.buildService(UploadService::class.java).get()
        uploads = service
        service.api = api
        inject(service, "authRepository", auth)
        service.onStartCommand(
            Intent(context, UploadService::class.java)
                .setAction("com.sappho.audiobooks.UPLOAD_SEPARATE")
                .putParcelableArrayListExtra("uris", ArrayList(uris)),
            0, 1
        )
    }

    /** Set by Hilt otherwise. */
    private fun inject(target: Any, name: String, value: Any) {
        target.javaClass.fields.find { it.name == name }?.set(target, value)
            ?: target.javaClass.declaredFields.find { it.name == name }?.apply { isAccessible = true }?.set(target, value)
    }

    private fun uploadStatus() = UploadService.uploadState.value.status

    @Test
    fun `files are uploaded`() {
        upload(2)
        waitUntil { uploadStatus() == UploadStatus.SUCCESS }
        assertThat(asked).containsExactly("POST /api/upload mine", "POST /api/upload mine")
    }

    @Test
    fun `the next file is not uploaded as somebody else`() {
        onRequest = { token = "theirs" }
        upload(3)
        waitUntil { uploadStatus() == UploadStatus.ERROR || asked.size == 3 }
        assertThat(asked).containsExactly("POST /api/upload mine")
    }

    @Test
    fun `signing out ends the upload`() {
        answer = { MockResponse().setBody("{}").setHeadersDelay(10, TimeUnit.SECONDS) }
        upload(2)
        waitUntil { asked.size == 1 }
        val before = System.nanoTime()
        signIn(null)
        waitUntil { uploadStatus() == UploadStatus.ERROR }
        assertThat(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - before)).isLessThan(8)
        assertThat(asked).containsExactly("POST /api/upload mine")
    }

    @Test
    fun `an upload ends when the system's time for it is up`() {
        answer = { MockResponse().setBody("{}").setHeadersDelay(5, TimeUnit.SECONDS) }
        upload(2)
        waitUntil { asked.size == 1 }
        uploads.onTimeout(1, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        assertThat(uploadStatus()).isEqualTo(UploadStatus.ERROR)
        assertThat(UploadService.uploadState.value.message).contains("stopped by the system")
        assertThat(shadowOf(uploads).isStoppedBySelf).isTrue()
        idle(seconds = 6)
        assertThat(asked).containsExactly("POST /api/upload mine")
    }

    // Downloads that wait for each other

    @Test
    fun `signing out ends the downloads that wait`() {
        downloadThree(onFirst = { signIn(null) }, afterwards = { signIn("theirs") })
        assertThat(asked).containsExactly("GET /api/audiobooks/1 mine")
    }

    /** Signed out so shortly that nobody was told. */
    @Test
    fun `the downloads that wait are not made as somebody else`() {
        downloadThree(onFirst = { token = "theirs" })
        assertThat(asked).containsExactly("GET /api/audiobooks/1 mine")
        for (id in 2..3) verify { downloads.clearDownloadState(id) }
    }

    /** The books that were asked for again. */
    private fun startedAgain() = generateSequence { shadowOf(context).nextStartedService }
        .map { "${it.getIntExtra("audiobook_id", -1)} ${it.getStringExtra("audiobook_title")}" }.toList()

    @Test
    fun `after a refused sign-in the downloads go on for the same person`() {
        downloadThree(onFirst = { signIn(null) })
        assertThat(asked).containsExactly("GET /api/audiobooks/1 mine")
        for (id in 1..3) verify { downloads.clearDownloadState(id) }
        assertThat(startedAgain()).isEmpty()

        signIn("mine")
        assertThat(startedAgain()).containsExactly("1 Book 1", "2 Book 2", "3 Book 3").inOrder()
        signIn(null)
        signIn("mine")
        assertThat(startedAgain()).isEmpty()
    }

    /** Then the app is signed out when it is opened. */
    @Test
    fun `also when the sign-in could not be renewed at all`() {
        downloadThree(onFirst = { authError.value = true })
        assertThat(asked).containsExactly("GET /api/audiobooks/1 mine")
        signIn(null)
        authError.value = false
        signIn("mine")
        assertThat(startedAgain()).containsExactly("1 Book 1", "2 Book 2", "3 Book 3").inOrder()
    }

    @Test
    fun `after a refused sign-in the downloads end when somebody else signs in`() {
        downloadThree(onFirst = { signIn(null) })
        signIn("theirs")
        signIn(null)
        signIn("mine")
        assertThat(startedAgain()).isEmpty()
    }

    @Test
    fun `signing out on purpose ends the downloads`() {
        downloadThree(onFirst = { kept.forget(); signIn(null) })
        signIn("mine")
        assertThat(startedAgain()).isEmpty()
    }

    @Test
    fun `after signing out on purpose and in again, a refused sign-in keeps them as before`() {
        kept.forget()
        signIn(null)
        signIn("mine")
        downloadThree(onFirst = { signIn(null) })
        signIn("mine")
        assertThat(startedAgain()).containsExactly("1 Book 1", "2 Book 2", "3 Book 3").inOrder()
    }

    @Test
    fun `the same user number on another server is somebody else`() {
        downloadThree(onFirst = { signIn(null) })
        otherAddress = "http://other.example"
        signIn("mine")
        assertThat(startedAgain()).isEmpty()
        signIn(null)
        otherAddress = null
        signIn("mine")
        assertThat(startedAgain()).isEmpty()
    }

    @Test
    fun `a download that goes on is not made as somebody who signed in meanwhile`() {
        downloadThree(onFirst = { signIn(null) })
        signIn("mine")
        val again = generateSequence { shadowOf(context).nextStartedService }.toList()
        assertThat(again).hasSize(3)
        asked.clear()
        signIn("theirs")
        again.forEach { service.onStartCommand(it, 0, 9) }
        idle(seconds = 2)
        assertThat(asked).isEmpty()
    }

    @Test
    fun `a cancelled download is not kept`() {
        downloadThree(onFirst = {}, afterwards = {}, cancel = true)
        signIn(null)
        signIn("mine")
        assertThat(startedAgain()).isEmpty()
    }

    private lateinit var service: DownloadService

    private fun idle(seconds: Long) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
        while (System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    private fun downloadThree(onFirst: () -> Unit, afterwards: () -> Unit = {}, cancel: Boolean = false) {
        every { downloads.downloadsDirForCurrentAccount() } answers { account?.let { tmp.root } }
        service = Robolectric.buildService(DownloadService::class.java).get()
        inject(service, "authRepository", auth)
        inject(service, "downloadManager", downloads)
        inject(service, "api", api)
        inject(service, "okHttpClient", client)
        inject(service, "kept", kept)
        val allWait = CountDownLatch(1)
        onRequest = {
            allWait.await(20, TimeUnit.SECONDS)
            if (it == 1) onFirst()
        }
        answer = { MockResponse().setResponseCode(404).setBody("{}").setHeadersDelay(1, TimeUnit.SECONDS) }
        for (id in 1..3) {
            service.onStartCommand(
                Intent(context, DownloadService::class.java)
                    .setAction("com.sappho.audiobooks.START_DOWNLOAD").putExtra("audiobook_id", id)
                    .putExtra("audiobook_title", "Book $id"),
                0, id
            )
        }
        waitUntil { asked.isNotEmpty() }
        if (cancel) {
            for (id in 1..3) {
                service.onStartCommand(
                    Intent(context, DownloadService::class.java)
                        .setAction("com.sappho.audiobooks.CANCEL_DOWNLOAD").putExtra("audiobook_id", id),
                    0, 3 + id
                )
            }
        }
        allWait.countDown()
        waitUntil { cancel || token != "mine" || authError.value }
        afterwards()
        idle(seconds = 4)
    }

    // Many books at once

    @Test
    fun `the next hundred books are not deleted as somebody else`() {
        val viewModel = LibraryViewModel(api, auth, mockk<UserPreferencesRepository>(relaxed = true), mockk())
        (1..150).forEach(viewModel::toggleBookSelection)
        onRequest = { if (asked.last().contains("batch/delete")) token = "theirs" }
        var isDone = false
        viewModel.batchDelete { _, _ -> isDone = true }
        waitUntil { isDone }
        assertThat(asked.filter { "batch/delete" in it }).containsExactly("POST /api/audiobooks/batch/delete mine")
    }
}
