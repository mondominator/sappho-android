package com.sappho.audiobooks.data.remote

import android.util.Log
import com.sappho.audiobooks.data.repository.AuthRepository
import com.sappho.audiobooks.data.repository.Session
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import com.sappho.audiobooks.util.AuthErrorPolicy
import okhttp3.Authenticator
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

/**
 * OkHttp [Authenticator] that transparently refreshes an expired access token
 * when a request comes back with a 401.
 *
 * OkHttp invokes [authenticate] below the application interceptors (inside the
 * RetryAndFollowUpInterceptor); whatever [Request] we return is retried. When
 * refresh succeeds the application-level 401-trigger interceptor never sees the
 * intermediate 401, so the user is NOT logged out. When we return null, the
 * final 401 propagates up and the 401-trigger interceptor drives logout.
 *
 * @param refreshApi a SEPARATE SapphoApi built on a no-auth client so the
 *   refresh call itself is never intercepted/re-authenticated (avoids loops).
 */
class TokenAuthenticator(
    private val authRepository: AuthRepository,
    private val refreshApi: SapphoApi
) : Authenticator {

    /** How many refreshes are over, and the last one if it failed: its refresh token and why. */
    private val refreshes = AtomicInteger()
    private var failure: Pair<String, IOException>? = null

    override fun authenticate(route: Route?, response: Response): Request? {
        val before = refreshes.get()
        return synchronized(this) { renew(response, before) }
    }

    private fun renew(response: Response, before: Int): Request? {
        // A 401 from login/MFA/refresh means wrong credentials: refreshing an
        // old session's token and retrying the login would be wrong.
        if (AuthErrorPolicy.isCredentialRequest(response.request.url.encodedPath)) {
            return null
        }

        // Bail out if we've already retried once — avoids infinite refresh loops.
        if (responseCount(response) >= 2) {
            Log.d(TAG, "Already retried once after refresh; giving up")
            return null
        }

        // The access token that was actually used on the failed request.
        val failedToken = response.request.header("Authorization")?.removePrefix("Bearer ")

        // A request ends here when somebody else is signed in by now. The refresh
        // token is read first: with the same person still signed in after that,
        // it is theirs.
        val sentWith = response.request.tag(Session::class.java) ?: return null
        val refreshToken = authRepository.getRefreshTokenSync()
        val current = authRepository.currentSession()
            ?.takeIf { it.isSameSignIn(sentWith) }
            ?.token
            ?: return null

        // Another thread may have refreshed while we were blocked on the lock.
        if (current != failedToken) {
            Log.d(TAG, "Token already refreshed by another request; retrying with current token")
            return response.request.newBuilder()
                .header("Authorization", "Bearer $current")
                .build()
        }

        if (refreshToken == null) {
            Log.d(TAG, "No refresh token available; cannot refresh")
            return null
        }

        // One that failed while this request was waiting for it was its refresh too.
        failure?.let { (token, cause) ->
            if (refreshes.get() != before && token == refreshToken) throw IOException("Token refresh failed", cause)
        }

        failure = null
        return try {
            val refreshResponse = refreshApi.refreshTokenCall(RefreshTokenRequest(refreshToken), sentWith).execute()
            val body = refreshResponse.body()
            val newToken = body?.token
            if (refreshResponse.isSuccessful && !newToken.isNullOrEmpty()) {
                if (!authRepository.rotateTokens(refreshToken, newToken, body.refreshToken)) {
                    throw IOException("Signed out during the token refresh")
                }
                Log.d(TAG, "Token refresh succeeded; rotating tokens and retrying request")
                response.request.newBuilder()
                    .header("Authorization", "Bearer $newToken")
                    .build()
            } else if (isRefusal(refreshResponse, sentWith)) {
                // Definitive rejection: the refresh token itself is invalid/revoked.
                // Clearing tokens (and letting the final 401 drive logout) is correct.
                Log.d(TAG, "Refresh token rejected (code=${refreshResponse.code()})")
                if (response.request.tag(QuietAuth::class.java) == null) {
                    authRepository.clearRefusedToken(refreshToken)
                }
                null
            } else {
                // Transient server failure (5xx, restart), or an answer that is not
                // the server's (proxy, sign-in page of a network). Do NOT destroy
                // valid credentials — fail this call as a network error so the final
                // 401 never reaches the logout-trigger interceptor, and a later
                // request can retry the refresh.
                Log.w(TAG, "Token refresh failed transiently (code=${refreshResponse.code()}); keeping tokens")
                throw IOException("Token refresh failed transiently (HTTP ${refreshResponse.code()})")
            }
        } catch (e: IOException) {
            // Network blip / timeout / server briefly down. Keep tokens and propagate
            // as a call failure — the request errors out, but credentials survive and
            // the next request retries the refresh. (Returning null here would surface
            // the original 401 and log the user out via the auth-error interceptor.)
            Log.w(TAG, "Token refresh network failure; keeping tokens for retry", e)
            failure = refreshToken to e
            throw e
        } catch (e: RuntimeException) {
            // Not JSON, or not what the server sends. OkHttp passes on only an
            // IOException as a failed call; anything else ends the app.
            Log.w(TAG, "Token refresh answer unreadable; keeping tokens for retry", e)
            throw IOException("Token refresh answer unreadable", e).also { failure = refreshToken to it }
        } finally {
            refreshes.incrementAndGet()
        }
    }

    /** The server's own no; sent on to another address, the answer is somebody else's. */
    private fun isRefusal(answer: retrofit2.Response<*>, sentWith: Session): Boolean {
        val url = answer.raw().request.url
        return url.host == sentWith.serverUrl.toHttpUrlOrNull()?.host &&
            url.encodedPath.endsWith("/api/auth/refresh") &&
            AuthErrorPolicy.isRefreshRefused(answer.code(), answer.errorBody()?.string())
    }

    private fun responseCount(response: Response): Int {
        var r: Response? = response.priorResponse
        var count = 1
        while (r != null) {
            count++
            r = r.priorResponse
        }
        return count
    }

    companion object {
        private const val TAG = "TokenAuthenticator"
    }
}
