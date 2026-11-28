package com.aurora.player.ui.player

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.animation.animateContentSize
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import com.aurora.player.ui.withLightness
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.aurora.player.data.Song
import com.aurora.player.lyrics.LyricsResult
import com.aurora.player.playback.PlayerUiState
import com.aurora.player.ui.ArtColors
import com.aurora.player.ui.Artwork
import com.aurora.player.ui.theme.Inter
import com.aurora.player.ui.theme.forText
import com.aurora.player.ui.theme.Mono
import kotlin.math.roundToInt

enum class PlayerMode { Art, Lyrics, Queue }

class NowPlayingActions(
    val onCollapse: () -> Unit,
    val onToggle: () -> Unit,
    val onNext: () -> Unit,
    val onPrev: () -> Unit,
    val onSeek: (Long) -> Unit,
    val onShuffle: () -> Unit,
    val onRepeat: () -> Unit,
    val onJump: (Int) -> Unit,
    val onRetryLyrics: () -> Unit,
    val onImportLyrics: (android.net.Uri) -> Unit,
    val onMode: (PlayerMode) -> Unit,
    val onShareLines: (List<com.aurora.player.lyrics.LyricLine>) -> Unit = {},
    val onOptions: () -> Unit = {},
    val onSkip: (Int) -> Unit = {},
    val translating: Boolean = false,
)

val LyricsStylePortrait = TextStyle(
    fontFamily = Inter, fontWeight = FontWeight.ExtraBold, fontSize = 29.sp,
    lineHeight = 35.sp, letterSpacing = (-0.022).em,
)
val LyricsStyleLandscape = LyricsStylePortrait.copy(fontSize = 25.sp, lineHeight = 31.sp)

/** Blurred artwork that slowly flows like liquid (wave shader on Android 13+), with soft colour blobs on top. */
@Composable
fun AnimatedBackdrop(song: Song?, colors: ArtColors, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "backdrop")
    val drift by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Reverse), label = "drift")
    val spin by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(90_000, easing = LinearEasing)), label = "spin")
    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { time.floatValue = (it - start) / 1_000_000_000f }
    }
    val wave = remember { if (Build.VERSION.SDK_INT >= 33) WaveEffect() else null }
    val context = LocalContext.current
    Box(modifier.background(colors.deep)) {
        if (song != null && Build.VERSION.SDK_INT >= 31) {
            AsyncImage(
                model = remember(song.albumId) {
                    ImageRequest.Builder(context).data(song.artworkUri).size(256).crossfade(900).build()
                },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.45f; scaleY = 1.45f
                        alpha = 0.9f
                        if (wave != null && Build.VERSION.SDK_INT >= 33) {
                            renderEffect = wave.effect(time.floatValue, size.width, size.height, 70.dp.toPx())
                        } else {
                            rotationZ = spin
                            scaleX = 1.9f; scaleY = 1.9f
                            renderEffect = androidx.compose.ui.graphics.BlurEffect(80.dp.toPx(), 80.dp.toPx())
                        }
                    },
            )
        }
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val r = maxOf(w, h) * 0.75f
            val c1 = Offset(w * (0.15f + 0.5f * drift), h * (0.18f + 0.12f * drift))
            val c2 = Offset(w * (0.95f - 0.6f * drift), h * (0.62f + 0.18f * (1 - drift)))
            drawCircle(Brush.radialGradient(listOf(colors.vibrant.copy(alpha = 0.40f), Color.Transparent), c1, r), r, c1)
            drawCircle(Brush.radialGradient(listOf(colors.second.copy(alpha = 0.40f), Color.Transparent), c2, r), r, c2)
            drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.10f), Color.Black.copy(alpha = 0.22f), Color.Black.copy(alpha = 0.45f))))
        }
    }
}

@androidx.annotation.RequiresApi(33)
private class WaveEffect {
    private val shader = android.graphics.RuntimeShader(
        """
        uniform shader content;
        uniform float2 size;
        uniform float time;
        half4 main(float2 p) {
            float2 uv = p / size;
            float t = time;
            float2 d;
            d.x = sin(uv.y * 4.0 + t * 0.50) * 0.050 + sin(uv.y * 9.0 - t * 0.80 + uv.x * 3.0) * 0.020;
            d.y = cos(uv.x * 3.5 + t * 0.42) * 0.050 + sin(uv.x * 8.0 + t * 0.70 - uv.y * 2.5) * 0.020;
            return content.eval((uv + d) * size);
        }
        """.trimIndent()
    )

