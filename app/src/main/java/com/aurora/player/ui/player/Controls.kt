package com.aurora.player.ui.player

import android.content.Context
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.Redo
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Replay30
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aurora.player.data.formatTime
import com.aurora.player.ui.theme.Inter
import kotlin.math.roundToInt

/** Song progress: thin bar that thickens while dragging; elapsed and remaining time underneath. */
@Composable
fun Scrubber(
    position: () -> Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    showTimes: Boolean = true,
    played: Color = Color.White.copy(alpha = 0.88f),
    track: Color = Color.White.copy(alpha = 0.22f),
    textColor: Color = Color.White,
    timesInline: Boolean = false,
) {
    var pos by remember { mutableLongStateOf(position()) }
    LaunchedEffect(Unit) { while (true) withFrameMillis { pos = position() } }
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val haptics = LocalHapticFeedback.current

    val fraction = if (dragging) dragFraction
    else if (durationMs > 0) (pos.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val trackH by animateDpAsState(if (dragging) 10.dp else 5.dp, spring(0.6f, 500f), label = "trackH")
    val textAlpha by animateFloatAsState(if (dragging) 1f else if (timesInline) 0.9f else 0.5f, tween(200), label = "timeA")
    val shownPos = if (dragging) (dragFraction * durationMs).toLong() else pos

    val elapsed = formatTime(shownPos)
    val remaining = "-" + formatTime(durationMs - shownPos)
    val bar: @Composable (Modifier) -> Unit = { barModifier ->
        BoxWithConstraints(
            Modifier
                .then(barModifier)
                .height(28.dp)
                .pointerInput(durationMs) {
                    detectHorizontalDragGestures(
                        onDragStart = { o ->
                            dragging = true
                            dragFraction = (o.x / size.width).coerceIn(0f, 1f)
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        },
                        onDragEnd = {
                            onSeek((dragFraction * durationMs).toLong())
                            pos = (dragFraction * durationMs).toLong()
                            dragging = false
                        },
                        onDragCancel = { dragging = false },
                    ) { change, _ ->
                        change.consume()
                        dragFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                    }
                }
                .pointerInput(durationMs) {
                    detectTapGestures { o ->
                        val f = (o.x / size.width).coerceIn(0f, 1f)
                        onSeek((f * durationMs).toLong())
                        pos = (f * durationMs).toLong()
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(trackH)
                    .clip(CircleShape)
                    .background(track)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(fraction)
                        .height(trackH)
                        .background(played)
                )
            }
        }
    }
    if (timesInline) {
        // Reference layout: 0:48 ━━━━━━━━━━ -3:28
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            Text(elapsed, style = timeStyle, color = textColor.copy(alpha = textAlpha), modifier = Modifier.width(44.dp))
            bar(Modifier.weight(1f).padding(horizontal = 6.dp))
            Text(remaining, style = timeStyle, color = textColor.copy(alpha = textAlpha), modifier = Modifier.width(48.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
    } else Column(modifier) {
        bar(Modifier.fillMaxWidth())
        if (showTimes) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(elapsed, style = timeStyle, color = textColor.copy(alpha = textAlpha))
                Text(remaining, style = timeStyle, color = textColor.copy(alpha = textAlpha))
            }
        }
    }
}

private val timeStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 15.sp)

/** Volume bar from the reference: no knob, tinted fill, swells while you drag. */
@Composable
fun BarSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    played: Color = Color.White,
    track: Color = Color.White.copy(alpha = 0.22f),
) {
    var pressed by remember { mutableStateOf(false) }
    val h by animateDpAsState(if (pressed) 12.dp else 7.dp, spring(1f, 500f), label = "barH")
    Box(
        modifier
            .height(36.dp)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { pressed = true; onValueChange((it.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)) },
                    onDragEnd = { pressed = false },
                    onDragCancel = { pressed = false },
                ) { change, _ ->
                    change.consume()
                    onValueChange((change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pressed = true
                    tryAwaitRelease()
                    pressed = false
                }) { onValueChange((it.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)) }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(h)
                .clip(CircleShape)
                .background(track)
        ) {
            Box(Modifier.fillMaxWidth(value.coerceIn(0f, 1f)).height(h).background(played))
        }
    }
}

