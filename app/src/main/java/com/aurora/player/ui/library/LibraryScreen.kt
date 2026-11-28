package com.aurora.player.ui.library

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aurora.player.R
import com.aurora.player.data.MusicRepository
import com.aurora.player.data.Song
import com.aurora.player.data.SongGroup
import com.aurora.player.data.formatLongDuration
import com.aurora.player.data.formatTime
import com.aurora.player.ui.theme.Inter
import com.aurora.player.ui.theme.Palette
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class LibraryTab(val label: String) { Songs("Songs"), Albums("Albums"), Artists("Artists"), Folders("Folders"), ForYou("For you") }
enum class SortMode(val label: String) { Title("A–Z"), Artist("Artist"), Recent("Recent") }

@Composable
fun LibraryScreen(
    songs: List<Song>,
    currentId: Long?,
    loaded: Boolean,
    onPlay: (List<Song>, Int) -> Unit,
    onShuffle: (List<Song>) -> Unit,
    onRescan: () -> Unit,
    miniPlayer: @Composable () -> Unit,
    hasMini: Boolean,
    onSettings: () -> Unit = {},
    onOpenDuplicates: () -> Unit = {},
    onDeleteSong: (Song) -> Unit = {},
) {
    var tab by rememberSaveable { mutableStateOf(LibraryTab.Songs) }
    var sort by rememberSaveable { mutableStateOf(SortMode.Title) }
    var query by rememberSaveable { mutableStateOf("") }
    val deck = rememberDeckState()
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    var bottomBarH by remember { mutableStateOf(0) }

    val filtered = remember(songs, query) {
        if (query.isBlank()) songs else {
            val q = query.trim().lowercase()
            songs.filter { it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) || it.album.lowercase().contains(q) }
        }
    }
    val sorted = remember(filtered, sort) {
        when (sort) {
            SortMode.Title -> filtered.sortedBy { it.title.lowercase() }
            SortMode.Artist -> filtered.sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.track }))
            SortMode.Recent -> filtered.sortedByDescending { it.dateAdded }
        }
    }
    // Only the "For you" tab listens to (frequently updating) listening stats.
    val stats = if (tab == LibraryTab.ForYou) com.aurora.player.data.Stats.state.collectAsState().value else null
    val groups: List<SongGroup> = remember(sorted, tab, stats) {
        when (tab) {
            LibraryTab.Songs -> emptyList()
            LibraryTab.Albums -> MusicRepository.albums(sorted)
            LibraryTab.Artists -> MusicRepository.artists(sorted)
            LibraryTab.Folders -> MusicRepository.folders(sorted)
            LibraryTab.ForYou -> MusicRepository.smartLists(sorted, stats ?: com.aurora.player.data.StatsSnapshot())
        }
    }
    val items: List<DeckItem> = remember(sorted, groups, tab, currentId) {
        if (tab == LibraryTab.Songs) sorted.map { s ->
            DeckItem(
                key = "s${s.id}", title = s.title, subtitle = s.artist, year = s.year,
                lines = listOf(s.album, buildString {
                    if (s.track > 0) append("Track ${s.track} · ")
                    append(formatTime(s.durationMs))
                }),
                chips = listOf(s.format, formatTime(s.durationMs)),
                cover = s, playing = s.id == currentId,
            )
        } else groups.map { g ->
            DeckItem(
                key = g.key, title = g.title, subtitle = g.subtitle, year = g.year,
                lines = listOf("${g.songs.size} song${if (g.songs.size == 1) "" else "s"} · ${formatLongDuration(g.durationMs)}"),
                chips = listOf(
                    g.songs.map { it.format }.distinct().take(2).joinToString(" · "),
                    when (tab) { LibraryTab.Albums -> "ALBUM"; LibraryTab.Artists -> "ARTIST"; LibraryTab.Folders -> "FOLDER"; else -> "PLAYLIST" },
                ),
                cover = g.cover, playing = g.songs.any { it.id == currentId },
            )
        }
    }

    val totalDuration = remember(songs) { songs.sumOf { it.durationMs } }
    val artistCount = remember(songs) { songs.map { it.artist }.distinct().size }

    Box(Modifier.fillMaxSize().background(Palette.Background)) {
        val topInset = with(density) { WindowInsets.statusBars.getTop(this).toDp() } + 118.dp
        val bottomInset = with(density) { bottomBarH.toDp() }

        if (items.isNotEmpty()) {
            CardDeck(
                items = items,
                state = deck,
                topInset = topInset,
                bottomInset = bottomInset,
                onPlay = { i ->
                    focusManager.clearFocus()
                    when {
                        tab == LibraryTab.Songs -> onPlay(sorted, i)
                        groups[i].key == "smart:dupes" -> onOpenDuplicates()
                        else -> onPlay(groups[i].songs, 0)
                    }
                },
                onLongPress = if (tab == LibraryTab.Songs) ({ i -> onDeleteSong(sorted[i]) }) else null,
            )
        } else {
            EmptyState(loaded, query.isNotBlank(), Modifier.align(Alignment.Center))
        }

        // Header with a soft scrim so cards slide under it.
        Column(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(0f to Palette.Background, 0.82f to Palette.Background, 1f to Palette.Background.copy(alpha = 0f)))
                .statusBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp)
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Palette.Cream)
                        .clickable { scope.launch { deck.animateTo(0) } },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_fg), null, tint = Color.Unspecified, modifier = Modifier.size(56.dp))
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(
                        "${songs.size} songs · ${formatLongDuration(totalDuration)}",
                        style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
                        color = Color.White, maxLines = 1,
                    )
                    Text(
                        "$artistCount artists · ${sort.label}",
                        style = TextStyle(fontFamily = Inter, fontSize = 13.sp),
                        color = Color.White.copy(alpha = 0.55f), maxLines = 1,
                    )
                }
                GlassIcon(Icons.Rounded.GpsFixed, "Now playing", size = 44) {
                    val idx = items.indexOfFirst { it.playing }
                    if (idx >= 0) scope.launch { deck.animateTo(idx) }
                }
                Spacer(Modifier.width(6.dp))
                GlassIcon(Icons.AutoMirrored.Rounded.Sort, "Sort: ${sort.label}", size = 44) {
                    sort = SortMode.entries[(sort.ordinal + 1) % SortMode.entries.size]
                    scope.launch { deck.focus.snapTo(0f) }
                }
                Spacer(Modifier.width(6.dp))
                GlassIcon(Icons.Rounded.Settings, "Settings", size = 44, onClick = onSettings)
            }
            Spacer(Modifier.height(12.dp))
            Segmented(
                options = LibraryTab.entries.map { it.label },
                selected = tab.ordinal,
                onSelect = { tab = LibraryTab.entries[it]; scope.launch { deck.focus.snapTo(0f) } },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Bottom: mini player + search, over a fade.
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { bottomBarH = it.height }
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.35f to Palette.Background.copy(alpha = 0.8f), 1f to Palette.Background))
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(top = 28.dp, bottom = 10.dp)
        ) {
            if (hasMini) {
                miniPlayer()
                Spacer(Modifier.height(12.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                SearchBar(query, { query = it; scope.launch { deck.focus.snapTo(0f) } }, Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                Box(
                    Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.06f))
                        .border(1.5.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.7f), Color.White.copy(alpha = 0.15f))), CircleShape)
                        .clickable { onShuffle(if (tab == LibraryTab.Songs) sorted else sorted) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Shuffle, "Shuffle all", tint = Color.White, modifier = Modifier.size(26.dp))
                }
            }
        }
    }
}

