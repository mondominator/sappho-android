package com.sappho.audiobooks.notifications

import com.google.common.truth.Truth.assertThat
import com.sappho.audiobooks.data.remote.NotificationItem
import org.junit.Test

internal fun bell(id: Int, read: Boolean = false, type: String = "wishlist_added", metadata: String? = null) =
    NotificationItem(id, type, "Title $id", "Message $id", metadata, "2026-12-26 10:00:00", if (read) 1 else 0)

class NotificationDigestTest {

    @Test
    fun `one new notification is shown as it is`() {
        val digest = NotificationDigest.of(listOf(bell(8), bell(7), bell(6)), lastSeenId = 7)!!

        assertThat(digest.title).isEqualTo("Title 8")
        assertThat(digest.lines).containsExactly("Message 8")
        assertThat(digest.single?.id).isEqualTo(8)
    }

    @Test
    fun `several are one notification with the latest lines`() {
        val digest = NotificationDigest.of((1..9).map { bell(it) }, lastSeenId = 2)!!

        assertThat(digest.title).isEqualTo("7 new notifications")
        assertThat(digest.lines).containsExactly("Message 9", "Message 8", "Message 7", "Message 6", "Message 5").inOrder()
        assertThat(digest.ids).containsExactly(9, 8, 7, 6, 5, 4, 3).inOrder()
        assertThat(digest.single).isNull()
    }

    @Test
    fun `there may be more than one check asks for`() {
        val items = (1..NotificationDigest.LIMIT).map { bell(it) }
        assertThat(NotificationDigest.of(items, 0)!!.title).isEqualTo("20+ new notifications")
    }

    @Test
    fun `read and known ones are not news`() {
        assertThat(NotificationDigest.of(listOf(bell(9, read = true), bell(8)), lastSeenId = 8)).isNull()
        assertThat(NotificationDigest.of(emptyList(), lastSeenId = 8)).isNull()
        assertThat(NotificationDigest.of(listOf(bell(9, read = true), bell(8)), lastSeenId = 7)!!.ids).containsExactly(8)
    }

    @Test
    fun `done when nothing of it is left to read`() {
        val items = listOf(bell(9, read = true), bell(8), bell(5, read = true))

        assertThat(NotificationDigest.isDone(listOf(9), items, 20)).isTrue()
        assertThat(NotificationDigest.isDone(listOf(9, 8), items, 20)).isFalse()
        // Deleted, or hidden by now
        assertThat(NotificationDigest.isDone(listOf(7), items, 20)).isTrue()
        // Older than what was asked for: nobody knows
        assertThat(NotificationDigest.isDone(listOf(4), items, 3)).isFalse()
        assertThat(NotificationDigest.isDone(listOf(4), items, 4)).isTrue()
    }
}