    fun effect(time: Float, w: Float, h: Float, blur: Float): androidx.compose.ui.graphics.RenderEffect {
        shader.setFloatUniform("size", w.coerceAtLeast(1f), h.coerceAtLeast(1f))
        shader.setFloatUniform("time", time)
        val warp = android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content")
        val soften = android.graphics.RenderEffect.createBlurEffect(blur, blur, android.graphics.Shader.TileMode.MIRROR)
        // warp first, then blur, so the motion reads as flowing colour
        return android.graphics.RenderEffect.createChainEffect(soften, warp).asComposeRenderEffect()
    }
}

@Composable
fun NowPlayingScreen(
    song: Song?,
    colors: ArtColors,
    state: PlayerUiState,
    queue: List<Song>,
    position: () -> Long,
    lyrics: LyricsResult,
    mode: PlayerMode,
    landscape: Boolean,
    actions: NowPlayingActions,
    hideArt: Boolean,
    onArtBounds: (Rect) -> Unit,
    dragHandle: Modifier,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    onToggleExpanded: () -> Unit = {},
) {
    androidx.compose.runtime.CompositionLocalProvider(LocalLyricTint provides colors.vibrant.withLightness(0.82f)) {
    Box(modifier.fillMaxSize()) {
        AnimatedBackdrop(song, colors, Modifier.fillMaxSize())
        if (landscape) LandscapePlayer(song, colors, state, position, lyrics, actions, hideArt, onArtBounds, dragHandle)
        else PortraitPlayer(song, colors, state, queue, position, lyrics, mode, actions, hideArt, onArtBounds, dragHandle, expanded, onToggleExpanded)
    }
    }
}

