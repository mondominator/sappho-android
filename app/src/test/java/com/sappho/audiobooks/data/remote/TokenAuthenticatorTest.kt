package com.sappho.audiobooks.data.remote

import com.google.common.truth.Truth.assertThat
import com.google.gson.Gson
import com.sappho.audiobooks.data.repository.AuthRepository
import com.sappho.audiobooks.data.repository.Session
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

/**
 * End-to-end tests for [TokenAuthenticator] using MockWebServer. A real
 * OkHttpClient (with a simple auth-header interceptor + the authenticator) and
 * a real Retrofit refresh API both point at the same MockWebServer instance.
 */
class TokenAuthenticatorTest {

    private lateinit var mockWebServer: MockWebServer
    private lateinit var authRepository: AuthRepository
    private lateinit var refreshApi: SapphoApi
    private lateinit var client: OkHttpClient
    private val gson = Gson()

    @Before
    fun setup() {
        mockWebServer = MockWebServer()
        authRepository = mockk(relaxed = true)
        every { authRepository.rotateTokens(any(), any(), any()) } returns true
        every { authRepository.currentSession() } answers {
            authRepository.getTokenSync()?.let { Session(mockWebServer.url("/").toString().trimEnd('/'), it, "https://books.example#1") }
        }

        // Refresh API on the same server, no auth header (matches production wiring).
        refreshApi = Retrofit.Builder()
            .baseUrl(mockWebServer.url("/"))
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
            .create(SapphoApi::class.java)

        // Main client: injects the current access token then delegates 401s to the authenticator.
        client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val builder = chain.request().newBuilder()
                authRepository.currentSession()?.let { session ->
                    builder.header("Authorization", "Bearer ${session.token}").tag(Session::class.java, session)
                }
                chain.proceed(builder.build())
            }
            .authenticator(TokenAuthenticator(authRepository, refreshApi))
            .build()
    }

    @After
    fun tearDown() {
        mockWebServer.shutdown()
    }

    private fun protectedRequest(): Request =
        Request.Builder().url(mockWebServer.url("/api/audiobooks")).build()

    @Test
    fun `refreshes token and retries request on 401 then succeeds`() {
        // Given - a stored access token and refresh token
        every { authRepository.getTokenSync() } returns "stale-access"
        every { authRepository.getRefreshTokenSync() } returns "stored-refresh"

        // 401 for the protected call, 200 for the refresh (rotated tokens), 200 for the retry
        mockWebServer.enqueue(MockResponse().setResponseCode(401))
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"token":"fresh-access","refreshToken":"refresh-rotated"}""")
        )
        mockWebServer.enqueue(MockResponse().setResponseCode(200).setBody("[]"))

        // When
        val response = client.newCall(protectedRequest()).execute()

        // Then - the final response succeeds and tokens were rotated
        assertThat(response.isSuccessful).isTrue()
        assertThat(response.code).isEqualTo(200)
        verify { authRepository.rotateTokens("stored-refresh", "fresh-access", "refresh-rotated") }

        // Verify the refresh request carried the camelCase refreshToken in the body
        mockWebServer.takeRequest() // initial protected (401)
        val refreshRequest = mockWebServer.takeRequest()
        assertThat(refreshRequest.path).isEqualTo("/api/auth/refresh")
        val refreshBody = refreshRequest.body.readUtf8()
        assertThat(refreshBody).contains("\"refreshToken\":\"stored-refresh\"")

        // Verify the retry used the fresh access token
        val retryRequest = mockWebServer.takeRequest()
        assertThat(retryRequest.getHeader("Authorization")).isEqualTo("Bearer fresh-access")

        response.close()
    }

    @Test
    fun `clears tokens and gives up when refresh fails`() {
        // Given
        every { authRepository.getTokenSync() } returns "stale-access"
        every { authRepository.getRefreshTokenSync() } returns "stored-refresh"

        // 401 for the protected call, 401 for the refresh
        mockWebServer.enqueue(MockResponse().setResponseCode(401))
        mockWebServer.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"Invalid or expired refresh token"}"""))

        // When
        val response = client.newCall(protectedRequest()).execute()

        // Then - authenticator gives up, final response is 401, tokens cleared
        assertThat(response.code).isEqualTo(401)
        verify { authRepository.clearRefusedToken("stored-refresh") }
        verify(exactly = 0) { authRepository.rotateTokens(any(), any(), any()) }

        response.close()
    }

    @Test
    fun `keeps tokens and fails call when refresh returns transient 5xx`() {
        // Given
        every { authRepository.getTokenSync() } returns "stale-access"
        every { authRepository.getRefreshTokenSync() } returns "stored-refresh"

        // 401 for the protected call, 500 from the refresh endpoint (server restarting)
        mockWebServer.enqueue(MockResponse().setResponseCode(401))
        mockWebServer.enqueue(MockResponse().setResponseCode(500))

        // When - the authenticator throws IOException so the call fails as a network error
        val thrown = assertThrows(IOException::class.java) {
            client.newCall(protectedRequest()).execute()
        }

        // Then - credentials survive for a later retry; no 401 surfaced to trigger logout
        assertThat(thrown.message).contains("transiently")
        verify(exactly = 0) { authRepository.clearRefusedToken(any()) }
        verify(exactly = 0) { authRepository.rotateTokens(any(), any(), any()) }
    }

    @Test
    fun `keeps tokens and fails call when refresh request fails on the network`() {
        // Given
        every { authRepository.getTokenSync() } returns "stale-access"
        every { authRepository.getRefreshTokenSync() } returns "stored-refresh"

        // 401 for the protected call, then the server drops the refresh connection
        mockWebServer.enqueue(MockResponse().setResponseCode(401))
        mockWebServer.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))

        // When
        assertThrows(IOException::class.java) {
            client.newCall(protectedRequest()).execute()
        }

        // Then - a network blip during refresh must never destroy valid credentials
        verify(exactly = 0) { authRepository.clearRefusedToken(any()) }
        verify(exactly = 0) { authRepository.rotateTokens(any(), any(), any()) }
    }

    @Test
    fun `clears tokens when refresh is rejected with 403`() {
        // Given
        every { authRepository.getTokenSync() } returns "stale-access"
        every { authRepository.getRefreshTokenSync() } returns "stored-refresh"

        // 401 for the protected call, 403 from the refresh endpoint (token revoked)
        mockWebServer.enqueue(MockResponse().setResponseCode(401))
        mockWebServer.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":"Invalid or expired refresh token"}"""))

        // When
        val response = client.newCall(protectedRequest()).execute()

        // Then - definitive rejection clears tokens and lets the 401 drive logout
        assertThat(response.code).isEqualTo(401)
        verify { authRepository.clearRefusedToken("stored-refresh") }

        response.close()
    }

    @Test
    fun `does not attempt refresh when no refresh token stored`() {
        // Given - access token present but no refresh token
        every { authRepository.getTokenSync() } returns "stale-access"
        every { authRepository.getRefreshTokenSync() } returns null

        mockWebServer.enqueue(MockResponse().setResponseCode(401))

        // When
        val response = client.newCall(protectedRequest()).execute()

        // Then - the call fails with 401 and no refresh request was made
        assertThat(response.code).isEqualTo(401)
        assertThat(mockWebServer.requestCount).isEqualTo(1)
        verify(exactly = 0) { authRepository.rotateTokens(any(), any(), any()) }

        response.close()
    }

    @Test
    fun `does not try a refresh when the login request itself is rejected`() {
        // A stale session's refresh token is still stored when the user signs in again
        every { authRepository.getTokenSync() } returns null
        every { authRepository.getRefreshTokenSync() } returns "old-session-refresh"
        mockWebServer.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"Invalid username or password"}"""))

        val request = Request.Builder().url(mockWebServer.url("/api/auth/login"))
            .post(okhttp3.RequestBody.create(null, "{}")).build()
        client.newCall(request).execute().use { assertThat(it.code).isEqualTo(401) }

        assertThat(mockWebServer.requestCount).isEqualTo(1)
        verify(exactly = 0) { authRepository.clearRefusedToken(any()) }
    }
}
