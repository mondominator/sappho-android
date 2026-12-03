package com.sappho.audiobooks.domain.model

/**
 * Year-end listening story from `GET /api/profile/wrap`.
 *
 * The server sends camelCase keys, so no @SerializedName is needed. Gson skips
 * Kotlin defaults when a key is missing (non-admins outside the window get no
 * stats keys at all), so every list is nullable and read through [books].
 */
data class Wrap(
    val year: Int = 0,
    val window: WrapWindow? = null,
    val eligible: Boolean = false,
    val since: String? = null,
    val totalSeconds: Long = 0,
    val booksFinished: Int = 0,
    val booksStarted: Int = 0,
    val longestFinished: WrapBook? = null,
    val topBooks: List<WrapTopBook>? = null,
    val topAuthor: WrapAuthor? = null,
    val topGenre: WrapGenre? = null,
    val listenerType: String? = null,
    val peakHour: Int? = null,
    val biggestDay: WrapDay? = null,
    val longestStreakDays: Int = 0
) {
    /** Top books, never null even when the key was missing. */
    val books: List<WrapTopBook> get() = topBooks.orEmpty()
}

data class WrapWindow(
    val opens: String? = null,
    val closes: String? = null,
    val open: Boolean = false
)

data class WrapBook(
    val id: Int,
    val title: String?,
    val author: String?,
    val durationSeconds: Long
)

data class WrapTopBook(
    val id: Int,
    val title: String?,
    val author: String?,
    val seconds: Long
)

data class WrapAuthor(
    val name: String?,
    val seconds: Long,
    val bookCount: Int
)

data class WrapGenre(
    val name: String?,
    val seconds: Long
)

data class WrapDay(
    val date: String?,
    val seconds: Long
)
