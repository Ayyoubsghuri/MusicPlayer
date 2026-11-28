package com.aurora.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.aurora.player.data.Settings
import com.aurora.player.data.SleepTimer
import com.aurora.player.data.Song
import com.aurora.player.data.TagEdit
import com.aurora.player.data.formatTime
import com.aurora.player.ui.player.Pill
import com.aurora.player.ui.player.PressIcon
import com.aurora.player.ui.theme.Inter
import com.aurora.player.ui.theme.Mono
import com.aurora.player.ui.theme.Palette
import kotlinx.coroutines.delay
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** Bottom sheet: sleep timer, speed & pitch, song tools. */
@Composable
fun PlayerOptionsSheet(
    song: Song,
    onDismiss: () -> Unit,
    onEditInfo: () -> Unit,
    onFindCover: () -> Unit,
    onEqualizer: () -> Unit,
    onFavorite: () -> Unit,
    onDelete: () -> Unit = {},
    positionMs: () -> Long = { 0L },
    allSongs: List<Song> = emptyList(),
) {
    val repeat by com.aurora.player.data.RepeatState.state.collectAsState()
    val links by Settings.links.collectAsState()
    var picking by remember { mutableStateOf(false) }
    if (picking) SongPicker(allSongs, song.id, onPick = { Settings.setLink(song.id, it.id); picking = false }, onDismiss = { picking = false })
    BackHandler(onBack = onDismiss)
    val timer by SleepTimer.state.collectAsState()
    val speed by Settings.speed.collectAsState()
    val pitch by Settings.pitch.collectAsState()
    var finishSong by remember { mutableStateOf(timer.finishSong) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(timer) { while (timer.endsAt > 0) { now = System.currentTimeMillis(); delay(1000) } }
    val semis = (12 * ln(pitch.toDouble()) / ln(2.0)).roundToInt()

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                .background(Color(0xFF17141A))
                .clickable(remember { MutableInteractionSource() }, null) {}
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            Box(Modifier.fillMaxWidth().padding(top = 10.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(38.dp, 5.dp).background(Color.White.copy(alpha = 0.3f), CircleShape))
            }
            Text(song.title, style = RowTitle.copy(fontSize = 20.sp), color = Color.White, modifier = Modifier.padding(start = 20.dp, top = 14.dp))
            Text(song.artist, style = RowSub, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(start = 20.dp))

            Text("SLEEP TIMER", style = Label, color = Color.White.copy(alpha = 0.5f), modifier = Modifier.padding(start = 20.dp, top = 20.dp))
            if (timer.active) {
                Text(
                    if (timer.waitingForSongEnd) "Stops when this song ends"
                    else "Stops in " + formatTime(timer.endsAt - now) + if (timer.finishSong) " · then finishes the song" else "",
                    style = RowSub, color = Palette.Accent, modifier = Modifier.padding(start = 20.dp, top = 4.dp),
                )
            }
            val selected = when {
                !timer.active -> 0
                timer.waitingForSongEnd -> -1
                else -> null
            }
            ChipRow(
                listOf(0 to "Off", 15 to "15 min", 30 to "30 min", 45 to "45 min", 60 to "1 hour", 90 to "90 min", -1 to "End of song"),
                selected,
                { v ->
                    when (v) {
                        0 -> SleepTimer.cancel()
                        -1 -> SleepTimer.endOfSong()
                        else -> SleepTimer.start(v, finishSong)
                    }
                },
            )
            SwitchRow("Finish the song first", "Don't cut a song off in the middle", null, finishSong) {
                finishSong = it
                if (timer.endsAt > 0) SleepTimer.start(((timer.endsAt - System.currentTimeMillis()) / 60_000).toInt().coerceAtLeast(1), it)
            }

            Text("REPEAT THIS SONG", style = Label, color = Color.White.copy(alpha = 0.5f), modifier = Modifier.padding(start = 20.dp, top = 12.dp))
            val playsLeft = if (repeat.songId == song.id) repeat.timesLeft else 0
            if (playsLeft > 0) Text("$playsLeft more time${if (playsLeft == 1) "" else "s"} after this", style = RowSub, color = Palette.Accent, modifier = Modifier.padding(start = 20.dp, top = 4.dp))
            ChipRow(
                listOf(0 to "Off", 2 to "2×", 3 to "3×", 5 to "5×", 10 to "10×"),
                if (playsLeft == 0) 0 else null,
                { n -> if (n == 0) com.aurora.player.data.RepeatState.reset() else com.aurora.player.data.RepeatState.repeatSong(song.id, n - 1) },
            )

            Text("LOOP A PART (A → B)", style = Label, color = Color.White.copy(alpha = 0.5f), modifier = Modifier.padding(start = 20.dp, top = 12.dp))
            Text(
                when {
                    repeat.loopA != null && repeat.loopB != null -> "Looping ${formatTime(repeat.loopA!!)} → ${formatTime(repeat.loopB!!)}"
                    repeat.loopA != null -> "A set at ${formatTime(repeat.loopA!!)} — now tap B where the loop should end"
                    else -> "Tap A where the part starts, B where it ends — great for solos"
                },
                style = RowSub, color = if (repeat.loopB != null) Palette.Accent else Color.White.copy(alpha = 0.6f),
                modifier = Modifier.padding(start = 20.dp, top = 4.dp, end = 20.dp),
            )
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("A  ${if (repeat.loopA != null) formatTime(repeat.loopA!!) else "start"}") { com.aurora.player.data.RepeatState.setA(positionMs()) }
                Pill("B  ${if (repeat.loopB != null) formatTime(repeat.loopB!!) else "end"}") { com.aurora.player.data.RepeatState.setB(positionMs()) }
                if (repeat.loopA != null) Pill("Clear") { com.aurora.player.data.RepeatState.clearLoop() }
            }

            Text("SPEED", style = Label, color = Color.White.copy(alpha = 0.5f), modifier = Modifier.padding(start = 20.dp, top = 12.dp))
            ChipRow(listOf(0.5f, 0.75f, 0.9f, 1f, 1.1f, 1.25f, 1.5f, 2f).map { it to "${it}×".replace(".0×", "×") }, speed, Settings::setSpeed)

            Text("PITCH", style = Label, color = Color.White.copy(alpha = 0.5f), modifier = Modifier.padding(start = 20.dp, top = 12.dp))
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                PressIcon(Icons.Rounded.Remove, { Settings.setPitch(2.0.pow((semis - 1) / 12.0).toFloat()) }, contentDescription = "Lower pitch")
                Text(
                    if (semis == 0) "Original" else "%+d semitone%s".format(semis, if (kotlin.math.abs(semis) == 1) "" else "s"),
                    style = TextStyle(fontFamily = Mono, fontSize = 15.sp), color = Color.White,
                    modifier = Modifier.width(150.dp).clickable { Settings.setPitch(1f) },
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                PressIcon(Icons.Rounded.Add, { Settings.setPitch(2.0.pow((semis + 1) / 12.0).toFloat()) }, contentDescription = "Raise pitch")
            }

            Spacer(Modifier.height(8.dp))
            SettingRow("Add to Favorites", null, Icons.Rounded.Favorite, onClick = onFavorite, trailing = null)
            val linked = links[song.id]?.let { id -> allSongs.firstOrNull { it.id == id } }
            SettingRow(
                if (linked == null) "Link next song" else "Always followed by: ${linked.title}",
                if (linked == null) "Pick a song that always plays right after this one, even on shuffle" else "Tap to change",
                Icons.Rounded.Link, onClick = { picking = true },
                trailing = if (linked != null) ({
                    PressIcon(Icons.Rounded.LinkOff, { Settings.setLink(song.id, null) }, size = 40.dp, iconSize = 20.dp, contentDescription = "Remove link")
                }) else null,
            )
            SettingRow("Edit song info", "Fix the title, artist or album", Icons.Rounded.Edit, onClick = onEditInfo, trailing = null)
            SettingRow("Find cover online", "Search the iTunes catalogue for this album", Icons.Rounded.Image, onClick = onFindCover, trailing = null)
            SettingRow("Equalizer", null, Icons.Rounded.Equalizer, onClick = onEqualizer, trailing = null)
            SettingRow(
                "Delete from phone",
                if (android.os.Build.VERSION.SDK_INT >= 30) "Moves the file to the trash (restorable for 30 days)" else "Removes the file",
                Icons.Rounded.DeleteOutline, onClick = onDelete, trailing = null,
            )
        }
    }
}

