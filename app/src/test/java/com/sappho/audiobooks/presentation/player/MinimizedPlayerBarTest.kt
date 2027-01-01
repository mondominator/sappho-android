package com.sappho.audiobooks.presentation.player

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.sappho.audiobooks.domain.model.Audiobook
import com.sappho.audiobooks.service.PlaybackController
import com.sappho.audiobooks.service.PlayerState
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MinimizedPlayerBarTest {

    private val rule = createComposeRule()

    // See PlayerSeekBarTest: the release unit tests need the activity registered.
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

    private val playerState = PlayerState()
    private val controller = mockk<PlaybackController>(relaxed = true) {
        every { isCastConnected } returns MutableStateFlow(false)
        every { castIsPlaying } returns MutableStateFlow(false)
        every { castPosition } returns MutableStateFlow(0L)
    }

    private fun show(duration: Int?) {
        playerState.updateAudiobook(
            Audiobook(
                id = 1, title = "Tin Harbour", author = null, narrator = null, series = null, seriesPosition = null,
                duration = duration, genre = null, publishYear = null, isbn = null, asin = null,
                description = null, coverImage = null, progress = null
            )
        )
        playerState.updatePosition(300)
        rule.setContent {
            MinimizedPlayerBar(playerState, serverUrl = null, playbackController = controller, onExpand = {})
        }
    }

    /** Along the position bar, the top edge of the mini player. */
    private fun dragAlongTheBar() {
        rule.onRoot().performTouchInput {
            val y = 10 * density
            down(Offset(width * 0.1f, y))
            for (step in 1..10) moveTo(Offset(width * (0.1f + 0.05f * step), y))
            up()
        }
        rule.waitForIdle()
    }

    @Test
    fun `a drag does nothing while the length is unknown`() {
        show(duration = null)

        dragAlongTheBar()

        verify(exactly = 0) { controller.seekTo(any()) }
    }

    @Test
    fun `a drag seeks once the length is known`() {
        show(duration = 3_600)

        dragAlongTheBar()

        verify(exactly = 1) { controller.seekTo(more(300L)) }
    }
}
