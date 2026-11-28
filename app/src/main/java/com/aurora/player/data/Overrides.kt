package com.aurora.player.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class TagEdit(val title: String?, val artist: String?, val album: String?)

/**
 * Song info edited inside the app, and covers downloaded for albums without artwork.
 * Edits are stored by Aurora (audio files are not rewritten), so they survive rescans.
 */
object Overrides {
    private lateinit var file: File
    private lateinit var coverDir: File
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()
    private val edits = HashMap<Long, TagEdit>()

    fun init(context: Context) {
        if (::file.isInitialized) return
        file = File(context.filesDir, "overrides.json")
        coverDir = File(context.filesDir, "covers").apply { mkdirs() }
        runCatching {
            val o = JSONObject(file.readText())
            o.keys().forEach { k ->
                val e = o.getJSONObject(k)
                edits[k.toLong()] = TagEdit(e.optString("t").ifEmpty { null }, e.optString("a").ifEmpty { null }, e.optString("l").ifEmpty { null })
            }
        }
    }

    fun edit(songId: Long): TagEdit? = edits[songId]

    @Synchronized
    fun setEdit(songId: Long, edit: TagEdit?) {
        if (edit == null || (edit.title == null && edit.artist == null && edit.album == null)) edits.remove(songId) else edits[songId] = edit
        val o = JSONObject()
        edits.forEach { (id, e) ->
            o.put(id.toString(), JSONObject().put("t", e.title ?: "").put("a", e.artist ?: "").put("l", e.album ?: ""))
        }
        runCatching { file.writeText(o.toString()) }
        _version.value++
    }

    fun coverFile(albumId: Long) = File(coverDir, "$albumId.jpg")

    fun customCover(albumId: Long): Uri? = coverFile(albumId).takeIf { it.exists() && it.length() > 0 }?.let { Uri.fromFile(it) }

    fun apply(song: Song): Song {
        val e = edits[song.id]
        val cover = customCover(song.albumId)?.toString()
        if (e == null && cover == null) return song
        return song.copy(
            title = e?.title ?: song.title,
            artist = e?.artist ?: song.artist,
            album = e?.album ?: song.album,
            customArt = cover,
        )
    }

    /** True when the system has no embedded artwork for this album. */
    fun hasSystemArt(context: Context, albumId: Long): Boolean = runCatching {
        context.contentResolver.openInputStream(android.content.ContentUris.withAppendedId(Song.ALBUM_ART, albumId))?.use { it.read() >= 0 } ?: false
    }.getOrDefault(false)

    /**
     * Looks the album up in the public iTunes Search API (no account needed) and saves a 600px cover.
     * Sends only the artist and album name.
     */
    suspend fun fetchCover(artist: String, album: String, albumId: Long): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val term = URLEncoder.encode("$artist $album".trim(), "UTF-8")
            val conn = URL("https://itunes.apple.com/search?term=$term&entity=album&limit=3").openConnection() as HttpURLConnection
            conn.connectTimeout = 8000; conn.readTimeout = 10000
            val body = conn.inputStream.use { it.readBytes().decodeToString() }
            conn.disconnect()
            val results = JSONObject(body).getJSONArray("results")
            if (results.length() == 0) return@runCatching false
            val art = results.getJSONObject(0).optString("artworkUrl100").ifEmpty { return@runCatching false }
                .replace("100x100bb", "600x600bb")
            val img = URL(art).openConnection() as HttpURLConnection
            img.connectTimeout = 8000; img.readTimeout = 15000
            val bytes = img.inputStream.use { it.readBytes() }
            img.disconnect()
            if (bytes.size < 1000) return@runCatching false
            coverFile(albumId).writeBytes(bytes)
            _version.value++
            true
        }.getOrDefault(false)
    }

    fun exportJson(): String = runCatching { file.readText() }.getOrDefault("{}")

    @Synchronized
    fun importJson(text: String) {
        val o = JSONObject(text)
        o.keys().forEach { k ->
            val e = o.getJSONObject(k)
            edits[k.toLong()] = TagEdit(e.optString("t").ifEmpty { null }, e.optString("a").ifEmpty { null }, e.optString("l").ifEmpty { null })
        }
        setEdit(-1, null) // persist + bump version
    }

    fun removeCover(albumId: Long) { coverFile(albumId).delete(); _version.value++ }
}
