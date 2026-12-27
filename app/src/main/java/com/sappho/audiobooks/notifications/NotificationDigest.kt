package com.sappho.audiobooks.notifications

import com.sappho.audiobooks.data.remote.NotificationItem

/** What one check of the bell means for the phone. No Android in here. */
data class NotificationDigest(
    val title: String,
    /** Newest first; one line per notification of the bell. */
    val lines: List<String>,
    /** The notifications of the bell this one stands for. */
    val ids: List<Int>,
    /** The notification itself when there is just one. */
    val single: NotificationItem?
) {
    companion object {
        /** How many notifications one check asks for. */
        const val LIMIT = 20
        private const val LINES = 5

        /** Null when there is nothing new and unread since [lastSeenId]. */
        fun of(items: List<NotificationItem>, lastSeenId: Int): NotificationDigest? {
            val new = items.filter { it.id > lastSeenId && it.isRead == 0 }.sortedByDescending { it.id }
            val single = new.singleOrNull()
            return when {
                new.isEmpty() -> null
                single != null -> NotificationDigest(single.title, listOf(single.message), listOf(single.id), single)
                else -> NotificationDigest(
                    title = "${new.size}${if (new.size >= LIMIT) "+" else ""} new notifications",
                    lines = new.take(LINES).map { it.message },
                    ids = new.map { it.id },
                    single = null
                )
            }
        }

        /**
         * True when nothing of [shownIds] is left to read. [items] are the
         * newest of the bell; one that is older than all of them is unknown.
         */
        fun isDone(shownIds: Collection<Int>, items: List<NotificationItem>, limit: Int): Boolean {
            val oldest = if (items.size < limit) 0 else items.minOf { it.id }
            return shownIds.none { id ->
                val item = items.find { it.id == id }
                if (item == null) id < oldest else item.isRead == 0
            }
        }
    }
}
