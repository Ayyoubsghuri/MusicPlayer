package com.aurora.player.ui.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aurora.player.data.Song
import com.aurora.player.ui.ArtColors
import com.aurora.player.ui.Artwork
import com.aurora.player.ui.player.PlayPauseButton
import com.aurora.player.ui.player.PressIcon
import com.aurora.player.ui.theme.Inter
import com.aurora.player.ui.theme.forText
import com.aurora.player.ui.withLightness
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Floating gradient card (reference: the orange "Call out my name" widget) with a second card peeking behind.
 * Tap or swipe up to open the player; swipe sideways to skip.
 */
@Composable
fun MiniPlayer(
    song: Song,
    colors: ArtColors,
    isPlaying: Boolean,
    durationMs: Long,
    position: () -> Long,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onOpen: () -> Unit,
    onVerticalDrag: (Float) -> Unit,
    onVerticalDragEnd: (Float) -> Unit,
    hideArt: Boolean,
    onArtBounds: (Rect) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val swipe = remember { Animatable(0f) }
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(durationMs) {
        while (true) withFrameMillis { progress = if (durationMs > 0) (position().toFloat() / durationMs).coerceIn(0f, 1f) else 0f }
    }
    val shape = RoundedCornerShape(28.dp)

    Box(modifier.fillMaxWidth()) {
        // card peeking behind
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { translationY = -9.dp.toPx(); scaleX = 0.93f }
                .clip(shape)
                .background(colors.vibrant.withLightness(0.30f))
        )
        Row(
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    translationX = swipe.value
                    alpha = 1f - (abs(swipe.value) / (size.width * 0.9f)).coerceIn(0f, 0.6f)
                    shadowElevation = 18f
                    this.shape = shape
                    clip = true
                }
                .background(
                    Brush.linearGradient(listOf(colors.vibrant.withLightness(0.60f), colors.vibrant.withLightness(0.47f)))
                )
                .border(1.dp, Color.White.copy(alpha = 0.18f), shape)
                .pointerInput(Unit) {
                    var axis = 0 // 0 undecided, 1 horizontal, 2 vertical
                    val tracker = VelocityTracker()
                    detectDragGestures(
                        onDragStart = { axis = 0; tracker.resetTracking() },
                        onDragEnd = {
                            val v = tracker.calculateVelocity()
                            if (axis == 1) scope.launch {
                                val w = size.width.toFloat()
                                when {
                                    swipe.value < -w * 0.28f || v.x < -1200f -> { swipe.animateTo(-w, tween(160)); onNext(); swipe.snapTo(w * 0.6f); swipe.animateTo(0f, spring(0.8f, 380f)) }
                                    swipe.value > w * 0.28f || v.x > 1200f -> { swipe.animateTo(w, tween(160)); onPrev(); swipe.snapTo(-w * 0.6f); swipe.animateTo(0f, spring(0.8f, 380f)) }
                                    else -> swipe.animateTo(0f, spring(0.6f, 500f))
                                }
                            } else if (axis == 2) onVerticalDragEnd(v.y)
                        },
                        onDragCancel = { scope.launch { swipe.animateTo(0f) } },
                    ) { change, drag ->
                        change.consume()
                        tracker.addPosition(change.uptimeMillis, change.position)
                        if (axis == 0) axis = if (abs(drag.x) > abs(drag.y)) 1 else 2
                        if (axis == 1) scope.launch { swipe.snapTo(swipe.value + drag.x) }
                        else onVerticalDrag(drag.y)
                    }
                }
                .clickable(remember { MutableInteractionSource() }, null, onClick = onOpen)
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(
                song,
                Modifier
                    .size(56.dp)
                    .graphicsLayer { alpha = if (hideArt) 0f else 1f }
                    .onGloballyPositioned { onArtBounds(it.boundsInRoot()) },
                RoundedCornerShape(14.dp),
            )
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                AnimatedContent(
                    targetState = song,
                    transitionSpec = {
                        (slideInHorizontally(spring(0.85f, 400f)) { it / 3 } + fadeIn(tween(220)))
                            .togetherWith(slideOutHorizontally(tween(180)) { -it / 3 } + fadeOut(tween(120)))
                    },
                    label = "miniTitle",
                ) { s ->
                    Column {
                        Text(s.title, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 16.sp).forText(s.title), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(s.artist, style = TextStyle(fontFamily = Inter, fontSize = 14.sp).forText(s.artist), color = Color.White.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.3f))) {
                    Box(Modifier.fillMaxWidth(progress).height(3.dp).background(Color.White))
                }
            }
            PlayPauseButton(isPlaying, onToggle, size = 46.dp)
            PressIcon(Icons.Rounded.SkipNext, onNext, size = 44.dp, iconSize = 28.dp, contentDescription = "Next")
        }
    }
}

