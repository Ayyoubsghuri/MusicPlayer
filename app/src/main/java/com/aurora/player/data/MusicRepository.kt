package com.aurora.player.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val year: Int,
    val track: Int,
    val mimeType: String,
    val path: String?,
    val dateAdded: Long,
    /** Cover downloaded/chosen in the app (file uri), used instead of the embedded artwork. */
    val customArt: String? = null,
    val sizeBytes: Long = 0,
    /** bits per second from MediaStore (0 if unknown) */
    val bitrate: Int = 0,
) {
    val lossless: Boolean
        get() = mimeType.contains("flac") || mimeType.contains("wav") || mimeType.contains("aiff") ||
            mimeType.contains("alac") || path?.lowercase()?.let { it.endsWith(".flac") || it.endsWith(".wav") || it.endsWith(".aiff") } == true

    /** kbps, from MediaStore or estimated from file size. */
    val kbps: Int
        get() = if (bitrate > 0) bitrate / 1000
        else if (durationMs > 0 && sizeBytes > 0) (sizeBytes * 8 / durationMs).toInt() else 0

    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
    val artworkUri: Uri get() = customArt?.let { Uri.parse(it) } ?: ContentUris.withAppendedId(ALBUM_ART, albumId)
    val folder: String get() = path?.substringBeforeLast('/', "")?.ifEmpty { null } ?: "Unknown folder"

    /** "A feat. B", "A, B", "A & B", "A x B" → [A, B] */
    val artists: List<String>
        get() = artist.split(ARTIST_SPLIT).map { it.trim() }.filter { it.isNotEmpty() }.distinct().ifEmpty { listOf(artist) }

    /** Short format label for the card chips, e.g. "FLAC", "MP3". */
    val format: String
        get() = when {
            mimeType.contains("flac") -> "FLAC"
            mimeType.contains("mpeg") || mimeType.contains("mp3") -> "MP3"
            mimeType.contains("mp4") || mimeType.contains("m4a") || mimeType.contains("aac") -> "AAC"
            mimeType.contains("ogg") || mimeType.contains("opus") -> "OGG"
            mimeType.contains("wav") -> "WAV"
            else -> path?.substringAfterLast('.', "")?.uppercase()?.take(4)?.ifBlank { null } ?: "AUDIO"
        }

    companion object {
        val ALBUM_ART: Uri = Uri.parse("content://media/external/audio/albumart")
        private val ARTIST_SPLIT = Regex("\\s*(?:,|;|/| & | x | X |\\bfeat\\.?|\\bft\\.?|\\bfeaturing\\b)\\s*", RegexOption.IGNORE_CASE)
    }
}

/** A group of songs shown as one card in the Albums / Artists decks. */
data class SongGroup(
    val key: String,
    val title: String,
    val subtitle: String,
    val year: Int,
    val songs: List<Song>,
) {
    val cover: Song get() = songs.first()
    val durationMs: Long get() = songs.sumOf { it.durationMs }
}

object MusicRepository {

