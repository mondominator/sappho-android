package com.sappho.audiobooks.presentation.wrap

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.sappho.audiobooks.domain.model.Wrap
import com.sappho.audiobooks.presentation.theme.Spacing
import com.sappho.audiobooks.presentation.theme.WrapAuthorBackground
import com.sappho.audiobooks.presentation.theme.WrapAuthorSecondary
import com.sappho.audiobooks.presentation.theme.WrapAuthorText
import com.sappho.audiobooks.presentation.theme.WrapBookBackground
import com.sappho.audiobooks.presentation.theme.WrapBookSecondary
import com.sappho.audiobooks.presentation.theme.WrapBookText
import com.sappho.audiobooks.presentation.theme.WrapFinishedBackground
import com.sappho.audiobooks.presentation.theme.WrapFinishedSecondary
import com.sappho.audiobooks.presentation.theme.WrapFinishedText
import com.sappho.audiobooks.presentation.theme.WrapHabitsBackground
import com.sappho.audiobooks.presentation.theme.WrapHabitsSecondary
import com.sappho.audiobooks.presentation.theme.WrapHabitsText
import com.sappho.audiobooks.presentation.theme.WrapHeroTextStyle
import com.sappho.audiobooks.presentation.theme.WrapIntroBackground
import com.sappho.audiobooks.presentation.theme.WrapIntroSecondary
import com.sappho.audiobooks.presentation.theme.WrapIntroText
import com.sappho.audiobooks.presentation.theme.WrapTimeBackground
import com.sappho.audiobooks.presentation.theme.WrapTimeSecondary
import com.sappho.audiobooks.presentation.theme.WrapTimeText
import com.sappho.audiobooks.presentation.theme.WrapTopBooksBackground
import com.sappho.audiobooks.presentation.theme.WrapTopBooksSecondary
import com.sappho.audiobooks.presentation.theme.WrapTopBooksText

@Immutable
data class WrapCardColors(val background: Color, val text: Color, val secondary: Color)

internal val LocalWrapColors = staticCompositionLocalOf {
    WrapCardColors(WrapIntroBackground, WrapIntroText, WrapIntroSecondary)
}

private val IntroColors = WrapCardColors(WrapIntroBackground, WrapIntroText, WrapIntroSecondary)
private val BookFallbackColors = WrapCardColors(WrapBookBackground, WrapBookText, WrapBookSecondary)

/** Fixed palette per card; book of the year uses the cover's colours when it has them. */
fun wrapCardColors(card: WrapCard, cover: WrapCardColors?): WrapCardColors = when (card) {
    WrapCard.INTRO, WrapCard.SUMMARY -> IntroColors
    WrapCard.TOTAL_TIME -> WrapCardColors(WrapTimeBackground, WrapTimeText, WrapTimeSecondary)
    WrapCard.FINISHED -> WrapCardColors(WrapFinishedBackground, WrapFinishedText, WrapFinishedSecondary)
    WrapCard.BOOK_OF_THE_YEAR -> cover ?: BookFallbackColors
    WrapCard.TOP_BOOKS -> WrapCardColors(WrapTopBooksBackground, WrapTopBooksText, WrapTopBooksSecondary)
    WrapCard.AUTHOR_GENRE -> WrapCardColors(WrapAuthorBackground, WrapAuthorText, WrapAuthorSecondary)
    WrapCard.HABITS -> WrapCardColors(WrapHabitsBackground, WrapHabitsText, WrapHabitsSecondary)
}

private const val UNTITLED = "Untitled"
private val HERO_MIN_FONT = 20.sp
private val HERO_LINE_HEIGHT = 1.1.em
private const val BOOK_COVER_FRACTION = 0.72f
private val BOOK_COVER_MAX = 320.dp
private val LIST_COVER = 56.dp
private val SUMMARY_COVER = 88.dp
private val COVER_CORNER = 8.dp
private const val COVER_PLACEHOLDER_ALPHA = 0.12f
private const val LIST_RANK_WIDTH_DP = 28
private val BOTTOM_CLEARANCE = 96.dp // keeps content clear of the share button
private const val COVER_WIDTH_LIST = 120
private const val COVER_WIDTH_LARGE = 600

@Composable
fun WrapCardContent(
    card: WrapCard,
    wrap: Wrap,
    coverUrl: (bookId: Int, width: Int?) -> String?
) {
    when (card) {
        WrapCard.INTRO -> IntroCard(wrap)
        WrapCard.TOTAL_TIME -> TotalTimeCard(wrap)
        WrapCard.FINISHED -> FinishedCard(wrap)
        WrapCard.BOOK_OF_THE_YEAR -> BookOfTheYearCard(wrap, coverUrl)
        WrapCard.TOP_BOOKS -> TopBooksCard(wrap, coverUrl)
        WrapCard.AUTHOR_GENRE -> AuthorGenreCard(wrap)
        WrapCard.HABITS -> HabitsCard(wrap)
        WrapCard.SUMMARY -> SummaryCard(wrap, coverUrl)
    }
}

