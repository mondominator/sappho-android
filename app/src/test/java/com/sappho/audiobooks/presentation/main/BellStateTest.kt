package com.sappho.audiobooks.presentation.main

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.sappho.audiobooks.data.remote.NotificationItem
import com.sappho.audiobooks.data.remote.SapphoApi
import com.sappho.audiobooks.presentation.notifications.NotificationPanel
import io.mockk.coEvery
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import retrofit2.Response

/** "No notifications yet" is only said when the server said so. */
@RunWith(RobolectricTestRunner::class)
class BellStateTest {

    val rule = createComposeRule()

    // The compose rule hosts content in a ComponentActivity that only the debug
    // manifest declares (ui-test-manifest is debugImplementation). Register it
    // with Robolectric first so testReleaseUnitTest can launch it too.
    @get:Rule
    val rules: RuleChain = RuleChain
        .outerRule(object : TestWatcher() {
            override fun starting(description: Description) {
                val app = ApplicationProvider.getApplicationContext<Application>()
                Shadows.shadowOf(app.packageManager).addActivityIfNotPresent(
                    ComponentName(app.packageName, ComponentActivity::class.java.name)
                )
            }
        })
        .around(rule)

    private val answer = CompletableDeferred<Response<List<NotificationItem>>>()
    private val api = mockk<SapphoApi>(relaxed = true) { coEvery { getNotifications(any()) } coAnswers { answer.await() } }

    private fun open() {
        val viewModel = MainViewModel(
            api, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
            mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true)
        )
        rule.setContent {
            val notifications by viewModel.notifications.collectAsState()
            val state by viewModel.bellState.collectAsState()
            NotificationPanel(notifications, state, onDismiss = {}, onMarkAllRead = {}, onNotificationClick = {})
        }
        viewModel.loadNotifications()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Loading notifications").assertIsDisplayed()
        rule.onNodeWithText("No notifications yet").assertDoesNotExist()
    }

    @Test
    fun `nothing there`() {
        open()
        answer.complete(Response.success(emptyList()))
        rule.onNodeWithText("No notifications yet").assertIsDisplayed()
    }

    @Test
    fun `no answer`() {
        open()
        answer.completeExceptionally(IOException())
        rule.onNodeWithText("Could not load notifications").assertIsDisplayed()
    }

    @Test
    fun `some there`() {
        open()
        val item = NotificationItem(1, "new_audiobook", "New", "Book 1", null, "2026-12-26 10:00:00", 0)
        answer.complete(Response.success(listOf(item)))
        rule.onNodeWithText("Book 1").assertIsDisplayed()
    }
}
