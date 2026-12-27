package com.sappho.audiobooks.di

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.sappho.audiobooks.data.remote.LoginRequest
import com.sappho.audiobooks.data.remote.QuietAuth
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.repository.AuthRepository
import com.sappho.audiobooks.data.repository.Session
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * An expired token that could not be renewed, through the production clients:
 * only the server's own refusal of the refresh signs out. Anything else fails
 * the request, and the next one tries again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class KeepSignInTest {

    private val server = MockWebServer()
    private val elsewhere = MockWebServer()
    @Volatile private var token: String? = "old"
    @Volatile private var refreshToken: String? = "refresh-1"
    private val auth = mockk<AuthRepository>(relaxed = true)
    private lateinit var client: OkHttpClient
    private lateinit var api: SapphoApi

    private val renewed = answer(200, """{"token":"new","refreshToken":"refresh-2"}""")
    private val refusal = """{"error":"Invalid or expired refresh token"}"""
    private val page = "<!DOCTYPE html><html><body>Sign in to the network</body></html>"

    @Volatile private var refresh: () -> MockResponse = renewed
    @Volatile private var expired: () -> MockResponse = answer(401, "{}")
    @Volatile private var fresh: () -> MockResponse = answer(200, "[]")
    private val refreshes = AtomicInteger()

    private fun answer(status: Int, body: String): () -> MockResponse =
        { MockResponse().setResponseCode(status).setBody(body) }

    @Before
    fun setup() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/api/auth/refresh" -> {
                    refreshes.incrementAndGet()
                    refresh()
                }
                request.getHeader("Authorization") == "Bearer old" -> expired()
                else -> fresh()
            }
        }
        elsewhere.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = answer(401, refusal)()
        }
        every { auth.getServerUrlSync() } answers { address() }
        every { auth.getTokenSync() } answers { token }
        every { auth.getRefreshTokenSync() } answers { refreshToken }
        every { auth.currentSession() } answers { session() }
        every { auth.rotateTokens(any(), any(), any()) } answers {
            token = secondArg()
            refreshToken = thirdArg()
            true
        }
        every { auth.clearRefusedToken(any()) } answers {
            token = null
            refreshToken = null
        }
        val context: Application = ApplicationProvider.getApplicationContext()
        val gson = NetworkModule.provideGson()
        val refreshClient = NetworkModule.provideRefreshOkHttpClient(context, auth).newBuilder()
            .readTimeout(1, TimeUnit.SECONDS).build()
        client = NetworkModule.provideOkHttpClient(context, auth, NetworkModule.provideRefreshApi(refreshClient, gson))
        client.dispatcher.maxRequestsPerHost = 10
        api = NetworkModule.provideSapphoApi(NetworkModule.provideRetrofit(client, gson, context))
    }

    @After
    fun tearDown() {
        server.shutdown()
        elsewhere.shutdown()
    }

    private fun address() = server.url("/").toString().trimEnd('/')

    private fun session() = token?.let { Session(address(), it, "${address()}#1") }

    private fun signIn(refresh: String? = "refresh-1") {
        token = "old"
        refreshToken = refresh
    }

    private val kinds: Map<String, suspend () -> Int> = mapOf(
        "request" to { api.markNotificationRead(5).code() },
        "background check" to { api.checkNotifications(20, QuietAuth(session()!!)).code() }
    )

    /** The status, or null when the request failed like one without a connection. */
    private fun send(kind: suspend () -> Int): Int? = runBlocking {
        try {
            kind()
        } catch (_: IOException) {
            null
        }
    }

    private fun assertIsSignedIn(what: String) {
        assertWithMessage(what).that(token).isEqualTo("old")
        assertWithMessage(what).that(refreshToken).isEqualTo("refresh-1")
        verify(exactly = 0) { auth.triggerAuthError() }
    }

    private fun check(what: String, answer: () -> MockResponse) {
        for ((name, kind) in kinds) {
            signIn()
            refresh = answer
            assertWithMessage("$name, $what").that(send(kind)).isNull()
            assertIsSignedIn("$name, $what")

            refresh = renewed
            assertWithMessage("$name, $what: the next one").that(send(kind)).isEqualTo(200)
        }
    }

    @Test
    fun `no connection`() =
        check("dropped") { MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST) }

    @Test
    fun `no answer in time`() = check("timeout") { MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE) }

    @Test
    fun `a server in trouble`() {
        check("500", answer(500, """{"error":"Refresh failed"}"""))
        check("502", answer(502, page))
        check("503", answer(503, ""))
        check("429", answer(429, """{"error":"Too many attempts"}"""))
        check("404", answer(404, refusal))
    }

    @Test
    fun `a page that answers for the server with 200`() = check("page", answer(200, page))

    @Test
    fun `a page that answers for the server with 401 or 403`() {
        check("401", answer(401, page))
        check("403", answer(403, page))
        check("empty 401", answer(401, ""))
    }

    @Test
    fun `refused somewhere else`() = check("elsewhere") {
        MockResponse().setResponseCode(307).setHeader("Location", elsewhere.url("/api/auth/refresh").newBuilder().host("127.0.0.1").build())
    }

    @Test
    fun `an unreadable answer`() {
        check("nothing", answer(200, ""))
        check("no tokens", answer(200, "{}"))
        check("empty tokens", answer(200, """{"token":"","refreshToken":""}"""))
        check("a list", answer(200, "[]"))
        check("cut off", answer(200, """{"token":"ne"""))
    }

    @Test
    fun `the server's refusal signs out`() {
        for (status in listOf(401, 403)) {
            signIn()
            refresh = answer(status, refusal)
            assertThat(send(kinds.getValue("request"))).isEqualTo(401)
            assertThat(token).isNull()
            verify { auth.triggerAuthError() }
        }
    }

    /** The token is seconds old, so it is not the token: a wrong current password, say. */
    @Test
    fun `a refusal with a fresh token is about the request`() {
        fresh = answer(401, """{"error":"Current password is incorrect"}""")
        assertThat(send(kinds.getValue("request"))).isEqualTo(401)
        assertThat(token).isEqualTo("new")
        verify(exactly = 0) { auth.triggerAuthError() }
    }

    /** The stored sign-in cannot be read for a moment, and is back when the answer arrives, or later. */
    @Test
    fun `a request without a sign-in says nothing about it, and is not sent`() {
        var arrived = 0
        fresh = { arrived++; answer(401, refusal)() }
        for (isBack in listOf(true, false)) {
            token = null
            every { auth.currentSession() } answers { null } andThenAnswer { if (isBack) session() else null }
            assertThat(send { api.getInProgress(limit = 1).code() }).isNull()
            assertThat(send { api.getAudiobook(5).code() }).isNull()
        }
        assertThat(arrived).isEqualTo(0)
        verify(exactly = 0) { auth.triggerAuthError() }
    }

    @Test
    fun `what works signed out is sent, and its refusal ends no sign-in`() {
        token = null
        fresh = answer(401, "{\"error\":\"Invalid username or password\"}")
        assertThat(send { api.login(LoginRequest("ann", "wrong")).code() }).isEqualTo(401)
        assertThat(send { api.getHealth().code() }).isEqualTo(401)
        verify(exactly = 0) { auth.triggerAuthError() }
    }

    @Test
    fun `without a refresh token only the server's refusal signs out`() {
        signIn(refresh = null)
        expired = answer(401, page)
        send(kinds.getValue("request"))
        verify(exactly = 0) { auth.triggerAuthError() }

        expired = answer(401, """{"error":"Invalid or expired token"}""")
        send(kinds.getValue("request"))
        verify { auth.triggerAuthError() }
        assertThat(refreshes.get()).isEqualTo(0)
    }

    /** Ten requests refused at the same moment. */
    private fun tenAtOnce(): List<Int?> {
        val together = CountDownLatch(10)
        expired = {
            together.countDown()
            together.await(10, TimeUnit.SECONDS)
            MockResponse().setResponseCode(401).setBody("{}")
        }
        return runBlocking {
            (1..10).map { async(Dispatchers.IO) { send(kinds.getValue("request")) } }.awaitAll()
        }
    }

    @Test
    fun `several at once share one refresh`() {
        assertThat(tenAtOnce().toSet()).containsExactly(200)
        assertThat(refreshes.get()).isEqualTo(1)
    }

    @Test
    fun `several at once share a refresh that failed`() {
        refresh = {
            Thread.sleep(500) // the others are waiting by now
            MockResponse().setResponseCode(503)
        }
        assertThat(tenAtOnce().toSet()).containsExactly(null)
        assertThat(refreshes.get()).isEqualTo(1)
        assertIsSignedIn("ten at once")
        refresh = renewed
        expired = answer(401, "{}")
        assertThat(send(kinds.getValue("request"))).isEqualTo(200)
    }
}
