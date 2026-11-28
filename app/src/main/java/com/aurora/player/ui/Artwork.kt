package com.aurora.player.ui

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette as AndroidPalette
import coil3.SingletonImageLoader
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.toBitmap
import com.aurora.player.data.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** Colours derived from a song's artwork. */
@Immutable
data class ArtColors(
    /** Card fill — saturated but deep enough for white text (the deck cards). */
    val card: Color,
    /** Bright accent (mini player gradient, glows). */
    val vibrant: Color,
    /** Very dark tone for full-screen backgrounds. */
    val deep: Color,
    /** Secondary hue for the animated background blobs. */
    val second: Color,
) {
    companion object {
        /** Deterministic fallback when a song has no artwork, so every card still gets its own colour. */
        fun fallback(seed: String): ArtColors {
            val hue = (abs(seed.hashCode()) % 360).toFloat()
            return fromHsl(hue, 0.55f)
        }

        fun fromHsl(hue: Float, sat: Float): ArtColors = ArtColors(
            card = hsl(hue, sat.coerceAtMost(0.62f), 0.36f),
            vibrant = hsl(hue, (sat + 0.2f).coerceAtMost(0.9f), 0.56f),
            deep = hsl(hue, sat.coerceAtMost(0.5f), 0.09f),
            second = hsl((hue + 28f) % 360f, sat.coerceAtMost(0.7f), 0.38f),
        )

        private fun hsl(h: Float, s: Float, l: Float) = Color(ColorUtils.HSLToColor(floatArrayOf(h, s, l)))
    }
}

private val paletteCache = LruCache<String, ArtColors>(400)
private val missing = HashSet<String>()

fun cachedArtColors(song: Song): ArtColors? = paletteCache.get(song.artworkUri.toString())

@Composable
fun rememberArtColors(song: Song?): State<ArtColors> {
    val context = LocalContext.current
    val key = song?.artworkUri?.toString()
    val state = remember(key) {
        mutableStateOf(song?.let { cachedArtColors(it) } ?: ArtColors.fallback(song?.album ?: "aurora"))
    }
    LaunchedEffect(key) {
        if (song == null || key == null || paletteCache.get(key) != null || key in missing) return@LaunchedEffect
        val request = ImageRequest.Builder(context).data(song.artworkUri).size(128).allowHardware(false).build()
        val result = SingletonImageLoader.get(context).execute(request)
        val bmp = (result as? SuccessResult)?.image?.toBitmap()
        if (bmp == null) { missing += key; return@LaunchedEffect }
        val colors = withContext(Dispatchers.Default) { extract(bmp) }
        paletteCache.put(key, colors)
        state.value = colors
    }
    return state
}

/** Animated variant: colours glide when the track changes. */
@Composable
fun animatedArtColors(song: Song?): ArtColors {
    val target by rememberArtColors(song)
    val spec = tween<Color>(900)
    val card by animateColorAsState(target.card, spec, label = "card")
    val vibrant by animateColorAsState(target.vibrant, spec, label = "vibrant")
    val deep by animateColorAsState(target.deep, spec, label = "deep")
    val second by animateColorAsState(target.second, spec, label = "second")
    return ArtColors(card, vibrant, deep, second)
}

private fun extract(bmp: Bitmap): ArtColors {
    val p = AndroidPalette.from(bmp).maximumColorCount(16).generate()
    val main = p.vibrantSwatch ?: p.dominantSwatch ?: p.mutedSwatch ?: return ArtColors.fallback(bmp.hashCode().toString())
    val hsl = main.hsl.copyOf()
    // Greyscale artwork (e.g. a black & white cover) stays neutral instead of turning a random hue.
    if (hsl[1] < 0.12f) {
        return ArtColors(
            card = Color(0xFF2B2A2A), vibrant = Color(0xFF8A8786),
            deep = Color(0xFF0D0D0D), second = Color(0xFF3A3838),
        )
    }
    val base = ArtColors.fromHsl(hsl[0], hsl[1])
    val alt = (p.darkVibrantSwatch ?: p.mutedSwatch ?: p.darkMutedSwatch)?.hsl
    return if (alt != null && alt[1] > 0.1f) base.copy(
        second = Color(ColorUtils.HSLToColor(floatArrayOf(alt[0], alt[1].coerceAtMost(0.7f), 0.36f)))
    ) else base
}

fun Color.withLightness(l: Float): Color {
    val out = FloatArray(3)
    ColorUtils.colorToHSL(toArgb(), out)
    out[2] = l
    return Color(ColorUtils.HSLToColor(out))
}

@Composable
fun Artwork(song: Song?, modifier: Modifier = Modifier, shape: Shape, crossfade: Boolean = true, kenBurns: Boolean = false) {
    val context = LocalContext.current
    val colors by rememberArtColors(song)
    // Slow drift & zoom while playing ("moving artwork").
    val motion by androidx.compose.animation.core.animateFloatAsState(
        if (kenBurns) 1f else 0f, androidx.compose.animation.core.tween(1600), label = "kbOn",
    )
    val tr = androidx.compose.animation.core.rememberInfiniteTransition(label = "kb")
    val drift = tr.animateFloat(
            0f, 1f,
            androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(18_000, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                androidx.compose.animation.core.RepeatMode.Reverse,
            ),
            label = "kbDrift",
        ).value
    Box(modifier.clip(shape)) {
        if (song == null) {
            ArtPlaceholder(colors)
        } else {
            SubcomposeAsyncImage(
                model = remember(song.albumId) {
                    ImageRequest.Builder(context).data(song.artworkUri).size(1024).crossfade(crossfade).build()
                },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    val z = 1f + 0.10f * motion * (0.4f + 0.6f * drift)
                    scaleX = z; scaleY = z
                    translationX = size.width * 0.03f * motion * (drift - 0.5f)
                    translationY = size.height * 0.02f * motion * (0.5f - drift)
                },
                loading = { ArtPlaceholder(colors) },
                error = { ArtPlaceholder(colors) },
            )
        }
    }
}

@Composable
private fun ArtPlaceholder(colors: ArtColors) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(listOf(colors.vibrant, colors.card, colors.deep))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.MusicNote, null,
            tint = Color.White.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth(0.32f).fillMaxHeight(0.32f),
        )
    }
}
