package com.sappho.audiobooks.notifications

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.common.truth.Truth.assertThat
import com.sappho.audiobooks.data.remote.NotificationItem
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.data.repository.AuthRepository
import com.sappho.audiobooks.data.repository.Session
import com.sappho.audiobooks.presentation.notifications.NotificationTarget
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PhoneNotificationsTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val api = mockk<SapphoApi>()
    private val auth = mockk<AuthRepository>(relaxed = true)
    private var account: String? = "https://books.example#1"
    private val accountListener = slot<() -> Unit>()
    private lateinit var phone: PhoneNotifications

    @Before
    fun setup() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())
        every { auth.getAccountKeySync() } answers { account }
        every { auth.currentSession() } answers { account?.let { Session("https://books.example", "token", it) } }
        every { auth.addAccountChangeListener(capture(accountListener)) } returns Unit
        phone = PhoneNotifications(context, api, auth)
    }

    private fun serverHas(vararg items: NotificationItem) {
        coEvery { api.checkNotifications(any(), any()) } returns Response.success(items.toList())
    }

    private fun signIn(to: String?) {
        account = to
        accountListener.captured()
    }

    private fun texts() = manager.activeNotifications
        .map { it.notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString() }

    private fun checksScheduled() = WorkManager.getInstance(context)
        .getWorkInfosForUniqueWork(PhoneNotifications.WORK_NAME).get()
        .any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }

    /** Turned on while the bell has [items]. */
    private suspend fun turnedOn(vararg items: NotificationItem) {
        serverHas(*items)
        phone.turnOn()
        phone.check()
    }

    @Test
    fun `off until it is turned on, and then nothing is asked`() = runTest {
        assertThat(phone.enabled.value).isFalse()
        phone.appOpened()
        assertThat(checksScheduled()).isFalse()

        phone.check()

        coVerify(exactly = 0) { api.checkNotifications(any(), any()) }
    }

    /** [next] signs in, or nobody, right after the account was read for [act]. */
    private fun changedMeanwhile(next: String?, act: () -> Unit) {
        val before = account
        var isFirst = true
        every { auth.getAccountKeySync() } answers {
            if (isFirst) {
                isFirst = false
                signIn(next)
                before
            } else {
                account
            }
        }
        act()
    }

    @Test
    fun `an account that changes meanwhile counts`() = runTest {
        turnedOn(bell(1))
        changedMeanwhile(null) { phone.appOpened() }
        assertThat(checksScheduled()).isFalse()

        account = "https://books.example#1"
        changedMeanwhile(null) { phone.turnOn() }
        assertThat(phone.enabled.value).isFalse()
        assertThat(checksScheduled()).isFalse()

        account = "https://books.example#1"
        changedMeanwhile("https://books.example#2") { phone.turnOn() }
        assertThat(phone.enabled.value).isTrue()
        signIn("https://books.example#2")
        assertThat(phone.enabled.value).isTrue()
    }

    @Test
    fun `starts from now, then shows each new one once`() = runTest {
        turnedOn(bell(3), bell(2), bell(1))
        assertThat(checksScheduled()).isTrue()
        assertThat(texts()).isEmpty()

        serverHas(bell(4), bell(3), bell(2), bell(1))
        phone.check()
        assertThat(texts()).containsExactly("Message 4")

        manager.cancelAll()
        phone.check()
        assertThat(texts()).isEmpty()
    }

    @Test
    fun `starts from now with an empty bell too`() = runTest {
        turnedOn()
        serverHas(bell(1))
        phone.check()
        assertThat(texts()).containsExactly("Message 1")
    }

    @Test
    fun `one that is still there stays when the next comes`() = runTest {
        turnedOn()
        serverHas(bell(1))
        phone.check()
        serverHas(bell(3), bell(2), bell(1))
        phone.check()

        assertThat(texts()).containsExactly("Message 1", "Message 3")
    }

    @Test
    fun `reading them clears them`() = runTest {
        turnedOn()
        serverHas(bell(1))
        phone.check()
        serverHas(bell(3), bell(2), bell(1))
        phone.check()

        phone.read(1)
        assertThat(texts()).containsExactly("Message 3")
        // One of two read, for example on the web
        phone.bellSeen(listOf(bell(3, read = true), bell(2), bell(1, read = true)), 50)
        assertThat(texts()).containsExactly("Message 3")
        serverHas(bell(3, read = true), bell(2, read = true), bell(1, read = true))
        phone.check()
        assertThat(texts()).isEmpty()
    }

    @Test
    fun `what the open bell showed is not shown again`() = runTest {
        turnedOn()
        phone.bellSeen(listOf(bell(2), bell(1)), 50)
        serverHas(bell(2), bell(1))
        phone.check()
        assertThat(texts()).isEmpty()
    }

    @Test
    fun `a server restored from a backup counts from where it is`() = runTest {
        turnedOn(bell(90), bell(89))
        serverHas(bell(40), bell(39))
        phone.check()
        assertThat(texts()).isEmpty()

        serverHas(bell(41), bell(40), bell(39))
        phone.check()
        assertThat(texts()).containsExactly("Message 41")
    }

    @Test
    fun `an answer from before the bell was opened brings nothing back`() = runTest {
        turnedOn(bell(1))
        coEvery { api.checkNotifications(any(), any()) } coAnswers {
            phone.bellSeen(listOf(bell(2), bell(1)), 50)
            Response.success(listOf(bell(1)))
        }
        phone.check()
        serverHas(bell(2), bell(1))
        phone.check()
        assertThat(texts()).isEmpty()
    }

    @Test
    fun `turning off stops and forgets`() = runTest {
        turnedOn()
        serverHas(bell(1))
        phone.check()

        phone.turnOff()

        assertThat(texts()).isEmpty()
        assertThat(checksScheduled()).isFalse()
        assertThat(phone.enabled.value).isFalse()
        // On again: from now
        turnedOn(bell(2), bell(1))
        assertThat(texts()).isEmpty()
    }

    @Test
    fun `another account gets nothing of it, and has it off`() = runTest {
        turnedOn()
        serverHas(bell(1))
        phone.check()

        signIn("https://books.example#2")

        assertThat(texts()).isEmpty()
        assertThat(checksScheduled()).isFalse()
        assertThat(phone.enabled.value).isFalse()
        phone.check()
        assertThat(texts()).isEmpty()
        // Nor does the first one find it on
        signIn("https://books.example#1")
        assertThat(phone.enabled.value).isFalse()
    }

    @Test
    fun `an expired sign-in only pauses it`() = runTest {
        turnedOn()
        serverHas(bell(1))
        phone.check()

        signIn(null)
        assertThat(texts()).isEmpty()
        assertThat(checksScheduled()).isFalse()

        signIn("https://books.example#1")
        assertThat(phone.enabled.value).isTrue()
        assertThat(checksScheduled()).isTrue()
    }

    @Test
    fun `signed out while the server was answering`() = runTest {
        turnedOn()
        for (next in listOf(null, "https://books.example#2")) {
            account = "https://books.example#1"
            coEvery { api.checkNotifications(any(), any()) } answers {
                account = next
                Response.success(listOf(bell(1)))
            }
            phone.check()
            assertThat(texts()).isEmpty()
        }
    }

    @Test
    fun `a refused sign-in stops the checks until the app is opened`() = runTest {
        turnedOn()
        coEvery { api.checkNotifications(any(), any()) } returns Response.error(401, "{}".toResponseBody())

        phone.check()

        assertThat(checksScheduled()).isFalse()
        assertThat(phone.enabled.value).isTrue()
        phone.appOpened()
        assertThat(checksScheduled()).isTrue()
    }

    @Test
    fun `switched while a sign-in was refused`() = runTest {
        turnedOn()
        coEvery { api.checkNotifications(any(), any()) } answers {
            signIn("https://books.example#2")
            phone.turnOn()
            Response.error(401, "{}".toResponseBody())
        }

        phone.check()

        assertThat(checksScheduled()).isTrue()
    }

    @Test
    fun `a server error changes nothing`() = runTest {
        turnedOn()
        coEvery { api.checkNotifications(any(), any()) } returns Response.error(503, "{}".toResponseBody())
        phone.check()
        serverHas(bell(1))
        phone.check()
        assertThat(texts()).containsExactly("Message 1")
    }

    @Test
    fun `asks nothing while the phone does not allow notifications`() = runTest {
        turnedOn()
        shadowOf(manager).setNotificationsEnabled(false)
        assertThat(phone.isAllowed()).isFalse()

        phone.check()

        coVerify(exactly = 1) { api.checkNotifications(any(), any()) }
    }

    @Test
    fun `a tap knows where to go`() = runTest {
        turnedOn()
        serverHas(bell(1, type = "new_audiobook", metadata = """{"audiobook_id":7}"""))
        phone.check()
        phone.opened(tapIntent())
        assertThat(phone.tap.value).isEqualTo(NotificationTap(1, NotificationTarget.Book(7)))

        // Several, or a kind without a place: the bell
        manager.cancelAll()
        serverHas(bell(3), bell(2))
        phone.check()
        phone.opened(tapIntent())
        assertThat(phone.tap.value).isEqualTo(NotificationTap(null, null))
    }

    @Test
    fun `other ways into the app are no taps`() = runTest {
        turnedOn()
        serverHas(bell(1))
        phone.check()

        phone.opened(Intent(Intent.ACTION_MAIN))
        phone.opened(tapIntent().addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))

        assertThat(phone.tap.value).isNull()
    }

    @Test
    fun `another app cannot pretend to be a tap`() = runTest {
        turnedOn()
        serverHas(bell(1, type = "new_audiobook", metadata = """{"audiobook_id":7}"""))
        phone.check()

        phone.opened(
            Intent(PhoneNotifications.ACTION_OPEN)
                .putExtra(PhoneNotifications.EXTRA_ID, 1)
                .putExtra(PhoneNotifications.EXTRA_TYPE, "new_audiobook")
                .putExtra(PhoneNotifications.EXTRA_METADATA, """{"audiobook_id":7}""")
        )

        assertThat(phone.tap.value).isNull()
    }

    private fun tapIntent() =
        shadowOf(manager.activeNotifications.single().notification.contentIntent).savedIntent
}
