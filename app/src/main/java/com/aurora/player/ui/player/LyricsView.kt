package com.aurora.player.ui.player

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.aurora.player.lyrics.LyricLine
import com.aurora.player.lyrics.Lyrics
import com.aurora.player.ui.theme.forText
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

private const val DIM_ALPHA = 0.30f
private val INTERLUDE_HEIGHT = 52.dp

/**
 * Time-synced lyrics in the style of Apple Music:
 *  - the active line fills word by word with a soft gradient edge, each word lifting slightly as it's sung,
 *    long held words glow and swell
 *  - lines scroll with a spring whose start is staggered line by line, producing the rolling "wave"
 *  - lines further from the active one are dimmer and progressively blurred
 *  - instrumental breaks show three breathing dots
 *  - drag to browse freely (blur clears), tap a line to jump to it; auto-follow resumes after a pause
 */
@Composable
fun LyricsView(
    lyrics: Lyrics,
    position: () -> Long,
    onSeek: (Long) -> Unit,
    style: TextStyle,
    modifier: Modifier = Modifier,
    anchor: Float = 0.30f,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    fadeEdges: Boolean = true,
    showTranslation: Boolean = true,
    /** Indices of lines picked for sharing; null when not in selection mode. */
    selection: Set<Int>? = null,
    /** Long-press starts selection; in selection mode a tap toggles a line. */
    onSelect: (Int) -> Unit = {},
    /** Colour of sung / highlighted lyrics. */
    tint: Color = Color.White,
) {
    if (!lyrics.synced) {
        UnsyncedLyrics(lyrics, style, modifier, contentPadding)
        return
    }

    val time = remember { mutableLongStateOf(position()) }
    LaunchedEffect(Unit) {
        while (true) androidx.compose.runtime.withFrameMillis { time.longValue = position() }
    }
    val active by remember(lyrics) { derivedStateOf { lyrics.activeIndex(time.longValue) } }

    val lines = lyrics.lines
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val scrolls = remember(lyrics) { List(lines.size) { Animatable(0f) } }
    val heights = remember(lyrics) { IntArray(lines.size) }
    val userOffset = remember(lyrics) { Animatable(0f) }
    var userScrolling by remember(lyrics) { mutableStateOf(false) }
    var viewportHeight by remember { mutableIntStateOf(0) }
    var viewportWidth by remember { mutableIntStateOf(0) }
    var initialized by remember(lyrics) { mutableStateOf(false) }
    var resumeJob by remember { mutableStateOf<Job?>(null) }
    val interludePx = with(density) { INTERLUDE_HEIGHT.roundToPx() }
    val topPadPx = with(density) { contentPadding.calculateTopPadding().roundToPx() }

    // Where line [index] will sit once everything settles (interludes collapse unless active).
    fun targetTop(index: Int, activeIdx: Int): Float {
        var y = topPadPx.toFloat()
        for (j in 0 until index.coerceAtMost(lines.size)) {
            y += if (lines[j].isInterlude) (if (j == activeIdx) interludePx else 0) else heights[j]
        }
        return y
    }

    fun scheduleResume() {
        resumeJob?.cancel()
        resumeJob = scope.launch {
            delay(2600)
            userScrolling = false
            userOffset.animateTo(0f, spring(dampingRatio = 0.9f, stiffness = 120f))
        }
    }

    val selecting = selection != null
    LaunchedEffect(lyrics, active, userScrolling, selecting, viewportWidth, viewportHeight) {
        if (userScrolling || selecting || viewportHeight == 0) return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { } // make sure the latest heights are measured
        val focus = active.coerceAtLeast(0)
        val target = targetTop(focus, active) - viewportHeight * anchor
        if (!initialized) {
            scrolls.forEach { it.snapTo(target) }
            initialized = true
            return@LaunchedEffect
        }
        val first = (focus - 2).coerceAtLeast(0)
        scrolls.forEachIndexed { i, anim ->
            val screenY = targetTop(i, active) - anim.value + userOffset.value
            val visible = screenY > -viewportHeight * 0.6f && screenY < viewportHeight * 1.6f
            if (!visible) {
                launch { anim.snapTo(target) }
            } else {
                launch {
                    // Rolling wave: lines below the focus start a touch later than the ones above.
                    delay(((i - first).coerceIn(0, 10)) * 42L)
                    anim.animateTo(target, spring(dampingRatio = 0.82f, stiffness = 95f))
                }
            }
        }
    }

    val dragState = rememberDraggableState { delta ->
        scope.launch {
            val focusScroll = scrolls.getOrNull(active.coerceAtLeast(0))?.value ?: 0f
            val total = targetTop(lines.size, active)
            val maxDown = focusScroll + viewportHeight * anchor
            val maxUp = -(total - focusScroll - viewportHeight * 0.35f).coerceAtLeast(0f)
            userOffset.snapTo((userOffset.value + delta).coerceIn(minOf(maxUp, maxDown), maxOf(maxUp, maxDown)))
        }
    }

    Layout(
        modifier = modifier
            .clipToBounds()
            .onSizeChanged { viewportHeight = it.height; viewportWidth = it.width }
            .then(if (fadeEdges) Modifier.fadingEdges() else Modifier)
            .draggable(
                state = dragState,
                orientation = Orientation.Vertical,
                onDragStarted = {
                    resumeJob?.cancel()
                    userScrolling = true
                },
                onDragStopped = { velocity ->
                    scope.launch {
                        val focusScroll = scrolls.getOrNull(active.coerceAtLeast(0))?.value ?: 0f
                        val total = targetTop(lines.size, active)
                        val lower = -(total - focusScroll - viewportHeight * 0.35f).coerceAtLeast(0f)
                        val upper = (focusScroll + viewportHeight * anchor).coerceAtLeast(lower)
                        userOffset.updateBounds(lowerBound = lower, upperBound = upper)
                        userOffset.animateDecay(velocity, exponentialDecay(frictionMultiplier = 1.6f))
                        userOffset.updateBounds(null, null)
                    }
                    scheduleResume()
                },
            ),
        content = {
            lines.forEachIndexed { i, line ->
                key(i) {
                    LyricLineItem(
                        line = line,
                        index = i,
                        active = active,
                        time = time,
                        style = style,
                        userScrolling = userScrolling || selecting,
                        showTranslation = showTranslation,
                        selecting = selecting,
                        selected = selection?.contains(i) == true,
                        tint = tint,
                        onLongPress = { if (!line.isInterlude) onSelect(i) },
                        onClick = {
                            if (selecting) {
                                if (!line.isInterlude) onSelect(i)
                            } else {
                                onSeek(line.startMs)
                                resumeJob?.cancel()
                                userScrolling = false
                                scope.launch { userOffset.animateTo(0f, spring(stiffness = 120f, dampingRatio = 0.9f)) }
                            }
                        },
                    )
                }
            }
        },
    ) { measurables, constraints ->
        val startPad = contentPadding.calculateLeftPadding(layoutDirection).roundToPx()
        val endPad = contentPadding.calculateRightPadding(layoutDirection).roundToPx()
        val childWidth = (constraints.maxWidth - startPad - endPad).coerceAtLeast(0)
        val placeables = measurables.mapIndexed { i, m ->
            m.measure(Constraints(minWidth = childWidth, maxWidth = childWidth)).also { heights[i] = it.height }
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            var y = topPadPx
            val offset = userOffset.value
            placeables.forEachIndexed { i, p ->
                val screenY = y - scrolls[i].value + offset
                if (screenY + p.height > -200 && screenY < constraints.maxHeight + 200) {
                    p.place(startPad, screenY.toInt())
                }
                y += p.height
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LyricLineItem(
    line: LyricLine,
    index: Int,
    active: Int,
    time: LongState,
    style: TextStyle,
    userScrolling: Boolean,
    showTranslation: Boolean,
    selecting: Boolean,
    selected: Boolean,
    tint: Color,
    onLongPress: () -> Unit,
    onClick: () -> Unit,
) {
    val isActive = index == active && !selecting
    if (line.isInterlude) {
        InterludeDots(line, isActive, time)
        return
    }
    val distance = if (active < 0) index + 1 else abs(index - active)
    val alpha by animateFloatAsState(
        targetValue = when {
            selecting -> if (selected) 1f else 0.38f
            isActive -> 1f
            userScrolling -> 0.55f
            else -> DIM_ALPHA
        },
        animationSpec = tween(if (isActive) 220 else 520),
        label = "lineAlpha",
    )
    val scale by animateFloatAsState(
        targetValue = if (isActive) 1f else 0.965f,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessLow),
        label = "lineScale",
    )
    val blurTarget = if (userScrolling || isActive || Build.VERSION.SDK_INT < 31) 0.dp
    else (distance.coerceAtMost(5) * 1.15f).dp
    val blur by animateDpAsState(blurTarget, tween(500), label = "lineBlur")

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressBg by animateFloatAsState(if (selected) 0.16f else if (pressed) 0.10f else 0f, tween(160), label = "press")
    val rtl = remember(line.text) { !java.text.Bidi(line.text, java.text.Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).baseIsLeftToRight() }

    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .background(Color.White.copy(alpha = pressBg), RoundedCornerShape(16.dp))
            .combinedClickable(interactionSource = interaction, indication = null, onLongClick = onLongPress, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp)
            .graphicsLayer {
                this.alpha = alpha
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 0.5f)
            }
            .then(if (blur > 0.1.dp) Modifier.blur(blur, BlurredEdgeTreatment.Unbounded) else Modifier)
    ) {
        Column {
            SungText(line, isActive, time, remember(style, line.text) { style.forText(line.text) }, tint)
            if (showTranslation && line.translation != null) {
                Text(
                    line.translation,
                    style = style.forText(line.translation).copy(
                        fontSize = style.fontSize * 0.58f,
                        lineHeight = style.lineHeight * 0.62f,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        textDirection = TextDirection.Content,
                    ),
                    color = tint.copy(alpha = if (isActive) 0.72f else 1f),
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** One word's on-screen box (per visual line), taken from the full line's own layout. */
private class WordBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val rtl: Boolean,
    val startMs: Long,
    val endMs: Long,
)

private class LineCache {
    var layout: TextLayoutResult? = null
    var words: List<WordBox>? = null
    /** True when word positions couldn't be matched to the text; then the line is drawn plainly. */
    var fallback = false
}

/**
 * Draws one lyric line. When active, the whole line is drawn once per word, clipped to that word's box,
 * so shaping and bidi order (Arabic, Hebrew, mixed with Latin) are exactly those of the normal line.
 */
@Composable
private fun SungText(line: LyricLine, isActive: Boolean, time: LongState, style: TextStyle, lit: Color = Color.White) {
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val cache = remember(line, style) { LineCache() }
    val density = LocalDensity.current
    val liftPx = with(density) { 2.5.dp.toPx() }
    val featherPx = with(density) { 14.dp.toPx() }
    val textStyle = remember(style) { style.copy(textDirection = TextDirection.Content) }

    Spacer(
        Modifier
            .layout { measurable, constraints ->
                val w = constraints.maxWidth
                val prev = cache.layout
                val r = if (prev != null && prev.layoutInput.constraints.maxWidth == w) prev
                else measurer.measure(
                    AnnotatedString(line.text), textStyle,
                    constraints = Constraints(minWidth = w, maxWidth = w),
                ).also { cache.layout = it; cache.words = null }
                val p = measurable.measure(Constraints.fixed(w, r.size.height))
                layout(w, r.size.height) { p.place(0, 0) }
            }
            .drawBehind {
                val r = cache.layout ?: return@drawBehind
                if (!isActive || line.words.isEmpty()) {
                    drawText(r, color = lit)
                    return@drawBehind
                }
                val words = cache.words ?: wordBoxes(line, r, cache).also { cache.words = it }
                val t = time.longValue
                if (cache.fallback) {
                    // can't place words reliably: fill the whole line with its overall progress
                    val p = ((t - line.startMs).toFloat() / (line.endMs - line.startMs).coerceAtLeast(1)).coerceIn(0f, 1f)
                    drawText(r, color = lit.copy(alpha = DIM_ALPHA + (1 - DIM_ALPHA) * p))
                    return@drawBehind
                }
                val dim = lit.copy(alpha = DIM_ALPHA)
                for (w in words) {
                    val span = (w.endMs - w.startMs).coerceAtLeast(1)
                    val p = ((t - w.startMs).toFloat() / span).coerceIn(0f, 1f)
                    val eased = 1f - (1f - p) * (1f - p) * (1f - p)
                    val glow = if (span >= 1000 && p > 0f && p < 1f) sin(PI * p).toFloat() else 0f
                    val width = (w.right - w.left).coerceAtLeast(1f)
                    val shadow = if (glow > 0.02f) Shadow(lit.copy(alpha = 0.6f * glow), Offset.Zero, 22f * glow) else null
                    // Lift the word, then clip to exactly its own line box (moved with it),
                    // so no part of the lines above/below can show through.
                    translate(0f, -liftPx * eased) {
                        clipRect(w.left - 1f, w.top, w.right + 1f, w.bottom) {
                            when {
                                p >= 1f -> drawText(r, color = lit, shadow = shadow)
                                p <= 0f -> drawText(r, color = dim)
                                else -> {
                                    val fill = if (w.rtl) 1f - p else p
                                    val f = (featherPx / width).coerceAtMost(0.45f)
                                    val a = (fill - f).coerceIn(0f, 1f)
                                    val b = (fill + f).coerceIn(a, 1f)
                                    val brush = if (!w.rtl) Brush.horizontalGradient(
                                        0f to lit, a to lit, b to dim, 1f to dim, startX = w.left, endX = w.right,
                                    ) else Brush.horizontalGradient(
                                        0f to dim, a to dim, b to lit, 1f to lit, startX = w.left, endX = w.right,
                                    )
                                    drawText(r, brush = brush, shadow = shadow)
                                }
                            }
                        }
                    }
                }
            }
    )
}

private fun wordBoxes(line: LyricLine, r: TextLayoutResult, cache: LineCache): List<WordBox> {
    val text = line.text
    val covered = BooleanArray(text.length)
    var cursor = 0
    val out = ArrayList<WordBox>(line.words.size)
    for (w in line.words) {
        val token = w.text.trim()
        if (token.isEmpty()) continue
        val start = text.indexOf(token, cursor)
        if (start < 0) { cache.fallback = true; return emptyList() }
        val end = start + token.length
        cursor = end
        // split the word per visual line (in case it wraps)
        var i = start
        while (i < end) {
            val lineIdx = r.getLineForOffset(i)
            var l = Float.MAX_VALUE
            var rt = -Float.MAX_VALUE
            var j = i
            while (j < end && r.getLineForOffset(j) == lineIdx) {
                val box = r.getBoundingBox(j)
                if (box.width > 0f) { l = minOf(l, box.left); rt = maxOf(rt, box.right) }
                covered[j] = true
                j++
            }
            if (l < rt) {
                out += WordBox(
                    l, r.getLineTop(lineIdx), rt, r.getLineBottom(lineIdx),
                    r.getBidiRunDirection(i) == ResolvedTextDirection.Rtl, w.startMs, w.endMs,
                )
            }
            i = j
        }
    }
    // any visible character not belonging to a word would vanish -> draw the line plainly instead
    if (text.indices.any { !covered[it] && !text[it].isWhitespace() }) cache.fallback = true
    return out
}

@Composable
private fun InterludeDots(line: LyricLine, isActive: Boolean, time: LongState) {
    val h by animateDpAsState(
        if (isActive) INTERLUDE_HEIGHT else 0.dp,
        spring(dampingRatio = 0.8f, stiffness = 200f),
        label = "interlude",
    )
    Box(
        Modifier
            .fillMaxWidth()
            .height(h)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (h > 1.dp) {
            Canvas(Modifier.size(width = 64.dp, height = 24.dp)) {
                val t = time.longValue
                val dur = (line.endMs - line.startMs).coerceAtLeast(1)
                val p = ((t - line.startMs).toFloat() / dur).coerceIn(0f, 1f)
                val remaining = line.endMs - t
                val breathe = 1f + 0.10f * sin(2 * PI * t / 2400.0).toFloat()
                val exit = if (remaining < 600) (remaining / 600f).coerceIn(0f, 1f) else 1f
                // a little swell right before it pops away
                val swell = if (remaining in 600..1100) 1f + 0.18f * sin(PI * (1100 - remaining) / 500.0).toFloat() else 1f
                val s = breathe * swell * (exit * exit)
                val r = 5.5.dp.toPx()
                val gap = 19.dp.toPx()
                withTransform({ scale(s, s, Offset(gap + r, size.height / 2)) }) {
                    for (k in 0..2) {
                        val a = 0.28f + 0.72f * (p * 3f - k).coerceIn(0f, 1f)
                        drawCircle(Color.White.copy(alpha = a), r, Offset(r + k * gap, size.height / 2))
                    }
                }
            }
        }
    }
}

@Composable
private fun UnsyncedLyrics(lyrics: Lyrics, style: TextStyle, modifier: Modifier, contentPadding: PaddingValues) {
    Column(
        modifier
            .fadingEdges()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(horizontal = 10.dp)
    ) {
        Text(
            "Lyrics aren't time-synced for this song",
            style = style.copy(fontSize = style.fontSize * 0.45f, fontWeight = null),
            color = Color.White.copy(alpha = 0.45f),
            modifier = Modifier.padding(bottom = 18.dp),
        )
        lyrics.lines.forEach { line ->
            if (line.text.isEmpty()) Spacer(Modifier.height(18.dp))
            else Text(
                line.text,
                style = style.forText(line.text).copy(textDirection = TextDirection.Content),
                color = Color.White.copy(alpha = 0.86f),
                modifier = Modifier.padding(vertical = 6.dp),
            )
        }
    }
}

/** Soft fade at the top and bottom edges, like the lyrics panel in the reference. */
fun Modifier.fadingEdges(top: Dp = 48.dp, bottom: Dp = 96.dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val t = top.toPx().coerceAtMost(size.height / 3)
        val b = bottom.toPx().coerceAtMost(size.height / 3)
        drawRect(
            Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = 0f, endY = t),
            size = androidx.compose.ui.geometry.Size(size.width, t),
            blendMode = BlendMode.DstIn,
        )
        drawRect(
            Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = size.height - b, endY = size.height),
            topLeft = Offset(0f, size.height - b),
            size = androidx.compose.ui.geometry.Size(size.width, b),
            blendMode = BlendMode.DstIn,
        )
    }