@Composable
private fun PortraitPlayer(
    song: Song?,
    colors: ArtColors,
    state: PlayerUiState,
    queue: List<Song>,
    position: () -> Long,
    lyrics: LyricsResult,
    mode: PlayerMode,
    actions: NowPlayingActions,
    hideArt: Boolean,
    onArtBounds: (Rect) -> Unit,
    dragHandle: Modifier,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
) {
    val compact = remember { Animatable(if (mode == PlayerMode.Art) 0f else 1f) }
    LaunchedEffect(mode) {
        compact.animateTo(if (mode == PlayerMode.Art) 0f else 1f, spring(dampingRatio = 0.86f, stiffness = 260f))
    }
    val t = compact.value.coerceIn(0f, 1f)
    val fullAnim by animateFloatAsState(if (expanded) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 220f), label = "full")
    val f = fullAnim.coerceIn(0f, 1f)
    val artScale by animateFloatAsState(
        if (state.isPlaying || mode != PlayerMode.Art) 1f else 0.86f,
        spring(dampingRatio = 0.62f, stiffness = 260f), label = "artScale",
    )
    // Tints taken from the artwork, like the reference card (peach text / orange tracks).
    val animatedArt by com.aurora.player.data.Settings.animatedArt.collectAsState()
    val skipSeconds by com.aurora.player.data.Settings.skipSeconds.collectAsState()
    val pale = colors.vibrant.withLightness(0.80f)
    val track = colors.vibrant.withLightness(0.46f)
    val iconTint = colors.vibrant.withLightness(0.56f)

    val density = LocalDensity.current
    var rootBounds by remember { mutableStateOf(Rect.Zero) }
    var cardBounds by remember { mutableStateOf(Rect.Zero) }

    Box(Modifier.fillMaxSize().onGloballyPositioned { rootBounds = it.boundsInRoot() }) {
        // Card surface: floats over the wavy backdrop, or grows to fill the whole screen.
        if (cardBounds != Rect.Zero && rootBounds != Rect.Zero) {
            val local = cardBounds.translate(-rootBounds.left, -rootBounds.top)
            val r = androidx.compose.ui.geometry.lerp(local, Rect(0f, 0f, rootBounds.width, rootBounds.height), f)
            val corner = lerp(38.dp, 0.dp, f)
            with(density) {
                Box(
                    Modifier
                        .offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
                        .size(r.width.coerceAtLeast(0f).toDp(), r.height.coerceAtLeast(0f).toDp())
                        .clip(RoundedCornerShape(corner))
                        .background(
                            Brush.verticalGradient(
                                0f to colors.deep.copy(alpha = 0.50f + 0.40f * f),
                                0.45f to colors.vibrant.withLightness(0.17f).copy(alpha = 0.80f + 0.15f * f),
                                1f to colors.vibrant.withLightness(0.30f).copy(alpha = 0.94f),
                            )
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.10f * (1 - f)), RoundedCornerShape(corner))
                )
            }
        }

        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Grab area: handle + header — dragging here pulls the player down.
            Column(dragHandle.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(38.dp, 5.dp).background(Color.White.copy(alpha = 0.35f), CircleShape))
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    PressIcon(Icons.Rounded.KeyboardArrowDown, actions.onCollapse, iconSize = 30.dp, contentDescription = "Close")
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("PLAYING FROM", style = TextStyle(fontFamily = Mono, fontSize = 10.sp, letterSpacing = 0.16.em), color = Color.White.copy(alpha = 0.55f))
                        Text(song?.album ?: "", style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    PressIcon(
                        if (expanded) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull,
                        onToggleExpanded, iconSize = 22.dp,
                        contentDescription = if (expanded) "Float card" else "Expand card",
                    )
                    PressIcon(Icons.Rounded.MoreHoriz, actions.onOptions, iconSize = 26.dp, contentDescription = "More")
                }
            }

            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = lerp(16.dp, 0.dp, f), vertical = lerp(8.dp, 0.dp, f))
                    .onGloballyPositioned { cardBounds = it.boundsInRoot() }
            ) {
                PlayerCardLayout(
                    t = t,
                    art = {
                        Artwork(
                            song,
                            kenBurns = animatedArt && state.isPlaying && mode == PlayerMode.Art,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = artScale; scaleY = artScale
                                    alpha = if (hideArt) 0f else 1f
                                    shadowElevation = 30f * (1 - t)
                                    shape = RoundedCornerShape(lerp(14.dp, 10.dp, t))
                                    clip = true
                                }
                                .onGloballyPositioned { onArtBounds(it.boundsInRoot()) },
                            shape = RoundedCornerShape(lerp(14.dp, 10.dp, t)),
                        )
                    },
                    title = { TitleBlock(song, t, pale) },
                    panel = {
                        AnimatedContent(
                            targetState = mode,
                            transitionSpec = {
                                (fadeIn(tween(350, 120)) + slideInVertically(tween(450)) { it / 10 })
                                    .togetherWith(fadeOut(tween(160)))
                            },
                            label = "panel",
                        ) { m ->
                            when (m) {
                                PlayerMode.Queue -> QueuePanel(queue, state, actions)
                                else -> LyricsPanel(lyrics, position, actions, LyricsStylePortrait, Modifier.fillMaxSize(), PaddingValues(start = 6.dp, end = 10.dp, top = 24.dp, bottom = 80.dp), song?.id)
                            }
                        }
                    },
                    controls = {
                        Column(Modifier.fillMaxWidth()) {
                            Scrubber(
                                position, state.durationMs, actions.onSeek, Modifier.fillMaxWidth(),
                                played = pale, track = track, textColor = pale, timesInline = true,
                            )
                            Spacer(Modifier.height(10.dp))
                            TransportRow(
                                state.isPlaying, actions.onPrev, actions.onToggle, actions.onNext, Modifier.fillMaxWidth(),
                                big = 68.dp,
                                skipSeconds = skipSeconds,
                                onSkip = actions.onSkip,
                                trailing = {
                                    PressIcon(
                                        Icons.Rounded.FormatQuote,
                                        { actions.onMode(if (mode == PlayerMode.Lyrics) PlayerMode.Art else PlayerMode.Lyrics) },
                                        size = 48.dp, iconSize = 30.dp, tint = if (mode == PlayerMode.Lyrics) Color.White else iconTint,
                                        contentDescription = "Lyrics",
                                    )
                                },
                            )
                            Spacer(Modifier.height(10.dp))
                            VolumeRow(Modifier.fillMaxWidth(), played = pale, track = track, iconTint = iconTint)
                        }
                    },
                )
            }

            // Bottom actions
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToggleIcon(Icons.Rounded.Shuffle, state.shuffle, actions.onShuffle, "Shuffle")
                ToggleIcon(Icons.Rounded.FormatQuote, mode == PlayerMode.Lyrics, {
                    actions.onMode(if (mode == PlayerMode.Lyrics) PlayerMode.Art else PlayerMode.Lyrics)
                }, "Lyrics")
                ToggleIcon(Icons.AutoMirrored.Rounded.QueueMusic, mode == PlayerMode.Queue, {
                    actions.onMode(if (mode == PlayerMode.Queue) PlayerMode.Art else PlayerMode.Queue)
                }, "Queue")
                ToggleIcon(
                    if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    state.repeatMode != Player.REPEAT_MODE_OFF, actions.onRepeat, "Repeat",
                )
            }
        }
    }
}

