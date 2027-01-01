package com.sappho.audiobooks.sync

import androidx.media3.common.C
import com.google.common.truth.Truth.assertThat
import com.sappho.audiobooks.domain.model.Progress
import com.sappho.audiobooks.download.PendingProgress
import org.junit.Test

class ProgressPolicyTest {

    @Test
    fun `end of part 1 of a multi-file book is not finished`() {
        // 10 h book, stream/download is part 1 (1 h): player ends at 3600 s
        assertThat(ProgressPolicy.shouldMarkFinished(endPositionSeconds = 3_600, bookDurationSeconds = 36_000)).isFalse()
    }

    @Test
    fun `ending within the threshold of the known duration is finished`() {
        assertThat(ProgressPolicy.shouldMarkFinished(35_990, 36_000)).isTrue()
        assertThat(ProgressPolicy.shouldMarkFinished(36_000 - ProgressPolicy.FINISHED_THRESHOLD_SECONDS.toLong(), 36_000)).isTrue()
    }

    @Test
    fun `just outside the threshold is not finished`() {
        assertThat(ProgressPolicy.shouldMarkFinished(36_000 - ProgressPolicy.FINISHED_THRESHOLD_SECONDS - 1L, 36_000)).isFalse()
    }

    @Test
    fun `unknown or zero duration never auto-finishes`() {
        assertThat(ProgressPolicy.shouldMarkFinished(3_600, null)).isFalse()
        assertThat(ProgressPolicy.shouldMarkFinished(3_600, 0)).isFalse()
    }

    @Test
    fun `position zero never finishes`() {
        assertThat(ProgressPolicy.shouldMarkFinished(0, 30)).isFalse()
    }

    @Test
    fun `near end uses a 30 second window and ignores unknown duration`() {
        assertThat(ProgressPolicy.isNearEnd(3_575, 3_600)).isTrue()
        assertThat(ProgressPolicy.isNearEnd(3_500, 3_600)).isFalse()
        assertThat(ProgressPolicy.isNearEnd(10, 0)).isFalse()
    }

    @Test
    fun `seek targets are clamped into the book`() {
        // A milliseconds value passed where seconds are expected must not run past the end
        assertThat(ProgressPolicy.clampSeekSeconds(3_600_000, 36_000)).isEqualTo(36_000)
        assertThat(ProgressPolicy.clampSeekSeconds(-5, 36_000)).isEqualTo(0)
        assertThat(ProgressPolicy.clampSeekSeconds(500, 0)).isEqualTo(500)
    }

    @Test
    fun `the player's length counts, then the stored one, then none`() {
        val unknown = C.TIME_UNSET
        assertThat(ProgressPolicy.bookLengthSeconds(7_200_000, 7_000)).isEqualTo(7_200)
        assertThat(ProgressPolicy.bookLengthSeconds(7_200_000, null)).isEqualTo(7_200)
        assertThat(ProgressPolicy.bookLengthSeconds(unknown, 7_000)).isEqualTo(7_000)
        assertThat(ProgressPolicy.bookLengthSeconds(unknown, null)).isEqualTo(0)
        assertThat(ProgressPolicy.bookLengthSeconds(0, 0)).isEqualTo(0)
    }

    @Test
    fun `a place on the bar leads nowhere while the length is unknown`() {
        assertThat(ProgressPolicy.seekTargetSeconds(0.5f, 0)).isNull()
        assertThat(ProgressPolicy.seekTargetSeconds(0.5f, 3_600)).isEqualTo(1_800)
        assertThat(ProgressPolicy.seekTargetSeconds(1.2f, 3_600)).isEqualTo(3_600)
        assertThat(ProgressPolicy.seekTargetSeconds(0f, 3_600)).isEqualTo(0)
    }

    // --- what is worth sending, and where a book is ---

    private fun waiting(position: Int, completed: Int = 0) =
        PendingProgress(audiobookId = 7, position = position, timestamp = 1, accountKey = "s#1", completed = completed)

    private fun server(position: Int, completed: Int = 0) = Progress(position = position, completed = completed)

