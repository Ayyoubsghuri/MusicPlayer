package com.aurora.player.ui.share

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatAlignLeft
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aurora.player.data.Song
import com.aurora.player.lyrics.LyricLine
import com.aurora.player.ui.ArtColors
import com.aurora.player.ui.player.BarSlider
import com.aurora.player.ui.screens.Divider
import com.aurora.player.ui.screens.Page
import com.aurora.player.ui.screens.Section
import com.aurora.player.ui.screens.SettingRow
import com.aurora.player.ui.screens.SwitchRow
import com.aurora.player.ui.theme.Inter
import com.aurora.player.ui.theme.Mono
import com.aurora.player.ui.theme.Palette
import com.aurora.player.ui.withLightness
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun cardFontFamily(font: CardFont): FontFamily = when (font) {
    CardFont.Bold, CardFont.Light -> Inter
    CardFont.Mono -> Mono
    CardFont.Serif -> FontFamily.Serif
    CardFont.Condensed -> FontFamily(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD))
    CardFont.Script -> FontFamily.Cursive
}

/** Make a lyric card from the selected lines: format, background, font, colours, size, alignment. */
@Composable
fun ShareStudio(song: Song, lines: List<LyricLine>, colors: ArtColors, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var style by remember { mutableStateOf(CardStyle()) }
    var art by remember { mutableStateOf<Bitmap?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    val texts = remember(lines) { lines.map { it.text to it.translation } }
    LaunchedEffect(song.id) { art = LyricShare.loadArt(context, song) }
    LaunchedEffect(style, art) {
        preview = withContext(Dispatchers.Default) {
            runCatching { LyricShare.render(context, song, texts, style, art, colors, scale = 0.5f) }.getOrNull()
        }
    }

    val textSwatches = listOf(
        0xFFFFFFFF, 0xFF111111, 0xFFF3E4C8, colors.vibrant.withLightness(0.82f).toArgb().toLong() and 0xFFFFFFFFL,
        0xFFFFD54A, 0xFFFF7AA8, 0xFF7CF0C0, 0xFF7CC4FF,
    ).map { it.toInt() }
    val bgSwatches = listOf(
        0xFF111111, 0xFFF3E4C8, colors.deep.toArgb().toLong() and 0xFFFFFFFFL, colors.vibrant.withLightness(0.45f).toArgb().toLong() and 0xFFFFFFFFL,
        0xFF1E2A78, 0xFF7A1E3A, 0xFF0F5E4B, 0xFFFFFFFF,
    ).map { it.toInt() }

    Page("Share lyrics", onClose) {
        // live preview
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .heightIn(max = 460.dp)
                    .aspectRatio(style.format.w.toFloat() / style.format.h)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color.White.copy(alpha = 0.06f))
            ) {
                preview?.let {
                    Image(it.asImageBitmap(), "Preview", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionButton("Save", Icons.Rounded.Download, Modifier.weight(1f), filled = false) {
                scope.launch {
                    val full = withContext(Dispatchers.Default) { LyricShare.render(context, song, texts, style, art, colors) }
                    val ok = LyricShare.saveToGallery(context, full)
                    android.widget.Toast.makeText(context, if (ok) "Saved to Pictures/Aurora" else "Couldn't save", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            ActionButton("Share", Icons.Rounded.Share, Modifier.weight(1f), filled = true) {
                scope.launch {
                    val full = withContext(Dispatchers.Default) { LyricShare.render(context, song, texts, style, art, colors) }
                    LyricShare.share(context, full, song, lines.map { it.text })
                }
            }
        }

        Section("Shape") {
            Options(CardFormat.entries, style.format, { it.label }) { style = style.copy(format = it) }
        }
        Section("Font") {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CardFont.entries.forEach { f ->
                    val on = f == style.font
                    val bg by animateColorAsState(if (on) Color.White else Color.White.copy(alpha = 0.10f), label = "f")
                    Text(
                        "Aa ${f.label}",
                        style = TextStyle(
                            fontFamily = cardFontFamily(f),
                            fontWeight = if (f == CardFont.Light) FontWeight.Normal else FontWeight.Bold,
                            fontSize = 16.sp,
                        ),
                        color = if (on) Color.Black else Color.White,
                        modifier = Modifier.clip(CircleShape).background(bg).clickable { style = style.copy(font = f) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
            Divider()
            SettingRow("Text size", "${(style.size * 100).toInt()}%", null)
            BarSlider(
                value = (style.size - 0.6f) / 0.9f,
                onValueChange = { style = style.copy(size = 0.6f + (it * 18).toInt() / 20f) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            Divider()
            SettingRow("Text color", null, null)
            Swatches(textSwatches, style.textColor) { style = style.copy(textColor = it) }
        }
        Section("Background") {
            Options(CardBackground.entries, style.background, { it.label }) { style = style.copy(background = it) }
            if (style.background == CardBackground.Solid) {
                Swatches(bgSwatches, style.solidColor) {
                    // keep text readable: switch text to dark on light backgrounds
                    val light = androidx.core.graphics.ColorUtils.calculateLuminance(it) > 0.6
                    style = style.copy(solidColor = it, textColor = if (light) 0xFF111111.toInt() else style.textColor.takeIf { c -> c != 0xFF111111.toInt() } ?: -1)
                }
            }
        }
        Section("Layout") {
            SwitchRow("Centered text", null, if (style.centered) Icons.Rounded.FormatAlignCenter else Icons.Rounded.FormatAlignLeft, style.centered) {
                style = style.copy(centered = it)
            }
            Divider()
            SwitchRow("Song & cover", null, Icons.Rounded.Info, style.showSong) { style = style.copy(showSong = it) }
            if (lines.any { it.translation != null }) {
                Divider()
                SwitchRow("Translations", null, Icons.Rounded.Translate, style.showTranslation) { style = style.copy(showTranslation = it) }
            }
        }
    }
}

@Composable
private fun <T> Options(values: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    com.aurora.player.ui.screens.ChipRow(values.map { it to label(it) }, selected, onSelect)
}

@Composable
private fun Swatches(colors: List<Int>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        colors.distinct().forEach { c ->
            val on = c == selected
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color(c))
                    .border(if (on) 3.dp else 1.dp, if (on) Palette.Accent else Color.White.copy(alpha = 0.25f), CircleShape)
                    .clickable { onSelect(c) }
            )
        }
    }
}

@Composable
private fun ActionButton(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, filled: Boolean, onClick: () -> Unit) {
    Row(
        modifier
            .clip(CircleShape)
            .background(if (filled) Color.White else Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (filled) Color.Black else Color.White)
        Spacer(Modifier.size(8.dp))
        Text(text, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 16.sp), color = if (filled) Color.Black else Color.White)
    }
}
