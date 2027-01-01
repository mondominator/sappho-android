package com.sappho.audiobooks.presentation.player

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows

@RunWith(RobolectricTestRunner::class)
class PlaybackErrorDialogTest {

    private val rule = createComposeRule()

    // The debug-only ComponentActivity, so testReleaseUnitTest can launch it too.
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

    @Test
    fun `it can be tried again or put away`() {
        val taps = mutableListOf<String>()
        rule.setContent {
            PlaybackErrorDialog("Playback error: gone", onRetry = { taps += "retry" }, onDismiss = { taps += "ok" })
        }
        rule.onNodeWithText("Playback error: gone").assertExists()
        rule.onNodeWithText("Retry").performClick()
        rule.onNodeWithText("OK").performClick()
        assertThat(taps).containsExactly("retry", "ok").inOrder()
    }
}