@Composable
fun VolumeRow(
    modifier: Modifier = Modifier,
    played: Color = Color.White,
    track: Color = Color.White.copy(alpha = 0.22f),
    iconTint: Color = Color.White.copy(alpha = 0.55f),
) {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val max = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var volume by remember { mutableFloatStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()) }
    DisposableEffect(Unit) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()
            }
        }
        context.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, observer)
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Rounded.VolumeDown, null, tint = iconTint, modifier = Modifier.size(22.dp))
        BarSlider(
            value = volume,
            onValueChange = { v ->
                volume = v
                runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (v * max).roundToInt(), 0) }
            },
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            played = played,
            track = track,
        )
        Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = iconTint, modifier = Modifier.size(22.dp))
    }
}

/** Icon button that squishes and shows a soft circle while pressed (no ripple). */
@Composable
fun PressIcon(
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 26.dp,
    tint: Color = Color.White,
    contentDescription: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.82f else 1f, spring(0.45f, 700f), label = "press")
    val bg by animateFloatAsState(if (pressed) 0.14f else 0f, tween(140), label = "pressBg")
    val haptics = LocalHapticFeedback.current
    Box(
        modifier
            .size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .background(Color.White.copy(alpha = bg), CircleShape)
            .clickable(interaction, indication = null) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(iconSize))
    }
}

@Composable
fun TransportRow(
    isPlaying: Boolean,
    onPrev: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    big: Dp = 76.dp,
    trailing: (@Composable () -> Unit)? = null,
    /** seconds for the jump buttons; 0 hides them */
    skipSeconds: Int = 0,
    onSkip: (Int) -> Unit = {},
) {
    Box(modifier) {
        Row(
            Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(if (skipSeconds > 0) big * 0.14f else big * 0.32f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (skipSeconds > 0) PressIcon(skipBackIcon(skipSeconds), { onSkip(-skipSeconds) }, size = big * 0.62f, iconSize = big * 0.40f, tint = Color.White.copy(alpha = 0.85f), contentDescription = "Back $skipSeconds seconds")
            PressIcon(Icons.Rounded.FastRewind, onPrev, size = big * 0.8f, iconSize = big * 0.56f, tint = Color.White, contentDescription = "Previous")
            PlayPauseButton(isPlaying, onToggle, size = big)
            PressIcon(Icons.Rounded.FastForward, onNext, size = big * 0.8f, iconSize = big * 0.56f, tint = Color.White, contentDescription = "Next")
            if (skipSeconds > 0) PressIcon(skipFwdIcon(skipSeconds), { onSkip(skipSeconds) }, size = big * 0.62f, iconSize = big * 0.40f, tint = Color.White.copy(alpha = 0.85f), contentDescription = "Forward $skipSeconds seconds")
        }
        if (trailing != null && skipSeconds == 0) Box(Modifier.align(Alignment.CenterEnd)) { trailing() }
    }
}

private fun skipBackIcon(s: Int) = when (s) {
    5 -> Icons.Rounded.Replay5
    10 -> Icons.Rounded.Replay10
    30 -> Icons.Rounded.Replay30
    else -> Icons.Rounded.Replay
}

private fun skipFwdIcon(s: Int) = when (s) {
    5 -> Icons.Rounded.Forward5
    10 -> Icons.Rounded.Forward10
    30 -> Icons.Rounded.Forward30
    else -> Icons.Rounded.Redo
}

@Composable
fun PlayPauseButton(isPlaying: Boolean, onClick: () -> Unit, size: Dp = 76.dp, tint: Color = Color.White) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.84f else 1f, spring(0.45f, 700f), label = "pp")
    val bg by animateFloatAsState(if (pressed) 0.14f else 0f, tween(140), label = "ppBg")
    val haptics = LocalHapticFeedback.current
    Box(
        Modifier
            .size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .background(Color.White.copy(alpha = bg), CircleShape)
            .clickable(interaction, indication = null) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = isPlaying,
            transitionSpec = {
                (scaleIn(spring(0.55f, 600f), initialScale = 0.4f) + fadeIn(tween(120)))
                    .togetherWith(scaleOut(tween(140), targetScale = 0.4f) + fadeOut(tween(100)))
            },
            label = "playPause",
        ) { playing ->
            Icon(
                if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (playing) "Pause" else "Play",
                tint = tint,
                modifier = Modifier.size(size * 0.62f),
            )
        }
    }
}

@Composable
fun ExplicitBadge() {
    Box(
        Modifier
            .padding(start = 6.dp)
            .size(16.dp)
            .background(Color.White.copy(alpha = 0.85f), androidx.compose.foundation.shape.RoundedCornerShape(3.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text("E", fontSize = 10.sp, fontWeight = FontWeight.Black, color = Color.Black, fontFamily = FontFamily.SansSerif)
    }
}

