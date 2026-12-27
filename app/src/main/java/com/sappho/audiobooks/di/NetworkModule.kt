package com.sappho.audiobooks.di

import android.content.Context
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.sappho.audiobooks.data.remote.OneAccount
import com.sappho.audiobooks.data.remote.QuietAuth
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.remote.TokenAuthenticator
import com.sappho.audiobooks.data.repository.AuthRepository
import com.sappho.audiobooks.data.repository.Session
import com.sappho.audiobooks.util.AuthErrorPolicy
import com.sappho.audiobooks.util.ClientIdentity
import com.sappho.audiobooks.util.parseApiErrorCode
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import com.google.gson.TypeAdapter
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.JsonWriter
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    /**
     * Retrofit's fixed base URL. Every request built against it is rewritten by
     * [serverUrlInterceptor] onto the server URL stored at request time. It must
     * NOT be the stored URL itself: Retrofit is a singleton built at startup, so
     * after the user typed a different server on the login screen, requests still
     * carried the old host, the interceptor took them for an external site and
     * sent the login to the old server (an SSL error once that name was gone).
     * `.invalid` never resolves, so an un-rewritten request can't leak anywhere.
     */
    internal const val PLACEHOLDER_BASE_URL = "http://sappho.invalid/"
    private const val PLACEHOLDER_HOST = "sappho.invalid"

    /** Enough of a 401 body to read its JSON `code`. */
    private const val ERROR_BODY_PEEK_BYTES = 4096L
    private const val CHECK_TIMEOUT_SECONDS = 15

    /**
     * True for hosts on a private/local network where the dynamic-URL rewrite
     * and auth header should apply. Covers loopback plus all three RFC-1918
     * blocks — including 172.16.0.0/12 (second octet 16-31), which is common
     * for Docker and corporate networks.
     */
    internal fun isPrivateNetworkHost(host: String): Boolean {
        if (host == "localhost" || host == "127.0.0.1") return true
        if (host.startsWith("192.168.") || host.startsWith("10.")) return true
        if (host.startsWith("172.")) {
            val secondOctet = host.split(".").getOrNull(1)?.toIntOrNull()
            return secondOctet != null && secondOctet in 16..31
        }
        return false
    }

    /**
     * True when a request is for some other site (a cover CDN, say): it is then
     * sent untouched, with no auth header. Requests built by Retrofit (the
     * placeholder host), for the current server, or for a private-network host
     * are ours and get rewritten onto the stored server URL.
     */
    internal fun isExternalRequest(requestHost: String, serverHost: String?): Boolean =
        serverHost != null &&
            requestHost != PLACEHOLDER_HOST &&
            requestHost != serverHost &&
            !isPrivateNetworkHost(requestHost)

    @Provides
    @Singleton
    fun provideGson(): Gson {
        // Lenient Float adapter: returns null instead of throwing on unparseable values.
        // The server stores some numeric fields (like rating) as TEXT, which can
        // cause "Expected a double but was STRING" errors during deserialization.
        val lenientFloatAdapter = object : TypeAdapter<Float?>() {
            override fun write(out: JsonWriter, value: Float?) {
                if (value == null) out.nullValue() else out.value(value)
            }

            override fun read(`in`: JsonReader): Float? {
                return when (`in`.peek()) {
                    JsonToken.NULL -> { `in`.nextNull(); null }
                    JsonToken.NUMBER -> `in`.nextDouble().toFloat()
                    JsonToken.STRING -> {
                        val s = `in`.nextString()
                        s.toFloatOrNull()
                    }
                    else -> { `in`.skipValue(); null }
                }
            }
        }

        return GsonBuilder()
            .setLenient()
            .registerTypeAdapter(Float::class.java, lenientFloatAdapter)
            .registerTypeAdapter(Float::class.javaObjectType, lenientFloatAdapter)
            .create()
    }

    private fun provideLoggingInterceptor(): HttpLoggingInterceptor {
        return HttpLoggingInterceptor().apply {
            redactHeader("Authorization")
            // HEADERS level: logs request/response headers without buffering bodies.
            // BODY level would buffer entire audio files into memory for logging
            // and cause ProgressRequestBody.writeTo to be called twice.
            level = if (com.sappho.audiobooks.BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.HEADERS
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
        }
    }

    /**
     * Rebuilds [originalUrl] against the stored server URL, preserving the
     * request path and query parameters.
     *
     * For subpath deployments (e.g. "https://host/sappho"), absolute request
     * URLs built from the server URL (Coil cover requests, stream URLs) already
     * contain the subpath in their path. Since the rewrite appends the original
     * path to the server URL (which also carries the subpath), the prefix would
     * be duplicated ("/sappho/sappho/api/..."). To prevent that, the server's
     * path prefix is stripped from the request path when it is already present
     * and the request targets the server host.
     *
     * Returns null when the server URL cannot be parsed.
     */
    internal fun rewriteUrlForServer(originalUrl: okhttp3.HttpUrl, serverUrl: String): okhttp3.HttpUrl? {
        val baseUrl = if (!serverUrl.endsWith("/")) "$serverUrl/" else serverUrl
        val httpUrl = baseUrl.toHttpUrlOrNull() ?: return null

        // Strip the server's own path prefix (subpath deployment) if the
        // request already includes it, so it isn't appended twice.
        val serverPrefix = httpUrl.encodedPath // e.g. "/sappho/" or "/"
        var requestPath = originalUrl.encodedPath
        if (serverPrefix != "/" &&
            originalUrl.host == httpUrl.host &&
            "$requestPath/".startsWith(serverPrefix)
        ) {
            requestPath = requestPath.removePrefix(serverPrefix.trimEnd('/'))
        }

        // Rebuild the request URL with the dynamic server URL, preserving query parameters
        val urlBuilder = httpUrl.newBuilder()
            .addPathSegments(requestPath.removePrefix("/"))

        // Copy all query parameters from the original request
        for (i in 0 until originalUrl.querySize) {
            val name = originalUrl.queryParameterName(i)
            val value = originalUrl.queryParameterValue(i)
            if (value != null) {
                urlBuilder.addQueryParameter(name, value)
            }
        }
        return urlBuilder.build()
    }

    /**
     * Interceptor that rewrites request URLs to the dynamically-configured
     * server URL and (optionally) injects the auth header.
     *
     * @param addAuthHeader when true, adds `Authorization: Bearer <token>` if a
     *   token is stored. The refresh client passes false because the refresh
     *   token travels in the request body, not a header.
     */
    private fun serverUrlInterceptor(
        authRepository: AuthRepository,
        addAuthHeader: Boolean
    ) = Interceptor { chain ->
        val original = chain.request()
        val originalHost = original.url.host

        // Address and token are taken together, now, and the request stays with
        // them: TokenAuthenticator and authErrorInterceptor read the tag.
        val startedFor = original.tag(Session::class.java)
        val session = when {
            startedFor == null -> original.tag(QuietAuth::class.java)?.session ?: authRepository.currentSession()
            !addAuthHeader -> startedFor
            // Part of a longer job: with its token as it is now, or not at all.
            else -> authRepository.currentSession()?.takeIf { it.isSameSignIn(startedFor) }
                ?: throw IOException("Signed out, or signed in as somebody else")
        }
        val serverUrl = session?.serverUrl ?: authRepository.getServerUrlSync()
        val serverHost = serverUrl?.toHttpUrlOrNull()?.host

        // External URLs are passed through unchanged without auth headers
        if (isExternalRequest(originalHost, serverHost)) {
            // External URL - pass through unchanged (no auth, no URL rewriting)
            chain.proceed(original)
        } else {
            // The server would only refuse it. The stored sign-in may be back in a moment.
            if (addAuthHeader && session == null && !worksSignedOut(original.url.encodedPath)) {
                throw IOException("Not signed in")
            }

            fun withAuth(builder: okhttp3.Request.Builder): okhttp3.Request.Builder {
                if (addAuthHeader) {
                    if (session != null) {
                        builder.header("Authorization", "Bearer ${session.token}")
                    }
                }
                return builder.tag(Session::class.java, session)
            }

            val request = if (serverUrl != null && serverUrl.isNotBlank()) {
                val newUrl = rewriteUrlForServer(original.url, serverUrl)

                if (newUrl != null) {
                    withAuth(original.newBuilder().url(newUrl)).build()
                } else {
                    // Fall back to original if URL parsing fails
                    withAuth(original.newBuilder()).build()
                }
            } else {
                // No server URL set, use original
                withAuth(original.newBuilder()).build()
            }

            // Nobody waits for a check in the background, and the phone gives it
            // little time. A refresh has a client, and so a wait, of its own.
            val isCheck = original.tag(QuietAuth::class.java) != null
            val patience = if (!isCheck) chain else chain
                .withConnectTimeout(CHECK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .withReadTimeout(CHECK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            patience.proceed(request)
        }
    }

    private fun worksSignedOut(path: String) = "/api/auth/" in path || path.endsWith("/api/health")

    /**
     * Signs the user out when our own server refused to renew the token
     * ([TokenAuthenticator] has cleared it then), or refused one that cannot be
     * renewed. Any other 401 is about the request, or not from the server.
     * Linked-server failures (502/503/404/409 with a REMOTE_* code) are about
     * another server and must never log out or clear tokens: see [AuthErrorPolicy].
     */
    internal fun authErrorInterceptor(authRepository: AuthRepository) = Interceptor { chain ->
        val response = chain.proceed(chain.request())
        if (response.code == 401 && chain.request().tag(QuietAuth::class.java) == null) {
            val body = response.peekBody(ERROR_BODY_PEEK_BYTES).string()
            val shouldLogout = AuthErrorPolicy.shouldLogout(
                statusCode = response.code,
                requestHost = chain.request().url.host,
                serverHost = authRepository.getServerUrlSync()?.toHttpUrlOrNull()?.host,
                errorCode = parseApiErrorCode(body),
                requestPath = chain.request().url.encodedPath
            )
            // Unless it was sent without a sign-in, or somebody else has signed in since.
            val sentWith = chain.request().tag(Session::class.java)
            val now = authRepository.currentSession()
            val isOver = sentWith != null && (
                now == null || now.isSameSignIn(sentWith) &&
                    authRepository.getRefreshTokenSync() == null && AuthErrorPolicy.isFromServer(body)
                )
            if (shouldLogout && isOver) authRepository.triggerAuthError()
        }
        response
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(
        @ApplicationContext context: Context,
        authRepository: AuthRepository,
        @Named("refreshApi") refreshApi: SapphoApi
    ): OkHttpClient {
        return OkHttpClient.Builder()
            // X-Device-Name / X-App-Version / User-Agent on every request, so
            // listening sessions name this device instead of "Unknown".
            .addInterceptor(ClientIdentity.interceptor(context))
            .addInterceptor(provideLoggingInterceptor())
            .addInterceptor(serverUrlInterceptor(authRepository, addAuthHeader = true))
            // Interceptor to detect auth errors (401 only — 403 is used for non-auth permission checks).
            // Runs ABOVE the Authenticator: on a successful refresh it sees the final 200
            // (not the intermediate 401) and does NOT log out; on refresh failure it sees the
            // final 401 and triggers logout.
            .addInterceptor(authErrorInterceptor(authRepository))
            .authenticator(TokenAuthenticator(authRepository, refreshApi))
            .connectTimeout(60, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.MINUTES)
            .writeTimeout(5, TimeUnit.MINUTES)
            .build()
    }

    /**
     * No-auth OkHttpClient used ONLY for the token-refresh call. It shares the
     * dynamic-server-URL rewrite (so the refresh hits the correct server) but
     * has NO Authenticator (prevents infinite loops) and NO 401-trigger, and it
     * does not attach the Authorization header (the refresh token is in the body).
     */
    @Provides
    @Singleton
    @Named("refreshClient")
    fun provideRefreshOkHttpClient(
        @ApplicationContext context: Context,
        authRepository: AuthRepository
    ): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor(ClientIdentity.interceptor(context))
            .addInterceptor(provideLoggingInterceptor())
            .addInterceptor(serverUrlInterceptor(authRepository, addAuthHeader = false))
            .connectTimeout(60, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    @Provides
    @Singleton
    @Named("refreshApi")
    fun provideRefreshApi(
        @Named("refreshClient") client: OkHttpClient,
        gson: Gson
    ): SapphoApi {
        return Retrofit.Builder()
            .baseUrl(PLACEHOLDER_BASE_URL)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
            .create(SapphoApi::class.java)
    }

    @Provides
    @Singleton
    fun provideRetrofit(
        okHttpClient: OkHttpClient,
        gson: Gson,
        @ApplicationContext context: Context
    ): Retrofit {
        // Base URL is only a Retrofit constructor requirement — the
        // serverUrlInterceptor rewrites every request to the stored server URL.
        return Retrofit.Builder()
            .baseUrl(PLACEHOLDER_BASE_URL)
            .callFactory(OneAccount.callFactory(okHttpClient))
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
    }

    @Provides
    @Singleton
    fun provideSapphoApi(retrofit: Retrofit): SapphoApi {
        return retrofit.create(SapphoApi::class.java)
    }
}
