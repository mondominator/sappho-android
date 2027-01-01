package com.sappho.audiobooks.service

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.repository.AuthRepository
import com.sappho.audiobooks.data.repository.Session
import com.sappho.audiobooks.domain.model.Audiobook
import com.sappho.audiobooks.download.DownloadManager
import com.sappho.audiobooks.download.DownloadQueue
import com.sappho.audiobooks.download.KeptDownloads
import com.sappho.audiobooks.util.NetworkMonitor
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import retrofit2.Response
import java.io.File
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** A download that is cut off goes on where it was, and never with the bytes of another file. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class InterruptedDownloadTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()
    private val account = "https://books.example#1"
    private val auth = mockk<AuthRepository>(relaxed = true)
    private val api = mockk<SapphoApi>(relaxed = true)
    private val isOnline = MutableStateFlow(true)
    private lateinit var downloads: DownloadManager
    private lateinit var kept: KeptDownloads
    private lateinit var service: DownloadService

    private val oldFile = Random(1).nextBytes(400_000)
    private val newFile = Random(2).nextBytes(300_000)

    /** The Range of each request for the file, or "all". */
    private val asked = Collections.synchronizedList(mutableListOf<String>())
    @Volatile private var answer: (RecordedRequest) -> MockResponse = { file(oldFile, "\"old\"") }

    private val dir by lazy { downloads.downloadsDirForCurrentAccount()!! }
    private val target get() = File(dir, "audiobook_7.m4b")
    private val part get() = File(dir, "audiobook_7.m4b.part")
    private val etag get() = File(dir, "audiobook_7.m4b.part.etag")
    private val state get() = downloads.downloadStates.value[7]

    @Before
    fun setup() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                asked += request.getHeader("Range") ?: "all"
                return answer(request)
            }
        }
        val address = server.url("/").toString().trimEnd('/')
        every { auth.getAccountKeySync() } returns account
        every { auth.currentSession() } returns Session(address, "token", account)
        every { auth.isAuthenticated } returns MutableStateFlow(true)
        every { auth.authError } returns MutableStateFlow(false)
        coEvery { api.getAudiobook(7) } returns Response.success(
            Audiobook(
                id = 7, title = "Tin Harbour", author = null, narrator = null, series = null,
                seriesPosition = null, duration = 36_000, genre = null, publishYear = null, isbn = null,
                asin = null, description = null, coverImage = null, progress = null
            )
        )
        coEvery { api.getChapters(7) } returns Response.success(emptyList())
        downloads = DownloadManager(context, auth)
        kept = KeptDownloads(context, auth)
        service = Robolectric.buildService(DownloadService::class.java).get()
        for ((name, value) in mapOf(
            "authRepository" to auth, "downloadManager" to downloads, "api" to api, "kept" to kept,
            "okHttpClient" to OkHttpClient(), "retryBaseDelayMs" to 1L,
            "networkMonitor" to mockk<NetworkMonitor> { every { isOnline } returns this@InterruptedDownloadTest.isOnline }
        )) {
            DownloadService::class.java.declaredFields.find { it.name == name }?.apply { isAccessible = true }?.set(service, value)
        }
    }

    @After
    fun tearDown() {
        service.onDestroy()
        server.shutdown()
        File(context.filesDir, "audiobooks").deleteRecursively()
        File(context.filesDir, "downloads_metadata.json").delete()
    }

    private fun file(bytes: ByteArray, etag: String, from: Int = 0): MockResponse {
        val response = MockResponse().setHeader("ETag", etag).setBody(Buffer().write(bytes, from, bytes.size - from))
        return if (from == 0) response
        else response.setResponseCode(206).setHeader("Content-Range", "bytes $from-${bytes.size - 1}/${bytes.size}")
    }

    private fun startOf(request: RecordedRequest) =
        request.getHeader("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0

    private fun noSignal() = MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)

    private fun command(action: String, id: Int = 7) {
        service.onStartCommand(
            Intent(context, DownloadService::class.java).setAction("com.sappho.audiobooks.$action")
                .putExtra("audiobook_id", id).putExtra("audiobook_title", "Tin Harbour"),
            0, 1
        )
    }

    private fun waitUntil(condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(50)
        while (!condition() && System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertWithMessage("asked for $asked, $state").that(condition()).isTrue()
    }

    /** Asking for a book that is just being finished changes nothing. */
    private fun startAgain() {
        val queue = DownloadService::class.java.getDeclaredField("queue").apply { isAccessible = true }.get(service) as DownloadQueue
        waitUntil { queue.isIdle }
        command("START_DOWNLOAD")
    }

    private fun halfIsThere() {
        dir.mkdirs()
        part.writeBytes(oldFile.copyOf(200_000))
        etag.writeText("\"old\"")
    }

    /** Cut off half way, and then there is no signal. */
    private fun loseSignal() {
        answer = { request ->
            if (startOf(request) == 0) {
                file(oldFile, "\"old\"").setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
            } else {
                isOnline.value = false
                noSignal()
            }
        }
        command("START_DOWNLOAD")
        waitUntil { asked.size >= 5 && (state?.isDownloading != true || state.toString().contains("isWaiting=true")) }
    }

    @Test
    fun `it waits for a network and goes on where it was`() {
        loseSignal()
        assertThat(state!!.isDownloading).isTrue()
        assertThat(state!!.error).isNull()
        val saved = part.length()
        assertThat(saved).isGreaterThan(0)

        asked.clear()
        answer = { file(oldFile, "\"old\"", from = startOf(it)) }
        isOnline.value = true
        waitUntil { state?.isCompleted == true }
        assertThat(asked).containsExactly("bytes=$saved-")
        assertThat(target.readBytes()).isEqualTo(oldFile)
        assertThat(dir.list()).asList().containsExactly(target.name)
    }

    @Test
    fun `it can be cancelled while it waits`() {
        loseSignal()
        command("CANCEL_DOWNLOAD")
        waitUntil { state == null }
        assertThat(part.exists()).isFalse()
    }

    @Test
    fun `out of time, it goes on when the app is opened`() {
        loseSignal()
        val saved = part.length()
        service.onTimeout(1, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        waitUntil { state?.error != null }
        assertThat(part.length()).isEqualTo(saved)

        kept.appOpened()
        assertThat(shadowOf(context as Application).nextStartedService.getIntExtra("audiobook_id", -1)).isEqualTo(7)
        kept.appOpened()
        assertThat(shadowOf(context).nextStartedService).isNull()
    }

    @Test
    fun `a server in trouble ends it, and the next try goes on`() {
        halfIsThere()
        answer = { MockResponse().setResponseCode(500) }
        command("START_DOWNLOAD")
        waitUntil { state?.error != null }

        asked.clear()
        answer = { file(oldFile, "\"old\"", from = startOf(it)) }
        startAgain()
        waitUntil { state?.isCompleted == true }
        assertThat(asked).containsExactly("bytes=200000-")
        assertThat(target.readBytes()).isEqualTo(oldFile)
    }

    @Test
    fun `a file that changed on the server is fetched from the start`() {
        // As it should be, and from a server that sends the range all the same
        for (respectsIfRange in listOf(true, false)) {
            halfIsThere()
            answer = { file(newFile, "\"new\"", from = if (respectsIfRange) 0 else startOf(it)) }
            startAgain()
            waitUntil { state?.isCompleted == true }
            assertThat(target.readBytes()).isEqualTo(newFile)
            downloads.deleteDownload(7)
        }
    }

    @Test
    fun `a file that got shorter than what is there is fetched from the start`() {
        halfIsThere()
        val short = newFile.copyOf(1_000)
        answer = {
            if (startOf(it) == 0) file(short, "\"new\"")
            else MockResponse().setResponseCode(416).setHeader("Content-Range", "bytes */1000").setBody("no")
        }
        command("START_DOWNLOAD")
        waitUntil { state?.isCompleted == true }
        assertThat(target.readBytes()).isEqualTo(short)
    }

    @Test
    fun `bytes of an unknown version are not used`() {
        halfIsThere()
        etag.delete()
        answer = { file(newFile, "\"new\"", from = startOf(it)) }
        command("START_DOWNLOAD")
        waitUntil { state?.isCompleted == true }
        assertThat(target.readBytes()).isEqualTo(newFile)
    }

    @Test
    fun `the sign-in page of a public network is not a book`() {
        halfIsThere()
        answer = {
            if (asked.size == 1) MockResponse().setHeader("Content-Type", "text/html").setBody("<html>Welcome</html>")
            else file(oldFile, "\"old\"", from = startOf(it))
        }
        command("START_DOWNLOAD")
        waitUntil { state?.isCompleted == true }
        assertThat(target.readBytes()).isEqualTo(oldFile)
        assertThat(asked).containsExactly("bytes=200000-", "bytes=200000-")
    }
}
