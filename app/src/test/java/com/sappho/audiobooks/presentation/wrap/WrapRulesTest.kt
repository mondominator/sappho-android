package com.sappho.audiobooks.presentation.wrap

import com.google.common.truth.Truth.assertThat
import com.google.gson.Gson
import com.sappho.audiobooks.domain.model.Wrap
import com.sappho.audiobooks.domain.model.WrapAuthor
import com.sappho.audiobooks.domain.model.WrapDay
import com.sappho.audiobooks.domain.model.WrapGenre
import com.sappho.audiobooks.domain.model.WrapTopBook
import com.sappho.audiobooks.domain.model.WrapWindow
import org.junit.Test

class WrapRulesTest {

    private fun fixture(name: String): Wrap {
        val json = javaClass.classLoader!!.getResource("wrap/$name.json")!!.readText()
        return Gson().fromJson(json, Wrap::class.java)
    }

    // --- decoding ---

    @Test
    fun `decodes the full contract`() {
        val wrap = fixture("full")

        assertThat(wrap.year).isEqualTo(2026)
        assertThat(wrap.window?.open).isTrue()
        assertThat(wrap.window?.opens).isEqualTo("2026-12-01")
        assertThat(wrap.window?.closes).isEqualTo("2027-01-07")
        assertThat(wrap.eligible).isTrue()
        assertThat(wrap.since).isEqualTo("2026-03-20")
        assertThat(wrap.totalSeconds).isEqualTo(1123200L)
        assertThat(wrap.booksFinished).isEqualTo(27)
        assertThat(wrap.booksStarted).isEqualTo(9)
        assertThat(wrap.longestFinished?.id).isEqualTo(12)
        assertThat(wrap.longestFinished?.durationSeconds).isEqualTo(162000L)
        assertThat(wrap.books).hasSize(5)
        assertThat(wrap.books.first()).isEqualTo(WrapTopBook(3, "Project Hail Mary", "Andy Weir", 75600))
        assertThat(wrap.topAuthor).isEqualTo(WrapAuthor("Brandon Sanderson", 208800, 6))
        assertThat(wrap.topGenre).isEqualTo(WrapGenre("Fantasy", 400000))
        assertThat(wrap.listenerType).isEqualTo("night_owl")
        assertThat(wrap.peakHour).isEqualTo(22)
        assertThat(wrap.biggestDay).isEqualTo(WrapDay("2026-08-09", 25200))
        assertThat(wrap.longestStreakDays).isEqualTo(23)
    }

    @Test
    fun `decodes all-null stats without crashing`() {
        val wrap = fixture("nulls")

        assertThat(wrap.eligible).isFalse()
        assertThat(wrap.since).isNull()
        assertThat(wrap.longestFinished).isNull()
        assertThat(wrap.books).isEmpty()
        assertThat(wrap.topAuthor).isNull()
        assertThat(wrap.topGenre).isNull()
        assertThat(wrap.listenerType).isNull()
        assertThat(wrap.peakHour).isNull()
        assertThat(wrap.biggestDay).isNull()
    }

    @Test
    fun `decodes a response with the stats keys missing`() {
        val wrap = fixture("bare")

        assertThat(wrap.eligible).isFalse()
        assertThat(wrap.books).isEmpty()
        assertThat(wrapCards(wrap)).isEmpty()
    }

    // --- card selection ---

    @Test
    fun `full wrap shows all eight cards in order`() {
        assertThat(wrapCards(fixture("full"))).containsExactly(
            WrapCard.INTRO,
            WrapCard.TOTAL_TIME,
            WrapCard.FINISHED,
            WrapCard.BOOK_OF_THE_YEAR,
            WrapCard.TOP_BOOKS,
            WrapCard.AUTHOR_GENRE,
            WrapCard.HABITS,
            WrapCard.SUMMARY
        ).inOrder()
    }

    @Test
    fun `ineligible wrap has no cards`() {
        assertThat(wrapCards(fixture("nulls"))).isEmpty()
    }

    @Test
    fun `sparse wrap skips cards whose data is missing`() {
        val wrap = eligibleWrap(totalSeconds = 7200)

        assertThat(wrapCards(wrap)).containsExactly(
            WrapCard.INTRO, WrapCard.TOTAL_TIME, WrapCard.SUMMARY
        ).inOrder()
    }

    @Test
    fun `finished card shows when only books were started`() {
        val wrap = eligibleWrap(booksStarted = 3)

        assertThat(wrapCards(wrap)).contains(WrapCard.FINISHED)
    }