@Composable
private fun ToggleIcon(icon: ImageVector, on: Boolean, onClick: () -> Unit, desc: String) {
    val bg by animateFloatAsState(if (on) 1f else 0f, spring(0.7f, 500f), label = "toggle")
    Box(contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(40.dp)
                .graphicsLayer { scaleX = 0.6f + 0.4f * bg; scaleY = 0.6f + 0.4f * bg; alpha = bg }
                .background(Color.White, CircleShape)
        )
        PressIcon(icon, onClick, size = 44.dp, iconSize = 22.dp, tint = lerpColor(Color.White.copy(alpha = 0.7f), Color.Black, bg), contentDescription = desc)
    }
}

private fun lerpColor(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)

@Composable
private fun TitleBlock(song: Song?, t: Float, pale: Color) {
    Column {
        Text(
            "This phone",
            style = TextStyle(fontFamily = Inter, fontSize = 15.sp, fontWeight = FontWeight.Medium),
            color = pale.copy(alpha = 0.6f * (1 - t)),
            modifier = Modifier.height(lerp(20.dp, 0.dp, t)),
        )
        Text(
            song?.title ?: "Not playing",
            style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = (22 - 5 * t).sp, letterSpacing = (-0.01).em).forText(song?.title),
            color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            song?.artist ?: "",
            style = TextStyle(fontFamily = Inter, fontSize = (21 - 6 * t).sp).forText(song?.artist),
            color = pale, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Lays out the card's parts; [t] morphs between the big-artwork layout and the compact lyrics/queue layout. */
@Composable
private fun PlayerCardLayout(
    t: Float,
    art: @Composable () -> Unit,
    title: @Composable () -> Unit,
    panel: @Composable () -> Unit,
    controls: @Composable () -> Unit,
) {
    Layout(
        content = {
            Box(Modifier.layoutId("art")) { art() }
            Box(Modifier.layoutId("title")) { title() }
            Box(Modifier.layoutId("panel").graphicsLayer { alpha = ((t - 0.25f) / 0.75f).coerceIn(0f, 1f) }) { if (t > 0.01f) panel() }
            Box(Modifier.layoutId("controls")) { controls() }
        },
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val pad = 22.dp.roundToPx()
        val inner = w - 2 * pad
        val m = measurables.associateBy { it.layoutId }

        val controlsP = m.getValue("controls").measure(Constraints(maxWidth = inner, minWidth = inner))
        val controlsY = h - pad + 4.dp.roundToPx() - controlsP.height

        val small = 56.dp.roundToPx()
        val gap = 14.dp.roundToPx()
        val titleW = (inner - t * (small + gap)).roundToInt()
        val titleP = m.getValue("title").measure(Constraints(minWidth = titleW, maxWidth = titleW))

        val bigAvail = controlsY - pad - gap - titleP.height - 18.dp.roundToPx()
        val big = minOf(inner, bigAvail).coerceAtLeast(small)
        val artSize = (big + (small - big) * t).roundToInt()
        val artP = m.getValue("art").measure(Constraints.fixed(artSize, artSize))

        val artXBig = (w - big) / 2f
        val artX = (artXBig + (pad - artXBig) * t).roundToInt()
        val artY = pad

        val titleXBig = pad.toFloat()
        val titleYBig = (pad + big + 18.dp.roundToPx()).toFloat()
        val titleXSmall = (pad + small + gap).toFloat()
        val titleYSmall = pad + (small - titleP.height) / 2f
        val titleX = (titleXBig + (titleXSmall - titleXBig) * t).roundToInt()
        val titleY = (titleYBig + (titleYSmall - titleYBig) * t).roundToInt()

        val panelTop = pad + small + 4.dp.roundToPx()
        val panelH = (controlsY - panelTop).coerceAtLeast(0)
        val panelP = m.getValue("panel").measure(Constraints.fixed(w - pad, panelH))

        layout(w, h) {
            if (t > 0.01f) panelP.place(pad / 2 + (pad / 2), panelTop + ((1 - t) * 60.dp.toPx()).roundToInt())
            artP.place(artX, artY, zIndex = 1f)
            titleP.place(titleX, titleY)
            controlsP.place(pad, controlsY)
        }
    }
}

@Composable
fun LyricsPanel(
    lyrics: LyricsResult,
    position: () -> Long,
    actions: NowPlayingActions,
    style: TextStyle,
    modifier: Modifier,
    padding: PaddingValues,
    songId: Long? = null,
) {
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) actions.onImportLyrics(uri)
    }
    val showTranslation by com.aurora.player.data.Settings.showTranslation.collectAsState()
    var offset by remember(songId) { mutableLongStateOf(songId?.let { com.aurora.player.data.Settings.lyricOffset(it) } ?: 0L) }
    // look chosen in Settings → Lyrics
    val font by com.aurora.player.data.Settings.lyricFont.collectAsState()
    val sizeScale by com.aurora.player.data.Settings.lyricSize.collectAsState()
    val colorChoice by com.aurora.player.data.Settings.lyricColor.collectAsState()
    val styled = remember(style, font, sizeScale) { lyricStyle(style, font, sizeScale) }
    val tint = when (colorChoice) {
        com.aurora.player.data.Settings.LyricColor.White -> Color.White
        com.aurora.player.data.Settings.LyricColor.Cream -> Color(0xFFF6E7C9)
        com.aurora.player.data.Settings.LyricColor.Cover -> LocalLyricTint.current
    }
    // multi-line selection for sharing
    var selection by remember(songId) { mutableStateOf<Set<Int>?>(null) }
    androidx.activity.compose.BackHandler(enabled = selection != null) { selection = null }
    when (lyrics) {
        is LyricsResult.Found -> Box(modifier) {
            LyricsView(
                lyrics = lyrics.lyrics,
                // positive offset = lyrics appear later
                position = { position() - offset },
                onSeek = { actions.onSeek((it + offset).coerceAtLeast(0)) },
                style = styled,
                modifier = Modifier.fillMaxSize(),
                contentPadding = padding,
                showTranslation = showTranslation,
                selection = selection,
                onSelect = { i ->
                    val cur = selection ?: emptySet()
                    val next = if (i in cur) cur - i else if (cur.size < 8) cur + i else cur
                    selection = next.ifEmpty { null }
                },
                tint = tint,
            )
            androidx.compose.animation.AnimatedVisibility(
                visible = selection != null,
                enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically { it },
                exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.slideOutVertically { it },
                modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
            ) {
                val n = selection?.size ?: 0
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(Color(0xFF1C1A1D).copy(alpha = 0.95f))
                        .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                        .padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PressIcon(Icons.Rounded.Close, { selection = null }, size = 40.dp, iconSize = 20.dp, contentDescription = "Cancel")
                    Text(
                        if (n == 1) "1 line · tap more" else "$n lines",
                        style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
                        color = Color.White, modifier = Modifier.padding(horizontal = 8.dp),
                    )
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable {
                                val picked = selection.orEmpty().sorted().mapNotNull { lyrics.lyrics.lines.getOrNull(it) }
                                selection = null
                                if (picked.isNotEmpty()) actions.onShareLines(picked)
                            }
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Text("Share", style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 15.sp), color = Color.Black)
                    }
                }
            }
            if (actions.translating) {
                Row(
                    Modifier.align(Alignment.TopStart).padding(8.dp).clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Translate, null, tint = Color.White, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Translating…", style = TextStyle(fontFamily = Inter, fontSize = 12.sp), color = Color.White)
                }
            }
            if (lyrics.lyrics.synced && songId != null) {
                LyricTiming(
                    offset = offset,
                    onChange = { offset = it; com.aurora.player.data.Settings.setLyricOffset(songId, it) },
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 4.dp),
                )
            }
        }
        LyricsResult.Loading -> Box(modifier, contentAlignment = Alignment.Center) {
            LoadingDots()
        }
        LyricsResult.NotFound -> Column(
            modifier.padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("No lyrics yet", style = style.copy(fontSize = 26.sp), color = Color.White)
            Spacer(Modifier.height(8.dp))
            Text(
                "Put a .lrc file next to the song, import one, or search the free LRCLIB catalogue again.",
                style = TextStyle(fontFamily = Inter, fontSize = 15.sp, lineHeight = 21.sp),
                color = Color.White.copy(alpha = 0.6f),
            )
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill("Search again") { actions.onRetryLyrics() }
                Pill("Import .lrc") { importer.launch(arrayOf("*/*")) }
            }
        }
    }
}

