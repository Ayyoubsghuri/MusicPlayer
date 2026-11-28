package com.aurora.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.aurora.player.data.Song
import com.aurora.player.data.Stats
import com.aurora.player.data.StatsSnapshot
import com.aurora.player.ui.Artwork
import com.aurora.player.ui.theme.Inter
import com.aurora.player.ui.theme.Palette
import java.time.LocalDate

/** "Wrapped" for your own files: totals, streak, top songs & artists, when you listen. */
@Composable
fun StatsScreen(songs: List<Song>, stats: StatsSnapshot, onBack: () -> Unit, onPlay: (List<Song>, Int) -> Unit) {
    val byId = remember(songs) { songs.associateBy { it.id } }
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(1400, easing = FastOutSlowInEasing)) }

    val totalMin = stats.totalMs / 60_000
    val monthStart = LocalDate.now().withDayOfMonth(1).toEpochDay()
    val monthMin = stats.daily.filterKeys { it >= monthStart }.values.sum() / 60_000
    val streak = Stats.streak(stats)
    val topSongs = stats.songs.entries.filter { it.value.plays > 0 && byId[it.key] != null }
        .sortedByDescending { it.value.plays }.take(5).map { byId.getValue(it.key) to it.value.plays }
    val topArtists = stats.songs.entries.mapNotNull { (id, st) -> byId[id]?.let { it.artists.first() to st.listenMs } }
        .groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }
        .entries.sortedByDescending { it.value }.take(5)

    Page("Your listening", onBack) {
        if (stats.totalMs < 60_000) {
            Text("Play some music and your stats will show up here.", color = Color.White.copy(alpha = 0.6f))
            return@Page
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BigNumber("${(totalMin * appear.value).toLong()}", "minutes total", Modifier.weight(1f), Palette.Accent)
            BigNumber("${(monthMin * appear.value).toLong()}", "this month", Modifier.weight(1f), Color(0xFF6E8BFF))
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BigNumber("$streak", if (streak == 1) "day streak" else "days streak", Modifier.weight(1f), Color(0xFF3CCB8C))
            BigNumber("${stats.songs.values.count { it.plays > 0 }}", "different songs", Modifier.weight(1f), Color(0xFFE0B341))
        }

        if (topSongs.isNotEmpty()) Section("Top songs") {
            topSongs.forEachIndexed { i, (song, plays) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = ((appear.value * 6 - i).coerceIn(0f, 1f)); translationX = (1 - alpha) * 60f }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${i + 1}", style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Black, fontSize = 22.sp), color = Color.White.copy(alpha = 0.5f), modifier = Modifier.width(30.dp))
                    Artwork(song, Modifier.size(48.dp), RoundedCornerShape(10.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(song.title, style = RowTitle, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.artist, style = RowSub, color = Color.White.copy(alpha = 0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("$plays plays", style = RowSub, color = Color.White.copy(alpha = 0.6f))
                }
            }
            Box(Modifier.padding(12.dp)) {
                com.aurora.player.ui.player.Pill("Play your top songs") { onPlay(topSongs.map { it.first }, 0) }
            }
        }

        if (topArtists.isNotEmpty()) Section("Top artists") {
            val max = topArtists.first().value.coerceAtLeast(1)
            topArtists.forEachIndexed { i, (name, ms) ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row {
                        Text(name, style = RowTitle, color = Color.White, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${ms / 60_000} min", style = RowSub, color = Color.White.copy(alpha = 0.6f))
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier
                            .fillMaxWidth((ms.toFloat() / max * appear.value).coerceIn(0.02f, 1f))
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Brush.horizontalGradient(listOf(Palette.Accent, Color(0xFFFFB36B))))
                            .graphicsLayer { alpha = 1f - i * 0.12f }
                    )
                }
            }
        }

        Section("When you listen") {
            val maxH = stats.hourly.maxOrNull()?.coerceAtLeast(1) ?: 1
            val peak = stats.hourly.indices.maxByOrNull { stats.hourly[it] } ?: 0
            Text(
                "You listen most around ${peakLabel(peak)}",
                style = RowTitle, color = Color.White, modifier = Modifier.padding(16.dp),
            )
            Canvas(Modifier.fillMaxWidth().height(120.dp).padding(horizontal = 16.dp)) {
                val bw = size.width / 24f
                for (h in 0 until 24) {
                    val v = stats.hourly[h].toFloat() / maxH * appear.value
                    val bh = (size.height - 20f) * v
                    drawRoundRect(
                        color = if (h == peak) Palette.Accent else Color.White.copy(alpha = 0.25f),
                        topLeft = Offset(h * bw + bw * 0.15f, size.height - 20f - bh),
                        size = Size(bw * 0.7f, bh.coerceAtLeast(3f)),
                        cornerRadius = CornerRadius(bw * 0.3f),
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("12am", "6am", "12pm", "6pm", "11pm").forEach { Text(it, style = RowSub, color = Color.White.copy(alpha = 0.45f)) }
            }
        }
    }
}

private fun peakLabel(h: Int) = when (h) {
    0 -> "midnight"; 12 -> "noon"
    in 1..11 -> "${h}am"
    else -> "${h - 12}pm"
}

@Composable
private fun BigNumber(value: String, label: String, modifier: Modifier, color: Color) {
    Column(
        modifier
            .clip(RoundedCornerShape(26.dp))
            .background(Brush.linearGradient(listOf(color.copy(alpha = 0.55f), color.copy(alpha = 0.15f))))
            .padding(18.dp)
    ) {
        Text(value, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Black, fontSize = 40.sp, letterSpacing = (-0.03).em), color = Color.White)
        Text(label, style = RowSub, color = Color.White.copy(alpha = 0.8f))
    }
}
