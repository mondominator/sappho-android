package com.sappho.audiobooks.di

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.sappho.audiobooks.data.remote.QuietAuth
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.repository.AuthRepository
import com.sappho.audiobooks.data.repository.Session
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections

/**
 * Requests through the production clients, with two servers: each stays with
 * the sign-in it started with, whatever happens meanwhile.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SignInSwitchTest {

    private data class SignIn(val server: String, val token: String?, val refresh: String?)

    /** "first /path Bearer token" or, for a refresh, the token in the body. */
    private val asked = Collections.synchronizedList(mutableListOf<String>())
    private val first = MockWebServer()
    private val second = MockWebServer()
    @Volatile private lateinit var signedIn: SignIn
    private lateinit var other: SignIn
    private val auth = mockk<AuthRepository>(relaxed = true)
    private lateinit var api: SapphoApi

    /** What the first server does; it answers 401 to the old token until then. */
    @Volatile private var onCheck: () -> Unit = {}
    @Volatile private var onRefresh: () -> Unit = {}
    @Volatile private var refreshStatus = 200
    @Volatile private var onReplay: () -> Unit = {}
    @Volatile private var replayStatus = 200

    @Before
    fun setup() {
        first.dispatcher = server("first")
        second.dispatcher = server("second")
        signedIn = SignIn(first.url("/").toString().trimEnd('/'), "old", "refresh-1")
        other = SignIn(second.url("/").toString().trimEnd('/'), "theirs", "refresh-theirs")
        every { auth.getServerUrlSync() } answers { signedIn.server }
        every { auth.getTokenSync() } answers { signedIn.token }
        every { auth.getRefreshTokenSync() } answers { signedIn.refresh }
        every { auth.getAccountKeySync() } answers { account(signedIn) }
        every { auth.currentSession() } answers { session() }
        every { auth.rotateTokens(any(), any(), any()) } answers {
            (signedIn.refresh == firstArg<String>()).also {
                if (it) signedIn = signedIn.copy(token = secondArg(), refresh = thirdArg())
            }
        }
        every { auth.clearRefusedToken(any()) } answers {
            if (signedIn.refresh == firstArg<String>()) signedIn = signedIn.copy(token = null, refresh = null)
        }
        val context: Application = ApplicationProvider.getApplicationContext()
        val gson = NetworkModule.provideGson()
        val refreshApi = NetworkModule.provideRefreshApi(NetworkModule.provideRefreshOkHttpClient(context, auth), gson)
        val client = NetworkModule.provideOkHttpClient(context, auth, refreshApi)
        api = NetworkModule.provideSapphoApi(NetworkModule.provideRetrofit(client, gson, context))
    }

    @After
    fun tearDown() {
        first.shutdown()
        second.shutdown()
    }

    private fun session() = account(signedIn)?.let { Session(signedIn.server, signedIn.token!!, it) }

    private fun account(of: SignIn) = of.token?.let { "${of.server}#${if (it == "theirs") 2 else 1}" }

    private fun server(name: String) = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            if (request.path == "/api/auth/refresh") {
                asked += "$name refresh ${Regex("refresh-[a-z0-9]+").find(request.body.readUtf8())?.value}"
                onRefresh()
                return MockResponse().setResponseCode(refreshStatus)
                    .setBody(if (refreshStatus == 200) """{"token":"new","refreshToken":"refresh-2"}""" else """{"error":"No"}""")
            }
            asked += "$name ${request.path} ${request.getHeader("Authorization")}"
            if (request.getHeader("Authorization") == "Bearer old") {
                onCheck()
                return MockResponse().setResponseCode(401).setBody("{}")
            }
            onReplay()
            return MockResponse().setResponseCode(replayStatus).setBody("[]")
        }
    }

    private fun check(): Int? = runBlocking {
        try {
            api.checkNotifications(20, QuietAuth(session()!!)).code()
        } catch (_: java.io.IOException) {
            null
        }
    }

    // The app's other requests, in front of the person

    private fun request(): Int? = runBlocking {
        try {
            api.markNotificationRead(5).code()
        } catch (_: java.io.IOException) {
            null
        }
    }

    private val theFirst = "first /api/notifications/5/read Bearer old"

    @Test
    fun `an ordinary request - an expired token is renewed`() {
        assertThat(request()).isEqualTo(200)
        assertThat(asked).containsExactly(
            theFirst, "first refresh refresh-1", "first /api/notifications/5/read Bearer new"
        ).inOrder()
    }

    @Test
    fun `an ordinary request - a refused refresh signs out`() {
        refreshStatus = 401
        assertThat(request()).isEqualTo(401)
        assertThat(signedIn.token).isNull()
        verify { auth.triggerAuthError() }
    }

    @Test
    fun `an ordinary request - a refused replay keeps the sign-in`() {
        replayStatus = 401
        assertThat(request()).isEqualTo(401)
        assertNobodyWasSignedOut()
    }

    @Test
    fun `an ordinary request - switched while it was under way`() {
        onCheck = { signedIn = other }
        assertThat(request()).isNotEqualTo(200)
        assertThat(asked).containsExactly(theFirst)
        assertThat(signedIn).isEqualTo(other)
        assertNobodyWasSignedOut()
    }

    @Test
    fun `an ordinary request - somebody else on the same server`() {
        val theirs = other.copy(server = signedIn.server)
        onCheck = { signedIn = theirs }
        assertThat(request()).isNotEqualTo(200)
        assertThat(asked).containsExactly(theFirst)
        assertThat(signedIn).isEqualTo(theirs)
        assertNobodyWasSignedOut()
    }

    @Test
    fun `an ordinary request - switched during the refresh`() {
        for (status in listOf(200, 401)) {
            val before = signedIn
            asked.clear()
            refreshStatus = status
            onRefresh = { signedIn = other }
            assertThat(request()).isNotEqualTo(200)
            assertThat(asked).containsExactly(theFirst, "first refresh refresh-1").inOrder()
            assertThat(signedIn).isEqualTo(other)
            signedIn = before
        }
        assertNobodyWasSignedOut()
    }

    @Test
    fun `an ordinary request - switched during a refused replay`() {
        replayStatus = 401
        onReplay = { signedIn = other }
        assertThat(request()).isEqualTo(401)
        assertThat(signedIn).isEqualTo(other)
        assertNobodyWasSignedOut()
    }

    private fun assertNobodyWasSignedOut() {
        verify(exactly = 0) { auth.triggerAuthError() }
        assertThat(signedIn.token).isNotNull()
    }

    @Test
    fun `an expired token is renewed`() {
        assertThat(check()).isEqualTo(200)
        assertThat(asked).containsExactly(
            "first /api/notifications?limit=20 Bearer old",
            "first refresh refresh-1",
            "first /api/notifications?limit=20 Bearer new"
        ).inOrder()
        assertThat(signedIn.refresh).isEqualTo("refresh-2")
    }

    @Test
    fun `a check does not wait long, but lets the refresh finish`() {
        val waits = mutableMapOf<String, Pair<Int, Int>>()
        val context: Application = ApplicationProvider.getApplicationContext()
        val gson = NetworkModule.provideGson()
        val refreshClient = NetworkModule.provideRefreshOkHttpClient(context, auth)
        val watched = NetworkModule.provideOkHttpClient(context, auth, NetworkModule.provideRefreshApi(refreshClient, gson))
            .newBuilder()
            .addInterceptor { chain ->
                waits[chain.request().url.encodedPath] = chain.connectTimeoutMillis() to chain.readTimeoutMillis()
                chain.proceed(chain.request())
            }
            .build()
        api = NetworkModule.provideSapphoApi(NetworkModule.provideRetrofit(watched, gson, context))

        check()
        request()

        assertThat(waits["/api/notifications"]).isEqualTo(15_000 to 15_000)
        assertThat(waits["/api/notifications/5/read"]).isEqualTo(60_000 to 300_000)
        assertThat(watched.callTimeoutMillis).isEqualTo(0)
        assertThat(refreshClient.readTimeoutMillis).isEqualTo(60_000)
    }

    @Test
    fun `a refused refresh signs nobody out`() {
        refreshStatus = 401
        assertThat(check()).isEqualTo(401)
        assertNobodyWasSignedOut()
    }

    @Test
    fun `switched during the first request`() {
        onCheck = { signedIn = other }

        assertThat(check()).isNotEqualTo(200)

        assertThat(asked).containsExactly("first /api/notifications?limit=20 Bearer old")
        assertThat(signedIn).isEqualTo(other)
        assertNobodyWasSignedOut()
    }

    @Test
    fun `switched to somebody else on the same server`() {
        val sameServer = SignIn(signedIn.server, "theirs", "refresh-theirs")
        onCheck = { signedIn = sameServer }

        assertThat(check()).isEqualTo(401)

        assertThat(asked).containsExactly("first /api/notifications?limit=20 Bearer old")
        assertNobodyWasSignedOut()
    }

    @Test
    fun `switched during the refresh`() {
        onRefresh = { signedIn = other }

        assertThat(check()).isNotEqualTo(200)

        assertThat(asked).containsExactly(
            "first /api/notifications?limit=20 Bearer old",
            "first refresh refresh-1"
        ).inOrder()
        assertThat(signedIn).isEqualTo(other)
        assertNobodyWasSignedOut()
    }

    @Test
    fun `switched before the first request leaves the phone`() {
        val session = session()!!
        signedIn = other

        runBlocking { api.checkNotifications(20, QuietAuth(session)) }

        assertThat(asked).containsExactly("first /api/notifications?limit=20 Bearer old")
        assertThat(signedIn).isEqualTo(other)
        assertNobodyWasSignedOut()
    }
}