    @Test
    fun `single top book shows book of the year but not the top five list`() {
        val wrap = eligibleWrap(topBooks = listOf(WrapTopBook(1, "Solo", "A", 9000)))

        val cards = wrapCards(wrap)
        assertThat(cards).contains(WrapCard.BOOK_OF_THE_YEAR)
        assertThat(cards).doesNotContain(WrapCard.TOP_BOOKS)
    }

    @Test
    fun `author card shows with only a genre and habits card with only a streak`() {
        val wrap = eligibleWrap(topGenre = WrapGenre("Mystery", 5000), longestStreakDays = 4)

        val cards = wrapCards(wrap)
        assertThat(cards).contains(WrapCard.AUTHOR_GENRE)
        assertThat(cards).contains(WrapCard.HABITS)
    }

    @Test
    fun `a one-day streak alone does not make a habits card`() {
        assertThat(wrapCards(eligibleWrap(longestStreakDays = 1))).doesNotContain(WrapCard.HABITS)
    }

    // --- entry visibility ---

    @Test
    fun `entry shows for an eligible wrap while the window is open`() {
        assertThat(wrapEntryVisible(eligibleWrap(open = true), isAdmin = false)).isTrue()
    }

    @Test
    fun `entry hides outside the window for members`() {
        assertThat(wrapEntryVisible(eligibleWrap(open = false), isAdmin = false)).isFalse()
    }

    @Test
    fun `admins see an eligible wrap outside the window`() {
        assertThat(wrapEntryVisible(eligibleWrap(open = false), isAdmin = true)).isTrue()
    }

    @Test
    fun `nobody sees an ineligible wrap`() {
        val wrap = fixture("nulls").copy(window = WrapWindow("2026-12-01", "2027-01-07", true))
        assertThat(wrapEntryVisible(wrap, isAdmin = true)).isFalse()
        assertThat(wrapEntryVisible(null, isAdmin = true)).isFalse()
    }

    // --- formatting ---

    @Test
    fun `hours and days`() {
        assertThat(WrapFormat.hours(1123200)).isEqualTo("312 hours")
        assertThat(WrapFormat.days(1123200)).isEqualTo("That's 13 days")
        assertThat(WrapFormat.hours(3600)).isEqualTo("1 hour")
        assertThat(WrapFormat.hours(5_400_000)).isEqualTo("1,500 hours")
        assertThat(WrapFormat.days(90000)).isEqualTo("That's 1 day")
        assertThat(WrapFormat.days(80000)).isNull()
    }

    @Test
    fun `short hours and dates`() {
        assertThat(WrapFormat.shortHours(162000)).isEqualTo("45 h")
        assertThat(WrapFormat.shortHours(1800)).isEqualTo("1 h")
        assertThat(WrapFormat.monthDay("2026-03-20")).isEqualTo("Mar 20")
        assertThat(WrapFormat.monthDay("not a date")).isNull()
        assertThat(WrapFormat.monthDay(null)).isNull()
    }

    @Test
    fun `books count and listener type`() {
        assertThat(WrapFormat.books(1)).isEqualTo("1 book")
        assertThat(WrapFormat.books(27)).isEqualTo("27 books")
        assertThat(WrapFormat.listenerType("night_owl")).isEqualTo("You're a" to "Night owl")
        assertThat(WrapFormat.listenerType("early_bird")).isEqualTo("You're an" to "Early bird")
        assertThat(WrapFormat.listenerType("daytime")).isEqualTo("You're a" to "Daytime listener")
        assertThat(WrapFormat.listenerType("evening")).isEqualTo("You're an" to "Evening listener")
        assertThat(WrapFormat.listenerType("something_new")).isNull()
        assertThat(WrapFormat.listenerType(null)).isNull()
    }

    @Test
    fun `peak hour reads as a clock time`() {
        assertThat(WrapFormat.hourOfDay(0)).isEqualTo("12 am")
        assertThat(WrapFormat.hourOfDay(9)).isEqualTo("9 am")
        assertThat(WrapFormat.hourOfDay(12)).isEqualTo("12 pm")
        assertThat(WrapFormat.hourOfDay(22)).isEqualTo("10 pm")
        assertThat(WrapFormat.hourOfDay(24)).isNull()
        assertThat(WrapFormat.hourOfDay(null)).isNull()
    }

    private fun eligibleWrap(
        open: Boolean = true,
        totalSeconds: Long = 7200,
        booksStarted: Int = 0,
        topBooks: List<WrapTopBook>? = emptyList(),
        topGenre: WrapGenre? = null,
        longestStreakDays: Int = 0
    ) = Wrap(
        year = 2026,
        window = WrapWindow("2026-12-01", "2027-01-07", open),
        eligible = true,
        totalSeconds = totalSeconds,
        booksStarted = booksStarted,
        topBooks = topBooks,
        topGenre = topGenre,
        longestStreakDays = longestStreakDays
    )
}
