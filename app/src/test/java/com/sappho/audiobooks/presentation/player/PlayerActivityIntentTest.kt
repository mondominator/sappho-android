package com.sappho.audiobooks.presentation.player

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PlayerActivityIntentTest {

    private fun arrivesAs(position: Int?) = PlayerActivity.startPositionOf(
        PlayerActivity.playIntent(ApplicationProvider.getApplicationContext(), 7, position)
    )

    @Test
    fun `the start of the book is a place, no position is the saved progress`() {
        assertThat(arrivesAs(0)).isEqualTo(0)
        assertThat(arrivesAs(1_500)).isEqualTo(1_500)
        assertThat(arrivesAs(null)).isNull()
    }
}