/** Lyric typography from the user's choice (font family / weight / size). */
fun lyricStyle(base: TextStyle, font: com.aurora.player.data.Settings.LyricFont, scale: Float): TextStyle {
    val (family, weight) = when (font) {
        com.aurora.player.data.Settings.LyricFont.Inter -> Inter to FontWeight.ExtraBold
        com.aurora.player.data.Settings.LyricFont.Light -> Inter to FontWeight.Medium
        com.aurora.player.data.Settings.LyricFont.Mono -> Mono to FontWeight.Medium
        com.aurora.player.data.Settings.LyricFont.Serif -> androidx.compose.ui.text.font.FontFamily.Serif to FontWeight.Bold
        com.aurora.player.data.Settings.LyricFont.Condensed ->
            androidx.compose.ui.text.font.FontFamily(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)) to FontWeight.Bold
    }
    return base.copy(fontFamily = family, fontWeight = weight, fontSize = base.fontSize * scale, lineHeight = base.lineHeight * scale)
}

/** Colour used when "Cover color" lyrics are chosen. */
val LocalLyricTint = androidx.compose.runtime.compositionLocalOf { Color.White }

/** Small clock button; opens − / + controls to shift lyrics when they're early or late. */
@Composable
private fun LyricTiming(offset: Long, onChange: (Long) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Row(
        modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = if (open) 0.45f else 0.25f))
            .animateContentSize(spring(0.8f, 500f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (open) {
            PressIcon(Icons.Rounded.Remove, { onChange(offset - 250) }, size = 36.dp, iconSize = 18.dp, contentDescription = "Lyrics earlier")
            Text(
                (if (offset > 0) "+" else "") + "%.2fs".format(offset / 1000f),
                style = TextStyle(fontFamily = Mono, fontSize = 12.sp), color = Color.White,
                modifier = Modifier.clickable { onChange(0) }.padding(horizontal = 4.dp),
            )
            PressIcon(Icons.Rounded.Add, { onChange(offset + 250) }, size = 36.dp, iconSize = 18.dp, contentDescription = "Lyrics later")
        }
        PressIcon(
            Icons.Rounded.Timer, { open = !open }, size = 36.dp, iconSize = 18.dp,
            tint = if (offset != 0L) Color(0xFFFFC27A) else Color.White.copy(alpha = 0.8f),
            contentDescription = "Lyrics timing",
        )
    }
}

