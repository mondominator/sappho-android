package com.sappho.audiobooks.presentation.player

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import com.sappho.audiobooks.presentation.theme.SapphoInfo
import com.sappho.audiobooks.presentation.theme.SapphoProgressTrack
import com.sappho.audiobooks.presentation.theme.SapphoSuccess

/** A drag on the seek bar. The player's time labels follow it too. */
@Stable
internal class SeekDragState {
    var isDragging by mutableStateOf(false)
    var position by mutableFloatStateOf(0f)
    var wasPlaying = false

    /** The dragged position while dragging, playback's otherwise. */
    fun shown(playbackPosition: Float): Float = if (isDragging) position else playbackPosition
}

/**
 * The player's seek bar. Playback's [position] doesn't move the thumb during a
 * drag; [onValueChangeFinished] gets where the drag ended and whether it was
 * playing when the drag began.
 */
@Composable
internal fun PlayerSeekBar(
    position: Float,
    duration: Long,
    isPlaying: Boolean,
    onValueChangeFinished: (position: Float, wasPlaying: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    drag: SeekDragState = remember { SeekDragState() },
    onValueChange: (Float) -> Unit = {}
) {
    // Animated gradient for progress fill
    val progressTransition = rememberInfiniteTransition(label = "progress")
    val progressGradientPhase by progressTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "progressGradient"
    )
    val thumbGlowAlpha by progressTransition.animateFloat(
        initialValue = 0.2f,
        targetValue = 0.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(3000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "thumbGlow"
    )

    // Material 3 1.5 keeps custom thumbs and tracks only on the
    // state-based Slider.
    val seekRange = 0f..duration.toFloat().coerceAtLeast(1f)
    val seekValue = if (duration > 0) drag.shown(position) else 0f
    val seekState = remember(seekRange) {
        SliderState(value = seekValue, trackRange = seekRange)
    }
    seekState.value = seekValue

    Slider(
        state = seekState,
        modifier = modifier,
        // No length yet: there is nowhere to drag to.
        enabled = duration > 0,
        onValueChange = onValueChange@{ newValue ->
            if (duration <= 0) return@onValueChange
            if (!drag.isDragging) {
                // Capture playing state when drag starts
                drag.wasPlaying = isPlaying
            }
            drag.isDragging = true
            drag.position = newValue
            onValueChange(newValue)
        },
        onValueChangeFinished = {
            if (drag.isDragging && duration > 0) onValueChangeFinished(drag.position, drag.wasPlaying)
            drag.isDragging = false
        },
        thumb = {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(if (isPlaying) SapphoSuccess else SapphoInfo)
                    .then(
                        if (isPlaying) {
                            Modifier.drawBehind {
                                drawCircle(
                                    color = SapphoSuccess.copy(alpha = thumbGlowAlpha),
                                    radius = size.maxDimension / 1.2f
                                )
                            }
                        } else Modifier
                    )
            )
        },
        track = { sliderState ->
            val fraction = if (sliderState.trackRange.endInclusive > sliderState.trackRange.start) {
                (sliderState.value - sliderState.trackRange.start) /
                (sliderState.trackRange.endInclusive - sliderState.trackRange.start)
            } else 0f
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(SapphoProgressTrack)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            if (isPlaying) {
                                Brush.horizontalGradient(
                                    colors = listOf(SapphoInfo, SapphoSuccess, SapphoInfo),
                                    startX = -200f + progressGradientPhase * 800f,
                                    endX = 200f + progressGradientPhase * 800f
                                )
                            } else {
                                Brush.horizontalGradient(
                                    colors = listOf(SapphoInfo, SapphoInfo)
                                )
                            }
                        )
                )
            }
        }
    )
}
