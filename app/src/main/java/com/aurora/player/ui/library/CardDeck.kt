package com.aurora.player.ui.library

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aurora.player.data.Song
import com.aurora.player.ui.Artwork
import com.aurora.player.ui.player.EqualizerBars
import com.aurora.player.ui.rememberArtColors
import com.aurora.player.ui.theme.forText
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt

@Immutable
data class DeckItem(
    val key: String,
    val title: String,
    val subtitle: String,
    val year: Int,
    val lines: List<String>,
    val chips: List<String>,
    val cover: Song,
    val playing: Boolean,
)

class DeckState(initial: Float = 0f) {
    val focus = Animatable(initial)
    var count by mutableIntStateOf(0)
        internal set

    suspend fun animateTo(index: Int) {
        focus.animateTo(index.toFloat().coerceIn(0f, (count - 1).coerceAtLeast(0).toFloat()), spring(dampingRatio = 0.82f, stiffness = 180f))
    }
}

@Composable
fun rememberDeckState() = remember { DeckState() }

private val CARD_HEIGHT = 244.dp
private val PEEK_ABOVE = 94.dp
private val PEEK_BELOW = 72.dp
private const val DECAY_ABOVE = 0.80f
private const val DECAY_BELOW = 0.86f

/**
 * A wallet-style stack: the focused card is fully shown and lifted; cards above show their headers,
 * cards below peek out from underneath. Swiping rolls the stack and flings settle on a card.
 */
@Composable
fun CardDeck(
    items: List<DeckItem>,
    state: DeckState,
    onPlay: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: ((Int) -> Unit)? = null,
    topInset: Dp = 0.dp,
    bottomInset: Dp = 0.dp,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    state.count = items.size

    LaunchedEffect(items.size) {
        if (state.focus.value > items.size - 1) state.focus.snapTo((items.size - 1).coerceAtLeast(0).toFloat())
    }
    // A light tick each time a new card settles into focus.
    LaunchedEffect(Unit) {
        var last = state.focus.value.roundToInt()
        snapshotFlow { state.focus.value.roundToInt() }.collect {
            if (it != last) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); last = it }
        }
    }

    val step = remember { floatArrayOf(1f) }
    val window by remember(items.size) {
        derivedStateOf {
            val f = state.focus.value
            floor(f - 7).toInt().coerceAtLeast(0)..(f + 6).toInt().coerceAtMost(items.size - 1)
        }
    }
    val maxIndex = (items.size - 1).coerceAtLeast(0).toFloat()
    val drag = rememberDraggableState { delta ->
        scope.launch {
            val raw = state.focus.value - delta / step[0]
            // rubber band past the ends
            val v = when {
                raw < 0f -> state.focus.value - delta / step[0] * 0.3f
                raw > maxIndex -> state.focus.value - delta / step[0] * 0.3f
                else -> raw
            }
            state.focus.snapTo(v.coerceIn(-0.6f, maxIndex + 0.6f))
        }
    }

    Layout(
        modifier = modifier
            .fillMaxSize()
            .draggable(
                state = drag,
                orientation = Orientation.Vertical,
                onDragStopped = { velocity ->
                    scope.launch {
                        val v = -velocity / step[0]
                        val projected = exponentialDecay<Float>(frictionMultiplier = 1.4f)
                            .calculateTargetValue(state.focus.value, v)
                        val target = projected.roundToInt().toFloat().coerceIn(0f, maxIndex)
                        state.focus.animateTo(target, spring(dampingRatio = 0.8f, stiffness = 160f), initialVelocity = v)
                    }
                },
            ),
        content = {
            for (i in window) {
                key(items[i].key) {
                    DeckCard(
                        item = items[i],
                        distance = { i - state.focus.value },
                        onClick = {
                            if (abs(i - state.focus.value) < 0.5f) onPlay(i)
                            else scope.launch { state.animateTo(i) }
                        },
                        onLongClick = onLongPress?.let { f -> { haptics.performHapticFeedback(HapticFeedbackType.LongPress); f(i) } },
                    )
                }
            }
        },
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val cardH = CARD_HEIGHT.roundToPx()
        val peekA = PEEK_ABOVE.toPx()
        val peekB = PEEK_BELOW.toPx()
        step[0] = (peekA + peekB) / 2f
        val top = topInset.toPx()
        val bottom = bottomInset.toPx()
        val y0 = top + ((h - top - bottom) - cardH) * 0.46f
        val margin = 16.dp.roundToPx()
        val cardW = w - margin * 2
        val f = state.focus.value
        val lo = window.first

        val placeables = measurables.map { it.measure(Constraints.fixed(cardW, cardH)) }
        layout(w, h) {
            placeables.forEachIndexed { k, p ->
                val d = (lo + k) - f
                val y = if (d < 0) {
                    val a = abs(d)
                    y0 - peekA * (1 - DECAY_ABOVE.pow(a)) / (1 - DECAY_ABOVE)
                } else {
                    y0 + peekB * (1 - DECAY_BELOW.pow(d)) / (1 - DECAY_BELOW)
                }
                p.placeWithLayer(margin, y.roundToInt(), zIndex = -abs(d)) {
                    val s = 1f - 0.045f * abs(d).coerceAtMost(5f)
                    scaleX = s
                    scaleY = s
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, if (d < 0) 0f else 1f)
                    shadowElevation = if (abs(d) < 1.5f) 24f * (1.5f - abs(d)) else 0f
                    shape = RoundedCornerShape(30.dp)
                    clip = true
                }
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun DeckCard(item: DeckItem, distance: () -> Float, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    val colors by rememberArtColors(item.cover)
    val shape = RoundedCornerShape(30.dp)
    Box(
        Modifier
            .fillMaxSize()
            .clip(shape)
            .background(colors.card)
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.Transparent)), shape)
            .combinedClickable(remember { MutableInteractionSource() }, indication = null, onLongClick = onLongClick, onClick = onClick)
            .drawWithContent {
                drawContent()
                // cards further from focus sink slightly into the dark
                val dim = (abs(distance()) * 0.07f).coerceAtMost(0.28f)
                if (dim > 0f) drawRect(Color.Black.copy(alpha = dim))
            }
            .padding(20.dp)
    ) {
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f).padding(end = 14.dp)) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.headlineMedium.forText(item.title),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(item.subtitle, style = MaterialTheme.typography.bodyLarge.forText(item.subtitle), color = Color.White.copy(alpha = 0.88f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.year > 0) {
                    Text(item.year.toString(), style = MaterialTheme.typography.labelSmall.copy(fontSize = MaterialTheme.typography.bodyMedium.fontSize), color = Color.White.copy(alpha = 0.7f))
                }
                Spacer(Modifier.height(10.dp))
                item.lines.forEach {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Artwork(item.cover, Modifier.size(128.dp), RoundedCornerShape(18.dp))
        }
        Row(
            Modifier.align(Alignment.BottomStart),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            item.chips.forEach { Chip(it) }
            if (item.playing) {
                Box(
                    Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 7.dp)
                ) { EqualizerBars(true) }
            }
        }
    }
}

@Composable
private fun Chip(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = Color.White.copy(alpha = 0.85f),
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.14f))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}
