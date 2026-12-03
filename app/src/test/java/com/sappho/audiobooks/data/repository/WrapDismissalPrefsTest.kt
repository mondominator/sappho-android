package com.sappho.audiobooks.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WrapDismissalPrefsTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("user_preferences", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `dismissal is remembered per year`() {
        val prefs = UserPreferencesRepository(context)

        prefs.dismissWrap(2026)

        assertThat(prefs.isWrapDismissed(2026)).isTrue()
        assertThat(prefs.isWrapDismissed(2027)).isFalse()
    }

    @Test
    fun `dismissal survives a new repository instance under the documented key`() {
        UserPreferencesRepository(context).dismissWrap(2026)

        assertThat(UserPreferencesRepository(context).isWrapDismissed(2026)).isTrue()
        assertThat(
            context.getSharedPreferences("user_preferences", Context.MODE_PRIVATE)
                .getBoolean("wrapDismissed.2026", false)
        ).isTrue()
    }
}