@Composable
private fun EmptyState(loaded: Boolean, searching: Boolean, modifier: Modifier) {
    Column(modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            when { !loaded -> "Loading your library…"; searching -> "Nothing matches"; else -> "No music found" },
            style = MaterialTheme.typography.titleLarge, color = Color.White,
        )
        if (loaded && !searching) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Copy audio files to your phone's Music folder, then tap rescan.",
                style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.6f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@Composable
fun GlassIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, glass: Boolean = true, size: Int = 54, onClick: () -> Unit) {
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .then(
                if (glass) Modifier
                    .background(Color.White.copy(alpha = 0.10f))
                    .border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape)
                else Modifier
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(24.dp))
    }
}

/** Glass pill with a sliding indicator. */
@Composable
private fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(
        modifier
            .height(54.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape)
            .padding(5.dp)
    ) {
        val segW = maxWidth / options.size
        val x by animateDpAsState(segW * selected, spring(dampingRatio = 0.72f, stiffness = 420f), label = "seg")
        Box(
            Modifier
                .offset { IntOffset(x.roundToPx(), 0) }
                .width(segW)
                .fillMaxSize()
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f))
        )
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { i, label ->
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clip(CircleShape)
                        .clickable(remember { MutableInteractionSource() }, null) { onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = if (options.size > 3) 14.sp else 17.sp),
                        maxLines = 1,
                        color = Color.White.copy(alpha = if (i == selected) 1f else 0.7f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchBar(query: String, onChange: (String) -> Unit, modifier: Modifier) {
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    Row(
        modifier
            .height(60.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = if (focused) 0.14f else 0.09f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text("Find a song, artist, or album", style = searchStyle, color = Color.White.copy(alpha = 0.4f), maxLines = 1)
            }
            BasicTextField(
                value = query,
                onValueChange = onChange,
                singleLine = true,
                textStyle = searchStyle.copy(color = Color.White),
                cursorBrush = SolidColor(Palette.Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { focusManager.clearFocus() }),
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
            )
        }
        if (query.isNotEmpty()) {
            Icon(
                Icons.Rounded.Close, "Clear", tint = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.size(22.dp).clickable { onChange("") },
            )
        }
    }
}

private val searchStyle = TextStyle(fontFamily = Inter, fontSize = 18.sp)

@Suppress("unused")
private fun Float.px(): Int = roundToInt()