// --- building blocks ---

@Composable
private fun CardColumn(
    verticalArrangement: Arrangement.Vertical = Arrangement.Center,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = Spacing.L, vertical = Spacing.XXL),
        verticalArrangement = verticalArrangement,
        content = content
    )
}

@Composable
private fun Eyebrow(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, color = LocalWrapColors.current.secondary)
}

/** Big type that shrinks (down to [HERO_MIN_FONT]) before it would wrap mid-word or clip. */
@Composable
private fun Hero(text: String, style: TextStyle = WrapHeroTextStyle, maxLines: Int = 3) {
    BasicText(
        text,
        // Line height scales with the shrunk font so wrapped lines stay tight.
        style = style.copy(color = LocalWrapColors.current.text, lineHeight = HERO_LINE_HEIGHT),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = HERO_MIN_FONT, maxFontSize = style.fontSize)
    )
}

@Composable
private fun Secondary(
    text: String,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    maxLines: Int = 3
) {
    Text(
        text,
        style = style,
        color = LocalWrapColors.current.secondary,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun Cover(bookId: Int, title: String?, size: Dp?, width: Int, coverUrl: (Int, Int?) -> String?) {
    val shape = RoundedCornerShape(COVER_CORNER)
    val modifier = (if (size != null) Modifier.size(size) else Modifier.fillMaxWidth().aspectRatio(1f))
        .clip(shape)
        .background(LocalWrapColors.current.text.copy(alpha = COVER_PLACEHOLDER_ALPHA))
    AsyncImage(
        model = coverUrl(bookId, width),
        contentDescription = title ?: UNTITLED,
        contentScale = ContentScale.Crop,
        modifier = modifier
    )
}

@Composable
private fun LabeledValue(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Secondary(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
        Text(
            value,
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = LocalWrapColors.current.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// --- cards ---

@Composable
private fun IntroCard(wrap: Wrap) {
    CardColumn {
        Eyebrow("Sappho")
        Spacer(Modifier.height(Spacing.S))
        Hero("Your ${wrap.year},\nwrapped")
        WrapFormat.monthDay(wrap.since)?.let {
            Spacer(Modifier.height(Spacing.M))
            Secondary("Since $it", style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun TotalTimeCard(wrap: Wrap) {
    CardColumn {
        Eyebrow("You listened for")
        Spacer(Modifier.height(Spacing.S))
        Hero(WrapFormat.hours(wrap.totalSeconds))
        WrapFormat.days(wrap.totalSeconds)?.let {
            Spacer(Modifier.height(Spacing.M))
            Secondary(it, style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun FinishedCard(wrap: Wrap) {
    val finished = wrap.booksFinished > 0
    val details = buildList {
        if (finished && wrap.booksStarted > 0) add("and started ${wrap.booksStarted} more.")
        if (finished) {
            wrap.longestFinished?.let {
                add("Longest: ${it.title ?: UNTITLED}, ${WrapFormat.shortHours(it.durationSeconds)}")
            }
        }
    }
    CardColumn {
        Eyebrow(if (finished) "You finished" else "You started")
        Spacer(Modifier.height(Spacing.S))
        Hero(WrapFormat.books(if (finished) wrap.booksFinished else wrap.booksStarted))
        if (details.isNotEmpty()) {
            Spacer(Modifier.height(Spacing.M))
            Secondary(details.joinToString(" "), style = MaterialTheme.typography.titleLarge, maxLines = 4)
        }
    }
}

@Composable
private fun BookOfTheYearCard(wrap: Wrap, coverUrl: (Int, Int?) -> String?) {
    val book = wrap.books.firstOrNull() ?: return
    CardColumn {
        Eyebrow("Your book of the year")
        Spacer(Modifier.height(Spacing.L))
        Box(
            modifier = Modifier
                .fillMaxWidth(BOOK_COVER_FRACTION)
                .widthIn(max = BOOK_COVER_MAX)
        ) {
            Cover(book.id, book.title, size = null, width = COVER_WIDTH_LARGE, coverUrl = coverUrl)
        }
        Spacer(Modifier.height(Spacing.L))
        Hero(book.title ?: UNTITLED, style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold))
        Spacer(Modifier.height(Spacing.XS))
        Secondary(listOfNotNull(book.author?.takeIf { it.isNotBlank() }, WrapFormat.hours(book.seconds)).joinToString(" · "))
    }
}

@Composable
private fun TopBooksCard(wrap: Wrap, coverUrl: (Int, Int?) -> String?) {
    val colors = LocalWrapColors.current
    CardColumn {
        Eyebrow("Your top ${wrap.books.size}")
        Spacer(Modifier.height(Spacing.L))
        wrap.books.forEachIndexed { i, book ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = Spacing.XS)
            ) {
                Text(
                    "${i + 1}",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.secondary,
                    modifier = Modifier.width(LIST_RANK_WIDTH_DP.dp)
                )
                Cover(book.id, book.title, size = LIST_COVER, width = COVER_WIDTH_LIST, coverUrl = coverUrl)
                Spacer(Modifier.width(Spacing.S))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        book.title ?: UNTITLED,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Secondary(
                        listOfNotNull(book.author?.takeIf { it.isNotBlank() }, WrapFormat.shortHours(book.seconds))
                            .joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun AuthorGenreCard(wrap: Wrap) {
    val author = wrap.topAuthor?.takeIf { !it.name.isNullOrBlank() }
    val genre = wrap.topGenre?.takeIf { !it.name.isNullOrBlank() }
    CardColumn {
        if (author != null) {
            Eyebrow("Your top author")
            Spacer(Modifier.height(Spacing.S))
            Hero(author.name.orEmpty(), style = MaterialTheme.typography.displayMedium, maxLines = 2)
            Spacer(Modifier.height(Spacing.XS))
            Secondary("${WrapFormat.hours(author.seconds)} · ${WrapFormat.books(author.bookCount)}")
        }
        if (author != null && genre != null) Spacer(Modifier.height(Spacing.XXL))
        if (genre != null) {
            Eyebrow("Your top genre")
            Spacer(Modifier.height(Spacing.S))
            Hero(genre.name.orEmpty(), style = MaterialTheme.typography.displaySmall, maxLines = 2)
            Spacer(Modifier.height(Spacing.XS))
            Secondary(WrapFormat.hours(genre.seconds))
        }
    }
}

@Composable
private fun HabitsCard(wrap: Wrap) {
    val type = WrapFormat.listenerType(wrap.listenerType)
    CardColumn {
        if (type != null) {
            Eyebrow(type.first)
            Spacer(Modifier.height(Spacing.S))
            Hero(type.second)
            WrapFormat.hourOfDay(wrap.peakHour)?.let {
                Spacer(Modifier.height(Spacing.XS))
                Secondary("Most of your listening was around $it")
            }
            Spacer(Modifier.height(Spacing.XXL))
        }
        wrap.biggestDay?.let { day ->
            WrapFormat.monthDay(day.date)?.let { date ->
                LabeledValue("Biggest day", "$date · ${WrapFormat.hours(day.seconds)}")
                Spacer(Modifier.height(Spacing.L))
            }
        }
        if (wrap.longestStreakDays >= 2) {
            LabeledValue("Longest streak", WrapFormat.dayCount(wrap.longestStreakDays))
        }
    }
}

@Composable
private fun SummaryCard(wrap: Wrap, coverUrl: (Int, Int?) -> String?) {
    val top = wrap.books.firstOrNull()
    val stats = buildList {
        add("Listened" to WrapFormat.hours(wrap.totalSeconds))
        if (wrap.booksFinished > 0) add("Finished" to WrapFormat.books(wrap.booksFinished))
        wrap.topAuthor?.name?.takeIf { it.isNotBlank() }?.let { add("Top author" to it) }
        wrap.topGenre?.name?.takeIf { it.isNotBlank() }?.let { add("Top genre" to it) }
        WrapFormat.listenerType(wrap.listenerType)?.let { add("Listener" to it.second) }
        if (wrap.longestStreakDays >= 2) add("Longest streak" to WrapFormat.dayCount(wrap.longestStreakDays))
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = Spacing.L, end = Spacing.L, top = Spacing.XXL, bottom = BOTTOM_CLEARANCE),
        verticalArrangement = Arrangement.Center
    ) {
        Eyebrow("Sappho")
        Text(
            "Your ${wrap.year}",
            style = MaterialTheme.typography.displayMedium,
            color = LocalWrapColors.current.text
        )
        Spacer(Modifier.height(Spacing.L))
        if (top != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(top.id, top.title, size = SUMMARY_COVER, width = COVER_WIDTH_LIST * 2, coverUrl = coverUrl)
                Spacer(Modifier.width(Spacing.M))
                LabeledValue("Book of the year", top.title ?: UNTITLED, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(Spacing.L))
        }
        stats.chunked(2).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.XS)) {
                row.forEach { (label, value) ->
                    LabeledValue(label, value, modifier = Modifier.weight(1f).padding(end = Spacing.S))
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
