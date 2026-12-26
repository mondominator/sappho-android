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
 * The background check through the production clients, with two servers: it
 * stays with the account it started with, whatever happens meanwhile.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class BackgroundCheckAccountTest {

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
                    .setBody("""{"token":"new","refreshToken":"refresh-2"}""")
            }
            asked += "$name ${request.path} ${request.getHeader("Authorization")}"
            onCheck()
            return if (request.getHeader("Authorization") == "Bearer old") {
                MockResponse().setResponseCode(401).setBody("{}")
            } else {
                MockResponse().setBody("[]")
            }
        }
    }

    private fun check(): Int? = runBlocking {
        try {
            api.checkNotifications(20, QuietAuth(session()!!)).code()
        } catch (_: java.io.IOException) {
            null
        }
    }

    private fun assertNobodyWasSignedOut() {
        verify(exactly = 0) { auth.triggerAuthError() }
        verify(exactly = 0) { auth.clearToken() }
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