@Composable
fun Pill(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.14f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Text(text, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp), color = Color.White)
    }
}

@Composable
private fun LoadingDots() {
    val tr = rememberInfiniteTransition(label = "loading")
    val p by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(1200, easing = LinearEasing)), label = "p")
    Canvas(Modifier.size(70.dp, 20.dp)) {
        for (k in 0..2) {
            val phase = ((p * 3 - k) % 3 + 3) % 3
            val a = 0.25f + 0.75f * (1f - (phase.coerceAtMost(1f)))
            drawCircle(Color.White.copy(alpha = a), 5.dp.toPx(), Offset(size.width / 2 + (k - 1) * 18.dp.toPx(), size.height / 2))
        }
    }
}

@Composable
private fun QueuePanel(queue: List<Song>, state: PlayerUiState, actions: NowPlayingActions) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = state.queueIndex.coerceAtLeast(0))
    Column(Modifier.fillMaxSize()) {
        val left = queue.drop(state.queueIndex + 1)
        Row(Modifier.padding(start = 8.dp, top = 18.dp, bottom = 6.dp, end = 8.dp), verticalAlignment = Alignment.Bottom) {
            Text(
                "Up Next",
                style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 20.sp),
                color = Color.White,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${left.size} songs · ${com.aurora.player.data.formatLongDuration(left.sumOf { it.durationMs })} left · " +
                    "${com.aurora.player.data.formatLongDuration(queue.sumOf { it.durationMs })} total",
                style = TextStyle(fontFamily = Inter, fontSize = 12.sp),
                color = Color.White.copy(alpha = 0.6f),
            )
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().fadingEdges(top = 16.dp, bottom = 40.dp),
            contentPadding = PaddingValues(bottom = 40.dp, end = 10.dp),
        ) {
            itemsIndexed(queue, key = { i, s -> "$i-${s.id}" }) { i, s ->
                val current = i == state.queueIndex
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (current) Color.White.copy(alpha = 0.10f) else Color.Transparent)
                        .clickable { actions.onJump(i) }
                        .padding(8.dp)
                        .graphicsLayer { alpha = if (i < state.queueIndex) 0.45f else 1f },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Artwork(s, Modifier.size(44.dp), RoundedCornerShape(8.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(s.title, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.sp), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(s.artist, style = TextStyle(fontFamily = Inter, fontSize = 13.sp), color = Color.White.copy(alpha = 0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (current) EqualizerBars(state.isPlaying)
                }
            }
        }
    }
}

