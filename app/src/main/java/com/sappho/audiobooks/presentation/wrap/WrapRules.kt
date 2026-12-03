package com.sappho.audiobooks.presentation.wrap

import com.sappho.audiobooks.domain.model.Wrap
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/** The story's cards, in the order they play. */
enum class WrapCard {
    INTRO,
    TOTAL_TIME,
    FINISHED,
    BOOK_OF_THE_YEAR,
    TOP_BOOKS,
    AUTHOR_GENRE,
    HABITS,
    SUMMARY
}

/** A streak shorter than this isn't worth a line on the habits card. */
private const val MIN_STREAK_DAYS = 2

/** The top-books list only adds anything over book of the year with two or more. */
private const val MIN_TOP_BOOKS_LIST = 2

/**
 * Cards to play for [wrap], skipping those whose data is missing.
 * An ineligible wrap plays nothing.
 */
fun wrapCards(wrap: Wrap): List<WrapCard> {
    if (!wrap.eligible) return emptyList()
    return buildList {
        add(WrapCard.INTRO)
        if (wrap.totalSeconds > 0) add(WrapCard.TOTAL_TIME)
        if (wrap.booksFinished > 0 || wrap.booksStarted > 0) add(WrapCard.FINISHED)
        if (wrap.books.isNotEmpty()) add(WrapCard.BOOK_OF_THE_YEAR)
        if (wrap.books.size >= MIN_TOP_BOOKS_LIST) add(WrapCard.TOP_BOOKS)
        if (!wrap.topAuthor?.name.isNullOrBlank() || !wrap.topGenre?.name.isNullOrBlank()) {
            add(WrapCard.AUTHOR_GENRE)
        }
        if (WrapFormat.listenerType(wrap.listenerType) != null ||
            wrap.biggestDay?.date != null ||
            wrap.longestStreakDays >= MIN_STREAK_DAYS
        ) {
            add(WrapCard.HABITS)
        }
        add(WrapCard.SUMMARY)
    }
}

/**
 * Home banner and Profile entry rule: an eligible wrap while the window is
 * open, or any time for admins (preview).
 */
fun wrapEntryVisible(wrap: Wrap?, isAdmin: Boolean): Boolean {
    if (wrap == null || !wrap.eligible) return false
    return wrap.window?.open == true || isAdmin
}

/** Copy for the story cards. Sentence case, no exclamation marks. */
object WrapFormat {
    private const val SECONDS_PER_HOUR = 3600L
    private const val SECONDS_PER_DAY = 86_400L

    private fun count(n: Long): String = NumberFormat.getIntegerInstance(Locale.US).format(n)

    private fun plural(n: Long, one: String, many: String) = "${count(n)} ${if (n == 1L) one else many}"

    /** Whole hours listened, e.g. "312 hours". */
    fun hours(seconds: Long): String = plural(seconds / SECONDS_PER_HOUR, "hour", "hours")

    /** "That's 13 days", or null under a full day. */
    fun days(seconds: Long): String? {
        val days = seconds / SECONDS_PER_DAY
        return if (days < 1) null else "That's ${plural(days, "day", "days")}"
    }

    /** Compact hours for secondary lines, e.g. "45 h". Never shows 0. */
    fun shortHours(seconds: Long): String {
        val hours = ((seconds + SECONDS_PER_HOUR / 2) / SECONDS_PER_HOUR).coerceAtLeast(1)
        return "${count(hours)} h"
    }

    fun books(n: Int): String = plural(n.toLong(), "book", "books")

    fun dayCount(n: Int): String = plural(n.toLong(), "day", "days")

    /** "2026-03-20" → "Mar 20"; null when missing or malformed. */
    fun monthDay(isoDate: String?): String? {
        if (isoDate == null) return null
        return try {
            LocalDate.parse(isoDate).format(DateTimeFormatter.ofPattern("MMM d", Locale.US))
        } catch (e: DateTimeParseException) {
            null
        }
    }

    /** 22 → "10 pm"; null when missing or out of range. */
    fun hourOfDay(hour: Int?): String? {
        if (hour == null || hour !in 0..23) return null
        val twelve = if (hour % 12 == 0) 12 else hour % 12
        return "$twelve ${if (hour < 12) "am" else "pm"}"
    }

    /** Lead-in and name for the listener type, or null for unknown types. */
    fun listenerType(type: String?): Pair<String, String>? = when (type) {
        "early_bird" -> "You're an" to "Early bird"
        "daytime" -> "You're a" to "Daytime listener"
        "evening" -> "You're an" to "Evening listener"
        "night_owl" -> "You're a" to "Night owl"
        else -> null
    }
}
