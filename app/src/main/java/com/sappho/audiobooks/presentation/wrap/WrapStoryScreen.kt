package com.sappho.audiobooks.presentation.wrap

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.sappho.audiobooks.domain.model.Wrap
import com.sappho.audiobooks.presentation.theme.Spacing
import com.sappho.audiobooks.presentation.theme.rememberReduceMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How long each card stays up before auto-advancing. */
private const val CARD_DURATION_MS = 6_000f
private const val ENTRANCE_MS = 450
private val ENTRANCE_OFFSET = 24.dp
private val SWIPE_CLOSE_DISTANCE = 120.dp
private val PROGRESS_BAR_HEIGHT = 3.dp
private const val PROGRESS_TRACK_ALPHA = 0.3f
private const val DRAG_FADE = 0.5f
private const val TAG = "WrapStory"

/**
 * Full-screen year-end story. Tap right/left half = next/previous, hold =
 * pause, swipe down or X = close. Cards auto-advance every 6 s and the
 * summary card stays up so it can be shared.
 *
 * @param coverUrl cover URL for a book id at a thumbnail width, or null when
 *   there's no server to load from.
 */
@Composable
fun WrapStoryScreen(
    wrap: Wrap,
    coverUrl: (bookId: Int, width: Int?) -> String?,
    onClose: () -> Unit,
    onShare: (ImageBitmap) -> Unit
) {
    val cards = remember(wrap) { wrapCards(wrap) }
    if (cards.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    val context = LocalContext.current
    val reduceMotion = rememberReduceMotion()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val swipeClosePx = with(density) { SWIPE_CLOSE_DISTANCE.toPx() }

    var index by rememberSaveable { mutableIntStateOf(0) }
    var progress by remember { mutableFloatStateOf(0f) }
    var paused by remember { mutableStateOf(false) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val card = cards[index.coerceIn(0, cards.lastIndex)]
    val isLast = index >= cards.lastIndex

    fun goTo(target: Int) {
        when {
            target > cards.lastIndex -> onClose()
            else -> {
                index = target.coerceAtLeast(0)
                progress = 0f
            }
        }
    }

    // Book-of-the-year colours come from its cover; fall back to the fixed palette.
    val topBookId = wrap.books.firstOrNull()?.id
    val coverColors by produceState<WrapCardColors?>(null, topBookId) {
        value = topBookId?.let { id -> coverUrl(id, COVER_PALETTE_WIDTH) }
            ?.let { url -> loadCoverColors(context, url) }
    }

    // Auto-advance. Driven by the frame clock, not an animation, so it still
    // runs when animations are off (animator duration scale 0).
    LaunchedEffect(index, paused) {
        if (isLast) {
            progress = 1f
            return@LaunchedEffect
        }
        if (paused) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (progress < 1f) {
            val now = withFrameMillis { it }
            progress = (progress + (now - last) / CARD_DURATION_MS).coerceAtMost(1f)
            last = now
        }
        goTo(index + 1)
    }

    val colors = wrapCardColors(card, coverColors)
    val shareLayer = rememberGraphicsLayer()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .pointerInput(cards) {
                detectTapGestures(
                    onPress = {
                        paused = true
                        tryAwaitRelease()
                        paused = false
                    },
                    // A hold only pauses: without onLongPress the release would count as a tap.
                    onLongPress = { },
                    onTap = { offset ->
                        if (offset.x < size.width / 2f) goTo(index - 1) else goTo(index + 1)
                    }
                )
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = {
                        if (dragY > swipeClosePx) onClose() else dragY = 0f
                    },
                    onDragCancel = { dragY = 0f }
                ) { change, dragAmount ->
                    change.consume()
                    dragY = (dragY + dragAmount).coerceAtLeast(0f)
                }
            }
            .graphicsLayer {
                translationY = dragY
                alpha = 1f - (dragY / size.height).coerceIn(0f, 1f) * DRAG_FADE
            }
    ) {
        CompositionLocalProvider(LocalWrapColors provides colors) {
            // The card itself (recorded for sharing when it's the summary).
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (card == WrapCard.SUMMARY) {
                            Modifier.drawWithContent {
                                shareLayer.record { this@drawWithContent.drawContent() }
                                drawLayer(shareLayer)
                            }
                        } else {
                            Modifier
                        }
                    )
                    .background(colors.background)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                EntranceAnimated(key = index, reduceMotion = reduceMotion) {
                    WrapCardContent(card = card, wrap = wrap, coverUrl = coverUrl)
                }
            }

            // Chrome: progress bars, close, share. Not part of the shared image.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                StoryProgressBars(
                    count = cards.size,
                    current = index,
                    progress = progress,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.S, vertical = Spacing.XS)
                )
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = Spacing.M)
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = colors.text)
                }
                if (card == WrapCard.SUMMARY) {
                    Button(
                        onClick = { scope.launch { onShare(shareLayer.toImageBitmap()) } },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.text,
                            contentColor = colors.background
                        ),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = Spacing.XL)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null)
                        Spacer(Modifier.width(Spacing.XS))
                        Text("Share", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

/** Fades and lifts each card in. Skipped entirely when animations are off. */
@Composable
private fun EntranceAnimated(key: Int, reduceMotion: Boolean, content: @Composable () -> Unit) {
    val appear = remember(key) { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(key) {
        if (!reduceMotion) appear.animateTo(1f, tween(ENTRANCE_MS))
    }
    val offsetPx = with(LocalDensity.current) { ENTRANCE_OFFSET.toPx() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = appear.value
                translationY = (1f - appear.value) * offsetPx
            }
    ) {
        content()
    }
}

@Composable
private fun StoryProgressBars(count: Int, current: Int, progress: Float, modifier: Modifier) {
    val colors = LocalWrapColors.current
    Row(modifier = modifier) {
        repeat(count) { i ->
            val fill = when {
                i < current -> 1f
                i == current -> progress
                else -> 0f
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = Spacing.XXS / 2)
                    .height(PROGRESS_BAR_HEIGHT)
                    .clip(RoundedCornerShape(PROGRESS_BAR_HEIGHT))
                    .background(colors.text.copy(alpha = PROGRESS_TRACK_ALPHA))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(fill)
                        .background(colors.text)
                )
            }
        }
    }
}

/** Small cover is enough for the palette. */
private const val COVER_PALETTE_WIDTH = 300

/**
 * Card colours from the cover: dark muted swatch first, then dominant, darkened
 * until the text is legible. Null (fixed palette) when the cover can't load.
 */
private suspend fun loadCoverColors(context: Context, url: String): WrapCardColors? = try {
    val request = ImageRequest.Builder(context)
        .data(url)
        .allowHardware(false)
        .build()
    val result = context.imageLoader.execute(request) as? SuccessResult
    val bitmap = (result?.drawable as? BitmapDrawable)?.bitmap
    bitmap?.let {
        withContext(Dispatchers.Default) {
            val palette = Palette.from(it).generate()
            val swatch = palette.darkMutedSwatch ?: palette.dominantSwatch ?: palette.mutedSwatch
            swatch?.let { s -> WrapCoverColors.fromSwatch(s.rgb).toColors() }
        }
    }
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Log.w(TAG, "Cover colours unavailable", e)
    null
}

private fun WrapCardArgb.toColors() = WrapCardColors(Color(background), Color(text), Color(secondary))