@Composable
fun EqualizerBars(playing: Boolean, color: Color = Color.White) {
    val tr = rememberInfiniteTransition(label = "eq")
    val a by tr.animateFloat(0.25f, 1f, infiniteRepeatable(tween(420), RepeatMode.Reverse), label = "a")
    val b by tr.animateFloat(1f, 0.3f, infiniteRepeatable(tween(530), RepeatMode.Reverse), label = "b")
    val c by tr.animateFloat(0.4f, 0.9f, infiniteRepeatable(tween(360), RepeatMode.Reverse), label = "c")
    Canvas(Modifier.size(18.dp, 16.dp)) {
        val bw = size.width / 5
        listOf(a, b, c).forEachIndexed { i, v ->
            val hh = size.height * (if (playing) v else 0.25f)
            drawRoundRect(color, Offset(i * bw * 2, size.height - hh), androidx.compose.ui.geometry.Size(bw, hh), androidx.compose.ui.geometry.CornerRadius(bw / 2))
        }
    }
}

/** Landscape: artwork bleeds in from the left and dissolves into the lyrics, like the reference video. */
@Composable
private fun LandscapePlayer(
    song: Song?,
    colors: ArtColors,
    state: PlayerUiState,
    position: () -> Long,
    lyrics: LyricsResult,
    actions: NowPlayingActions,
    hideArt: Boolean,
    onArtBounds: (Rect) -> Unit,
    dragHandle: Modifier,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val artW = minOf(maxHeight * 1.0f, maxWidth * 0.52f)
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.width(artW).fillMaxHeight()) {
                Artwork(
                    song,
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = if (hideArt) 0f else 1f; compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            // dissolve the right edge into the backdrop
                            drawRect(
                                Brush.horizontalGradient(0.55f to Color.Black, 1f to Color.Transparent),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                        .onGloballyPositioned { onArtBounds(it.boundsInRoot()) },
                    shape = RoundedCornerShape(0.dp),
                    crossfade = true,
                )
                // legibility scrim for the controls
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.75f)))
                )
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .navigationBarsPadding()
                        .padding(start = 28.dp, end = 40.dp, bottom = 10.dp)
                ) {
                    Text(song?.title ?: "", style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 17.sp), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song?.artist ?: "", style = TextStyle(fontFamily = Inter, fontSize = 15.sp), color = Color.White.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    Scrubber(position, state.durationMs, actions.onSeek, Modifier.fillMaxWidth())
                    TransportRow(
                        state.isPlaying, actions.onPrev, actions.onToggle, actions.onNext, Modifier.fillMaxWidth(), big = 56.dp,
                        skipSeconds = com.aurora.player.data.Settings.skipSeconds.collectAsState().value, onSkip = actions.onSkip,
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                LyricsPanel(
                    lyrics, position, actions, LyricsStyleLandscape,
                    Modifier.fillMaxSize(),
                    PaddingValues(start = 0.dp, end = 48.dp, top = 40.dp, bottom = 60.dp),
                    song?.id,
                )
            }
        }
        // grabber
        Box(
            dragHandle
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .size(120.dp, 28.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(38.dp, 5.dp).background(Color.White.copy(alpha = 0.35f), CircleShape))
        }
        Row(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(10.dp)) {
            PressIcon(Icons.Rounded.MoreHoriz, actions.onOptions, iconSize = 26.dp, contentDescription = "More")
            PressIcon(Icons.Rounded.KeyboardArrowDown, actions.onCollapse, iconSize = 28.dp, contentDescription = "Close")
        }
    }
}
