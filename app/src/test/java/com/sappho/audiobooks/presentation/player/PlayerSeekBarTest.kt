package com.sappho.audiobooks.presentation.player

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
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
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerSeekBarTest {

    val rule = createComposeRule()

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

    private var position by mutableFloatStateOf(0f)
    private var duration by mutableLongStateOf(1000L)
    private var isPlaying by mutableStateOf(true)

    private val changes = mutableListOf<Float>()
    private val finished = mutableListOf<Pair<Float, Boolean>>()

    private fun show() {
        rule.setContent {
            PlayerSeekBar(
                position = position,
                duration = duration,
                isPlaying = isPlaying,
                onValueChange = { changes += it },
                onValueChangeFinished = { to, wasPlaying -> finished += to to wasPlaying },
                modifier = Modifier.width(300.dp)
            )
        }
    }

    private fun bar(): SemanticsNodeInteraction =
        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))

    private fun progress(): ProgressBarRangeInfo {
        rule.waitForIdle()
        return bar().fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
    }

    private fun touch(block: TouchInjectionScope.() -> Unit) {
        bar().performTouchInput(block)
        rule.waitForIdle()
    }

    /** Moves the finger right in small steps, from [from] to [to] of the width. */
    private fun TouchInjectionScope.slide(from: Float, to: Float) {
        for (step in 1..10) {
            moveTo(percentOffset(from + (to - from) * step / 10, 0.5f))
        }
    }

    @Test
    fun `a drag to the middle reports rising values and finishes once`() {
        show()

        touch {
            down(percentOffset(0.05f, 0.5f))
            slide(0.05f, 0.5f)
            up()
        }

        assertThat(changes.size).isGreaterThan(1)
        assertThat(changes).isInStrictOrder()
        // The drag gives up the touch slop, so it lands a little short of the finger.
        assertThat(changes.last()).isWithin(80f).of(500f)
        assertThat(finished).containsExactly(changes.last() to true)
    }

    @Test
    fun `a tap on the middle seeks there once`() {
        show()

        touch { click() }

        assertThat(changes).isNotEmpty()
        assertThat(changes.last()).isWithin(40f).of(500f)
        assertThat(finished).containsExactly(changes.last() to true)
    }

    @Test
    fun `a new position from playback moves the bar`() {
        position = 100f
        show()
        assertThat(progress().current).isEqualTo(100f)

        position = 700f

        assertThat(progress().current).isEqualTo(700f)
    }

    @Test
    fun `the position is right once the length is known`() {
        duration = 0L
        position = 300f
        show()
        assertThat(progress().current).isEqualTo(0f)

        duration = 1000L

        assertThat(progress().current).isEqualTo(300f)
        assertThat(progress().range).isEqualTo(0f..1000f)

        touch { click() }
        assertThat(finished.single().first).isWithin(40f).of(500f)
    }

    @Test
    fun `a drag or tap does nothing while the length is unknown`() {
        duration = 0L
        position = 300f
        show()

        touch {
            down(percentOffset(0.05f, 0.5f))
            slide(0.05f, 0.5f)
            up()
        }
        touch { click() }

        assertThat(changes).isEmpty()
        assertThat(finished).isEmpty()
    }

    @Test
    fun `playback does not pull the thumb away during a drag`() {
        isPlaying = false
        show()
        touch {
            down(percentOffset(0.05f, 0.5f))
            slide(0.05f, 0.5f)
        }
        val dragged = changes.last()

        position = 900f
        isPlaying = true

        assertThat(progress().current).isEqualTo(dragged)
        assertThat(finished).isEmpty()

        touch { up() }

        // Where the finger let go, and paused as it was when the drag began.
        assertThat(finished).containsExactly(dragged to false)
        assertThat(progress().current).isEqualTo(900f)
    }
}