    suspend fun loadSongs(context: Context): List<Song> = withContext(Dispatchers.IO) {
        val collection = if (Build.VERSION.SDK_INT >= 29)
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.MIME_TYPE,
            @Suppress("DEPRECATION") MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.SIZE,
        ) + (if (Build.VERSION.SDK_INT >= 30) arrayOf(MediaStore.Audio.Media.BITRATE) else emptyArray())
        val minMs = Settings.minDurationSec.value * 1000L
        val selection = "${MediaStore.Audio.Media.DURATION} >= $minMs AND (${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} >= 600000)"
        val songs = ArrayList<Song>()
        context.contentResolver.query(collection, projection, selection, null, null)?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val iAlbum = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val iAlbumId = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val iYear = c.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            val iTrack = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val iMime = c.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
            @Suppress("DEPRECATION")
            val iData = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val iAdded = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val iSize = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val iBitrate = if (Build.VERSION.SDK_INT >= 30) c.getColumnIndex(MediaStore.Audio.Media.BITRATE) else -1
            while (c.moveToNext()) {
                val artist = c.getString(iArtist).orEmpty()
                songs += Song(
                    id = c.getLong(iId),
                    title = c.getString(iTitle).orEmpty().ifBlank { "Unknown" },
                    artist = if (artist.isBlank() || artist == "<unknown>") "Unknown artist" else artist,
                    album = c.getString(iAlbum).orEmpty().ifBlank { "Unknown album" },
                    albumId = c.getLong(iAlbumId),
                    durationMs = c.getLong(iDur),
                    year = c.getInt(iYear),
                    track = c.getInt(iTrack) % 1000,
                    mimeType = c.getString(iMime).orEmpty(),
                    path = c.getString(iData),
                    dateAdded = c.getLong(iAdded),
                    sizeBytes = c.getLong(iSize),
                    bitrate = if (iBitrate >= 0) c.getInt(iBitrate) else 0,
                )
            }
        }
        val hideVoice = Settings.hideVoiceNotes.value
        songs
            .filter { !hideVoice || !isVoiceNote(it.path) }
            .map { Overrides.apply(it) }
            .sortedBy { it.title.lowercase() }
    }

    private val voiceDirs = listOf("/whatsapp/", "/recordings/", "/call", "/voice recorder/", "/voicerecorder/", "/telegram audio/", "/sound recorder/", "/notifications/", "/ringtones/", "/alarms/")
    private fun isVoiceNote(path: String?): Boolean {
        val p = path?.lowercase() ?: return false
        return voiceDirs.any { p.contains(it) } || p.contains("/ptt-") || p.endsWith(".opus") && p.contains("whatsapp")
    }

    fun albums(songs: List<Song>): List<SongGroup> =
        songs.groupBy { it.albumId }.values.map { list ->
            val sorted = list.sortedBy { it.track }
            SongGroup(
                key = "album:${sorted.first().albumId}",
                title = sorted.first().album,
                subtitle = sorted.groupingBy { it.artist }.eachCount().maxBy { it.value }.key,
                year = sorted.maxOf { it.year },
                songs = sorted,
            )
        }.sortedBy { it.title.lowercase() }

    fun artists(songs: List<Song>): List<SongGroup> =
        songs.flatMap { s -> s.artists.map { it to s } }
            .groupBy({ it.first.lowercase() }, { it })
            .map { (_, pairs) -> pairs.first().first to pairs.map { it.second }.distinctBy { it.id } }
            .map { (artist, list) ->
            val albums = list.map { it.albumId }.distinct().size
            SongGroup(
                key = "artist:$artist",
                title = artist,
                subtitle = "$albums album${if (albums == 1) "" else "s"} · ${list.size} song${if (list.size == 1) "" else "s"}",
                year = list.maxOf { it.year },
                songs = list.sortedWith(compareBy({ it.album.lowercase() }, { it.track })),
            )
        }.sortedBy { it.title.lowercase() }

    fun folders(songs: List<Song>): List<SongGroup> =
        songs.groupBy { it.folder }.map { (folder, list) ->
            SongGroup(
                key = "folder:$folder",
                title = folder.substringAfterLast('/').ifEmpty { folder },
                subtitle = folder.removePrefix("/storage/emulated/0"),
                year = 0,
                songs = list.sortedWith(compareBy({ it.album.lowercase() }, { it.track }, { it.title.lowercase() })),
            )
        }.sortedBy { it.title.lowercase() }

    /** Same song stored twice: same normalised title + artist and length within 3 seconds. */
    fun duplicates(songs: List<Song>): List<Song> = duplicateGroups(songs).flatten()

    /** Groups of copies of the same recording (same normalised title + main artist, length within 3 s). */
    fun duplicateGroups(songs: List<Song>): List<List<Song>> {
        fun norm(s: String) = s.lowercase().replace(Regex("\\(.*?\\)|\\[.*?]"), "").replace(Regex("[^\\p{L}\\p{N}]"), "")
        return songs.groupBy { norm(it.title) + "|" + norm(it.artists.first()) }.values
            .filter { it.size > 1 }
            .flatMap { group ->
                // split by length so a live version / remix of the same name isn't treated as a copy
                val out = ArrayList<MutableList<Song>>()
                group.sortedBy { it.durationMs }.forEach { s ->
                    val g = out.lastOrNull()
                    if (g != null && s.durationMs - g.last().durationMs < 3000) g += s else out += mutableListOf(s)
                }
                out.filter { it.size > 1 }
            }
    }

    /** Auto-updating playlists built from listening history. */
    fun smartLists(songs: List<Song>, stats: StatsSnapshot): List<SongGroup> {
        val st = stats.songs
        val lists = ArrayList<SongGroup>()
        fun add(key: String, title: String, subtitle: String, list: List<Song>) {
            if (list.isNotEmpty()) lists += SongGroup("smart:$key", title, subtitle, 0, list)
        }
        add("most", "Most played", "Your heavy rotation",
            songs.filter { (st[it.id]?.plays ?: 0) > 0 }.sortedByDescending { st[it.id]?.plays ?: 0 }.take(50))
        add("recent", "Recently added", "New in your library", songs.sortedByDescending { it.dateAdded }.take(50))
        add("lastplayed", "Recently played", "Pick up where you were",
            songs.filter { (st[it.id]?.lastPlayed ?: 0) > 0 }.sortedByDescending { st[it.id]?.lastPlayed ?: 0 }.take(50))
        add("never", "Never played", "Songs waiting for you", songs.filter { (st[it.id]?.plays ?: 0) == 0 }.shuffled().take(100))
        add("skipped", "Often skipped", "Maybe time to delete?",
            songs.filter { (st[it.id]?.skips ?: 0) >= 3 && (st[it.id]?.skips ?: 0) > (st[it.id]?.plays ?: 0) }.sortedByDescending { st[it.id]?.skips ?: 0 })
        add("long", "Long listens", "Mixes, podcasts & audiobooks — resume where you stopped",
            songs.filter { it.durationMs >= LONG_TRACK_MS })
        add("dupes", "Duplicates", "Same song stored more than once", duplicates(songs))
        stats.playlists.forEach { (name, ids) ->
            val byId = songs.associateBy { it.id }
            add("user:$name", name, "Playlist", ids.mapNotNull { byId[it] })
        }
        return lists
    }

    const val LONG_TRACK_MS = 20 * 60_000L
}

fun formatTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0) / 1000).toInt()
    return "%d:%02d".format(total / 60, total % 60)
}

fun formatLongDuration(ms: Long): String {
    val minutes = ms / 60000
    return if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"
}