    @Test
    fun `a player that did not move has nothing to send`() {
        val paused = SavedPlace(7, 3_600, playing = false)
        assertThat(ProgressPolicy.isNews(paused, paused)).isFalse()
        assertThat(ProgressPolicy.isNews(paused.copy(playing = true), paused)).isFalse()
    }

    @Test
    fun `a new place, another book and a pause are worth sending`() {
        val saved = SavedPlace(7, 3_600, playing = true)
        assertThat(ProgressPolicy.isNews(saved, null)).isTrue()
        assertThat(ProgressPolicy.isNews(saved.copy(position = 3_610), saved)).isTrue()
        assertThat(ProgressPolicy.isNews(saved.copy(position = 60), saved)).isTrue()
        assertThat(ProgressPolicy.isNews(saved.copy(audiobookId = 8), saved)).isTrue()
        assertThat(ProgressPolicy.isNews(saved.copy(playing = false), saved)).isTrue()
    }

    @Test
    fun `the further of the server's and the waiting place counts`() {
        assertThat(ProgressPolicy.latestPlace(server(3_600), waiting(10_800))?.position).isEqualTo(10_800)
        assertThat(ProgressPolicy.latestPlace(server(10_800), waiting(3_600))?.position).isEqualTo(10_800)
        assertThat(ProgressPolicy.latestPlace(server(3_600), null)?.position).isEqualTo(3_600)
        assertThat(ProgressPolicy.latestPlace(null, waiting(3_600))?.position).isEqualTo(3_600)
        assertThat(ProgressPolicy.latestPlace(null, null)).isNull()
    }

    @Test
    fun `a book finished here starts over whatever the server still says`() {
        val place = ProgressPolicy.latestPlace(server(3_500), waiting(0, completed = 1))!!
        assertThat(place.position to place.completed).isEqualTo(0 to 1)
    }

    private fun resume(server: Progress?, here: Int = 3_600, saved: Int? = 3_600, known: Int? = null, waiting: PendingProgress? = null) =
        ProgressPolicy.placeToResume(here, saved, known, server, waiting)

    @Test
    fun `going back offline is not undone by the place the server still has`() {
        assertThat(resume(server(3_600), here = 3_100, saved = 3_100, known = 3_600)).isEqualTo(3_100)
        assertThat(resume(server(3_600), here = 3_100, saved = 3_100, known = 3_600, waiting = waiting(3_100))).isEqualTo(3_100)
        // It did go on elsewhere
        assertThat(resume(server(5_000), here = 3_100, saved = 3_100, known = 3_600)).isEqualTo(5_000)
    }

    @Test
    fun `a player behind the server's place may overwrite it only when it knew that place`() {
        assertThat(ProgressPolicy.mayOverwrite(here = 500, known = 2_000, server = server(2_000))).isTrue()
        assertThat(ProgressPolicy.mayOverwrite(here = 2_100, known = 500, server = server(2_000))).isTrue()
        assertThat(ProgressPolicy.mayOverwrite(here = 600, known = 500, server = server(2_000))).isFalse()
        assertThat(ProgressPolicy.mayOverwrite(here = 600, known = null, server = server(2_000))).isFalse()
    }

    @Test
    fun `playing on goes to where the book went elsewhere, forward or back`() {
        assertThat(resume(server(10_800))).isEqualTo(10_800)
        assertThat(resume(server(600))).isEqualTo(600)
    }

    @Test
    fun `playing on stays put when nothing happened elsewhere`() {
        assertThat(resume(server(3_601))).isEqualTo(3_600)
        // Went back to the start here, which the server ignores
        assertThat(resume(server(3_600), here = 0)).isEqualTo(0)
        assertThat(resume(null)).isEqualTo(3_600)
        assertThat(resume(server(0))).isEqualTo(3_600)
        assertThat(resume(server(9_000, completed = 1))).isEqualTo(3_600)
    }

    @Test
    fun `playing on does not fall back to the server's place when a further one waits`() {
        assertThat(resume(server(3_600), here = 10_800, saved = 10_800, waiting = waiting(10_800))).isEqualTo(10_800)
    }
}
