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
) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
    val artworkUri: Uri get() = ContentUris.withAppendedId(ALBUM_ART, albumId)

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
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 20000"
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
                )
            }
        }
        songs.sortedBy { it.title.lowercase() }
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
        songs.groupBy { it.artist }.map { (artist, list) ->
            val albums = list.map { it.albumId }.distinct().size
            SongGroup(
                key = "artist:$artist",
                title = artist,
                subtitle = "$albums album${if (albums == 1) "" else "s"} · ${list.size} song${if (list.size == 1) "" else "s"}",
                year = list.maxOf { it.year },
                songs = list.sortedWith(compareBy({ it.album.lowercase() }, { it.track })),
            )
        }.sortedBy { it.title.lowercase() }
}

fun formatTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0) / 1000).toInt()
    return "%d:%02d".format(total / 60, total % 60)
}

fun formatLongDuration(ms: Long): String {
    val minutes = ms / 60000
    return if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"
}
