package com.sappho.audiobooks.service

import com.google.common.truth.Truth.assertThat
import com.sappho.audiobooks.domain.model.Audiobook
import org.junit.Test

class PlayerStateTest {

    private val state = PlayerState()

    private fun book(id: Int, duration: Int?) = Audiobook(
        id = id, title = "Book $id", author = null, narrator = null, series = null, seriesPosition = null,
        duration = duration, genre = null, publishYear = null, isbn = null, asin = null, description = null,
        coverImage = null, progress = null
    )

    @Test
    fun `the length of the book before does not stay for a book without one`() {
        state.updateAudiobook(book(1, 600))
        state.updateDuration(605)

        state.updateAudiobook(book(2, null))

        assertThat(state.duration.value).isEqualTo(0)
        // 20 minutes in, a skip goes on instead of back to where the other book ended
        assertThat(AudioPlaybackService.clampSkipForwardPosition(1_230, state.duration.value)).isEqualTo(1_230)
    }

    @Test
    fun `a new book starts with its stored length`() {
        state.updateAudiobook(book(1, 600))
        state.updateAudiobook(book(2, 7_200))

        assertThat(state.duration.value).isEqualTo(7_200)
    }

    @Test
    fun `the length the player measured stays while the book is the same`() {
        state.updateAudiobook(book(1, null))
        state.updateDuration(605)

        state.updateAudiobook(book(1, null))

        assertThat(state.duration.value).isEqualTo(605)
    }
}