@Composable
private fun SongPicker(songs: List<Song>, exclude: Long, onPick: (Song) -> Unit, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val list = remember(songs, q) {
        val t = q.trim().lowercase()
        songs.filter { it.id != exclude && (t.isEmpty() || it.title.lowercase().contains(t) || it.artist.lowercase().contains(t)) }.take(200)
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 560.dp).clip(RoundedCornerShape(28.dp))
                .background(Color(0xFF1A1718)).padding(18.dp)
        ) {
            Text("Play next, always", style = RowTitle.copy(fontSize = 20.sp), color = Color.White)
            Spacer(Modifier.height(10.dp))
            Field("Search", q) { q = it }
            Spacer(Modifier.height(8.dp))
            androidx.compose.foundation.lazy.LazyColumn {
                items(list.size) { i ->
                    val s = list[i]
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPick(s) }.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        com.aurora.player.ui.Artwork(s, Modifier.size(40.dp), RoundedCornerShape(8.dp))
                        Column(Modifier.padding(start = 10.dp)) {
                            Text(s.title, style = RowTitle.copy(fontSize = 15.sp), color = Color.White, maxLines = 1)
                            Text(s.artist, style = RowSub, color = Color.White.copy(alpha = 0.6f), maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EditInfoDialog(song: Song, original: TagEdit?, onSave: (TagEdit?) -> Unit, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(song.title) }
    var artist by remember { mutableStateOf(song.artist) }
    var album by remember { mutableStateOf(song.album) }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0xFF1A1718))
                .padding(22.dp)
        ) {
            Text("Edit song info", style = RowTitle.copy(fontSize = 22.sp), color = Color.White)
            Text("Saved in Aurora — your audio file isn't changed.", style = RowSub, color = Color.White.copy(alpha = 0.55f))
            Spacer(Modifier.height(14.dp))
            Field("Title", title) { title = it }
            Field("Artist (use , or feat. for several)", artist) { artist = it }
            Field("Album", album) { album = it }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill("Save") {
                    onSave(TagEdit(title.trim().ifEmpty { null }, artist.trim().ifEmpty { null }, album.trim().ifEmpty { null }))
                }
                if (original != null) Pill("Reset") { onSave(null) }
                Pill("Cancel", onDismiss)
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    Text(label.uppercase(), style = Label, color = Color.White.copy(alpha = 0.5f), modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = TextStyle(fontFamily = Inter, fontSize = 17.sp, color = Color.White),
        cursorBrush = SolidColor(Palette.Accent),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    )
}
