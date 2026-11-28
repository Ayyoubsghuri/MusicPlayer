package com.aurora.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aurora.player.DuplicateGroup
import com.aurora.player.data.Song
import com.aurora.player.data.formatTime
import com.aurora.player.ui.Artwork
import com.aurora.player.ui.player.PressIcon
import com.aurora.player.ui.theme.Inter
import com.aurora.player.ui.theme.Mono
import com.aurora.player.ui.theme.Palette

private val Keep = Color(0xFF3CCB8C)
private val Remove = Color(0xFFFF5A5F)

/**
 * Review copies of the same song. Aurora pre-selects which to keep (has lyrics → lossless → higher
 * bitrate → bigger file); tap any copy to switch between keep / delete.
 */
@Composable
fun DuplicatesScreen(
    load: suspend () -> List<DuplicateGroup>,
    onBack: () -> Unit,
    onDelete: (List<Song>) -> Unit,
    onPlay: (Song) -> Unit,
) {
    BackHandler(onBack = onBack)
    var groups by remember { mutableStateOf<List<DuplicateGroup>?>(null) }
    val toDelete = remember { mutableStateListOf<Long>() }
    LaunchedEffect(Unit) {
        val g = load()
        groups = g
        toDelete.clear()
        g.forEach { grp -> grp.songs.forEach { if (it.id != grp.keep) toDelete += it.id } }
    }
    val all = groups.orEmpty().flatMap { it.songs }
    val selected = all.filter { it.id in toDelete }
    val freed = selected.sumOf { it.sizeBytes }

    Box(Modifier.fillMaxSize().background(Palette.Background)) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 140.dp),
        ) {
            item {
                Column(Modifier.statusBarsPadding()) {
                    PressIcon(Icons.AutoMirrored.Rounded.ArrowBack, onBack, contentDescription = "Back")
                    Text("Duplicates", style = SheetTitle, color = Color.White, modifier = Modifier.padding(top = 4.dp))
                    Text(
                        "For each song, Aurora keeps the copy that has lyrics, then the best quality (FLAC / higher bitrate). " +
                            "The others are marked for deletion — tap a copy to change it.",
                        style = RowSub, color = Color.White.copy(alpha = 0.6f),
                        modifier = Modifier.padding(top = 6.dp, bottom = 12.dp),
                    )
                }
            }
            when {
                groups == null -> item { Text("Looking for duplicates…", color = Color.White.copy(alpha = 0.6f)) }
                groups!!.isEmpty() -> item { Text("No duplicates found. Your library is clean ✨", style = RowTitle, color = Color.White) }
                else -> items(groups!!, key = { it.songs.first().id }) { group ->
                    GroupCard(
                        group = group,
                        marked = { it in toDelete },
                        onToggle = { song ->
                            if (song.id in toDelete) toDelete.remove(song.id) else {
                                // never allow deleting every copy
                                val others = group.songs.filter { it.id != song.id }
                                if (others.any { it.id !in toDelete }) toDelete += song.id
                            }
                        },
                        onPlay = onPlay,
                    )
                }
            }
        }

        // Bottom action bar
        if (selected.isNotEmpty()) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Palette.Background, Palette.Background)))
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 14.dp)
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .background(Remove)
                        .clickable { onDelete(selected) }
                        .padding(vertical = 18.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Delete, null, tint = Color.White)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Delete ${selected.size} cop${if (selected.size == 1) "y" else "ies"} · frees ${mb(freed)}",
                        style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 17.sp),
                        color = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupCard(group: DuplicateGroup, marked: (Long) -> Boolean, onToggle: (Song) -> Unit, onPlay: (Song) -> Unit) {
    val first = group.songs.first()
    Column(
        Modifier
            .padding(vertical = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.05f), RoundedCornerShape(24.dp))
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Artwork(first, Modifier.size(48.dp), RoundedCornerShape(10.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(first.title, style = RowTitle, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${first.artist} · ${group.songs.size} copies", style = RowSub, color = Color.White.copy(alpha = 0.6f), maxLines = 1)
            }
        }
        Spacer(Modifier.height(8.dp))
        group.songs.forEach { s ->
            val del = marked(s.id)
            val border by animateColorAsState(if (del) Remove.copy(alpha = 0.6f) else Keep.copy(alpha = 0.6f), label = "b")
            Row(
                Modifier
                    .padding(vertical = 4.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background((if (del) Remove else Keep).copy(alpha = 0.10f))
                    .border(1.dp, border, RoundedCornerShape(16.dp))
                    .clickable { onToggle(s) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(28.dp).clip(CircleShape).background(if (del) Remove else Keep),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (del) Icons.Rounded.Delete else Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Tag(s.format, if (s.lossless) Color(0xFF6E8BFF) else Color.White.copy(alpha = 0.18f))
                        if (s.kbps > 0) Tag("${s.kbps} kbps", Color.White.copy(alpha = 0.18f))
                        Tag(mb(s.sizeBytes), Color.White.copy(alpha = 0.18f))
                        if (s.id in group.withLyrics) Tag("LYRICS", Color(0xFFE0B341))
                    }
                    Text(
                        (s.path?.substringBeforeLast('/')?.removePrefix("/storage/emulated/0") ?: "") + " · " + formatTime(s.durationMs),
                        style = RowSub.copy(fontSize = 12.sp), color = Color.White.copy(alpha = 0.5f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Text(
                    if (del) "DELETE" else "KEEP",
                    style = TextStyle(fontFamily = Mono, fontSize = 11.sp, fontWeight = FontWeight.Medium),
                    color = if (del) Remove else Keep,
                    modifier = Modifier.clickable { onPlay(s) }.padding(4.dp),
                )
            }
        }
    }
}

@Composable
private fun Tag(text: String, bg: Color) {
    Text(
        text,
        style = TextStyle(fontFamily = Mono, fontSize = 10.sp),
        color = Color.White,
        modifier = Modifier.clip(CircleShape).background(bg).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

private fun mb(bytes: Long) = if (bytes >= 1_000_000) "%.1f MB".format(bytes / 1_000_000f) else "${bytes / 1000} KB"
