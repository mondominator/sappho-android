package com.sappho.audiobooks.presentation.collections

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows

@RunWith(RobolectricTestRunner::class)
class RotatingCoverTest {
    private val rule = createComposeRule()

    // See AllBooksFilterRowTest: the release unit tests need the activity registered.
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

    /** A new card before this one, or a removed book, gives it another list. */
    @Test
    fun `a shorter list while the last cover is shown starts at its first cover`() {
        var bookIds by mutableStateOf(listOf(1, 2, 3))
        rule.mainClock.autoAdvance = false
        rule.setContent {
            RotatingCover(bookIds = bookIds, serverUrl = "http://localhost", collectionName = "Winter")
        }
        // The clock is stepped, because each cover starts the wait for the next one.
        repeat(9) { rule.mainClock.advanceTimeBy(1_000) } // the third cover

        rule.runOnUiThread { bookIds = listOf(4, 5) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_000)

        rule.onAllNodesWithContentDescription("Winter").assertCountEquals(1)
    }
}
