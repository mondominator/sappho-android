package com.sappho.audiobooks.data.repository

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.sappho.audiobooks.notifications.PhoneNotifications
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkConstructor
import io.mockk.unmockkStatic
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.AEADBadTagException
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What happens to the stored sign-in while the phone's key store does not answer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UnreadableSignInTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val secure = context.getSharedPreferences("secure_for_test", Context.MODE_PRIVATE)
    private val plain = context.getSharedPreferences("sappho_prefs", Context.MODE_PRIVATE)
    private var readable = false
    private var beforeChange = {}
    private var whenOpening = {}

    @Before
    fun setup() {
        mockkConstructor(MasterKey.Builder::class)
        every { anyConstructed<MasterKey.Builder>().setKeyScheme(any()).build() } returns mockk()
        mockkStatic(EncryptedSharedPreferences::class)
        every {
            EncryptedSharedPreferences.create(
                any<Context>(),
                any<String>(),
                any(),
                any<EncryptedSharedPreferences.PrefKeyEncryptionScheme>(),
                any<EncryptedSharedPreferences.PrefValueEncryptionScheme>()
            )
        } answers {
            if (!readable) throw java.security.KeyStoreException("busy")
            whenOpening()
            object : SharedPreferences by secure {
                override fun edit(): SharedPreferences.Editor {
                    beforeChange()
                    return secure.edit()
                }
            }
        }
        // As every version so far stored it
        plain.edit().clear().putString("server_url", FIRST).commit()
        secure.edit().clear().putString("auth_token", "token-1").putString("refresh_token", "refresh-1").commit()
    }

    @After
    fun tearDown() {
        unmockkStatic(EncryptedSharedPreferences::class)
        unmockkConstructor(MasterKey.Builder::class)
    }

    private fun assertNobody(auth: AuthRepository) {
        assertThat(auth.currentSession()).isNull()
        assertThat(auth.getRefreshTokenSync()).isNull()
        assertThat(auth.isAuthenticated.value).isFalse()
    }

    @Test
    fun `an update keeps the sign-in`() {
        readable = true
        val auth = AuthRepository(context)
        assertThat(auth.currentSession()?.token).isEqualTo("token-1")
        assertThat(auth.isAuthenticated.value).isTrue()
    }

    @Test
    fun `the same address keeps the sign-in`() {
        val auth = AuthRepository(context)
        auth.saveServerUrl("$FIRST/")
        readable = true
        assertThat(auth.currentSession()?.token).isEqualTo("token-1")
        assertThat(auth.getRefreshTokenSync()).isEqualTo("refresh-1")
    }

    @Test
    fun `a sign-in stays with its server`() {
        val auth = AuthRepository(context)
        auth.saveServerUrl(SECOND)
        readable = true
        assertNobody(auth)
        assertNobody(AuthRepository(context))
    }

    @Test
    fun `a sign-in stays with its server after a restart of the app`() {
        AuthRepository(context).saveServerUrl(SECOND)
        readable = true
        assertNobody(AuthRepository(context))
    }

    /** It can be read again while the person is still typing the other address. */
    @Test
    fun `a sign-in that is back stays with its server too`() {
        val auth = AuthRepository(context)
        readable = true
        auth.getTokenSync()
        auth.saveServerUrl(SECOND)
        assertNobody(auth)
    }

    @Test
    fun `signing out counts`() {
        val auth = AuthRepository(context)
        auth.clearToken()
        assertNobody(auth)
        readable = true
        assertNobody(auth)
        assertNobody(AuthRepository(context))
    }

    @Test
    fun `a new sign-in after signing out stays`() {
        val auth = AuthRepository(context)
        auth.clearToken()
        readable = true
        auth.saveTokens("token-2", "refresh-2")
        repeat(2) {
            val started = AuthRepository(context)
            assertThat(started.currentSession()?.token).isEqualTo("token-2")
            assertThat(started.getRefreshTokenSync()).isEqualTo("refresh-2")
        }
    }

    @Test
    fun `a new sign-in replaces all of the one before`() {
        val auth = AuthRepository(context)
        readable = true
        auth.saveTokens("token-2", null)
        assertThat(auth.getTokenSync()).isEqualTo("token-2")
        assertThat(auth.getRefreshTokenSync()).isNull()
    }

    /** Another thread reads while the store has been opened, but nothing in it was changed yet. */
    private fun readWhileOpening(open: (AuthRepository) -> Unit): List<String?> {
        val auth = AuthRepository(context)
        auth.clearToken()
        readable = true
        val seen = CopyOnWriteArrayList<String?>()
        val reader = thread(start = false) {
            seen += auth.getTokenSync()
            seen += auth.getRefreshTokenSync()
        }
        beforeChange = {
            beforeChange = {}
            reader.start()
            reader.join(1_000)
        }
        open(auth)
        reader.join()
        return seen
    }

    @Test
    fun `nobody sees an ended sign-in while the next one is saved`() {
        val seen = readWhileOpening { it.saveTokens("token-2", "refresh-2") }
        assertThat(seen).containsNoneOf("token-1", "refresh-1")
        assertThat(seen).hasSize(2)
    }

    @Test
    fun `nobody sees an ended sign-in while it is removed`() {
        assertThat(readWhileOpening { it.getTokenSync() }).containsExactly(null, null)
    }

    /** Reading opens the store, which tells the notifications, while they ask who is signed in. */
    @Test
    fun `the store and the notifications do not wait for each other`() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())
        val token = "x." + Base64.getUrlEncoder().encodeToString("{\"id\":1}".toByteArray()) + ".x"
        secure.edit().putString("auth_token", token).commit()
        val asks: Map<String, (PhoneNotifications) -> Unit> = mapOf(
            "appOpened" to { it.appOpened() },
            "turnOn" to { it.turnOn() },
            "bellSeen" to { it.bellSeen(emptyList(), 50) }
        )
        for ((name, ask) in asks) {
            readable = false
            val auth = AuthRepository(context)
            val phone = PhoneNotifications(context, mockk(), auth)
            var asking: Thread? = null
            whenOpening = {
                whenOpening = {}
                asking = thread(isDaemon = true) { ask(phone) }.also { other ->
                    val end = System.nanoTime() + 5_000_000_000
                    while (other.state != Thread.State.BLOCKED && System.nanoTime() < end) Thread.sleep(5)
                }
            }
            readable = true
            val reading = thread(isDaemon = true) { auth.getTokenSync() }

            reading.join(10_000)
            assertWithMessage("$name: reading").that(reading.isAlive).isFalse()
            asking!!.join(10_000)
            assertWithMessage(name).that(asking!!.isAlive).isFalse()
            assertThat(auth.getAccountKeySync()).isEqualTo("$FIRST#1")
        }
    }

    /** The key is gone for good. Real preferences: they stay in memory when only their file is deleted. */
    @Test
    fun `signing in works when the stored sign-in can never be read again`() {
        fun stored() = context.getSharedPreferences("secure_prefs", Context.MODE_PRIVATE)
        stored().edit().clear().putString("keyset", "lost key").putString("auth_token", "token-1").commit()
        every {
            EncryptedSharedPreferences.create(
                any<Context>(),
                any<String>(),
                any(),
                any<EncryptedSharedPreferences.PrefKeyEncryptionScheme>(),
                any<EncryptedSharedPreferences.PrefValueEncryptionScheme>()
            )
        } answers {
            if (stored().getString("keyset", null) == "lost key") throw AEADBadTagException()
            stored().edit().putString("keyset", "new key").commit()
            stored()
        }
        val auth = AuthRepository(context)
        assertNobody(auth)

        auth.saveTokens("token-2", "refresh-2")

        for (started in listOf(auth, AuthRepository(context))) {
            assertThat(started.currentSession()?.token).isEqualTo("token-2")
            assertThat(started.getRefreshTokenSync()).isEqualTo("refresh-2")
        }
    }

    @Test
    fun `renewing the token keeps the refresh token when there is no new one`() {
        readable = true
        val auth = AuthRepository(context)
        assertThat(auth.rotateTokens("refresh-1", "token-2", null)).isTrue()
        assertThat(auth.getTokenSync()).isEqualTo("token-2")
        assertThat(auth.getRefreshTokenSync()).isEqualTo("refresh-1")
    }

    private companion object {
        const val FIRST = "https://books.example"
        const val SECOND = "https://other.example"
    }
}
