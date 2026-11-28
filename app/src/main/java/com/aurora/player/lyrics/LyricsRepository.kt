package com.aurora.player.lyrics

import android.content.Context
import android.net.Uri
import com.aurora.player.data.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

sealed interface LyricsResult {
    data object Loading : LyricsResult
    data object NotFound : LyricsResult
    data class Found(val lyrics: Lyrics, val source: String) : LyricsResult
}

/**
 * Lyrics lookup order:
 *  1. lyrics the user imported or that were cached before
 *  2. a `.lrc` file sitting next to the audio file
 *  3. LRCLIB (free, open lyrics database — https://lrclib.net), cached afterwards
 */
class LyricsRepository(private val context: Context) {

    private val dir get() = File(context.filesDir, "lyrics").apply { mkdirs() }
    private fun cacheFile(song: Song) = File(dir, "${song.id}.lrc")
    private fun missFile(song: Song) = File(dir, "${song.id}.miss")

    suspend fun load(song: Song, allowNetwork: Boolean = true): LyricsResult = withContext(Dispatchers.IO) {
        cacheFile(song).takeIf { it.exists() }?.readText()?.let { txt ->
            LrcParser.parse(txt, song.durationMs)?.let { return@withContext LyricsResult.Found(it, "Saved") }
        }
        sidecar(song)?.let { txt ->
            LrcParser.parse(txt, song.durationMs)?.let { return@withContext LyricsResult.Found(it, "Local file") }
        }
        val miss = missFile(song)
        if (!allowNetwork || (miss.exists() && System.currentTimeMillis() - miss.lastModified() < 3 * 86_400_000L)) {
            return@withContext LyricsResult.NotFound
        }
        val fetched = runCatching { fetchLrclib(song) }.getOrNull()
        if (fetched != null) {
            LrcParser.parse(fetched, song.durationMs)?.let {
                cacheFile(song).writeText(fetched)
                miss.delete()
                return@withContext LyricsResult.Found(it, "LRCLIB")
            }
        }
        runCatching { miss.writeText("") ; miss.setLastModified(System.currentTimeMillis()) }
        LyricsResult.NotFound
    }

    /** Lyrics available without the internet (saved/imported/fetched before, or a .lrc next to the file). */
    fun hasLocalLyrics(song: Song): Boolean = cacheFile(song).exists() || sidecar(song) != null

    suspend fun import(song: Song, uri: Uri): LyricsResult = withContext(Dispatchers.IO) {
        val txt = context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
            ?: return@withContext LyricsResult.NotFound
        val parsed = LrcParser.parse(txt, song.durationMs) ?: return@withContext LyricsResult.NotFound
        cacheFile(song).writeText(txt)
        missFile(song).delete()
        LyricsResult.Found(parsed, "Imported")
    }

    suspend fun retry(song: Song): LyricsResult {
        missFile(song).delete()
        return load(song)
    }

    private fun sidecar(song: Song): String? {
        val path = song.path ?: return null
        val base = path.substringBeforeLast('.')
        return listOf("$base.lrc", "$base.LRC", "$base.txt").firstNotNullOfOrNull { p ->
            runCatching { File(p).takeIf { it.canRead() }?.readText() }.getOrNull()
        }
    }

    private fun fetchLrclib(song: Song): String? {
        val knownArtist = song.artist != "Unknown artist"
        if (knownArtist) {
            val q = buildString {
                append("track_name=").append(enc(song.title))
                append("&artist_name=").append(enc(song.artist))
                if (song.album != "Unknown album") append("&album_name=").append(enc(song.album))
                if (song.durationMs > 0) append("&duration=").append(song.durationMs / 1000)
            }
            httpGet("https://lrclib.net/api/get?$q")?.let { body ->
                pick(JSONObject(body))?.let { return it }
            }
        }
        val search = if (knownArtist) "track_name=${enc(song.title)}&artist_name=${enc(song.artist)}"
        else "q=${enc(song.title)}"
        val arr = httpGet("https://lrclib.net/api/search?$search")?.let { JSONArray(it) } ?: return null
        // Prefer a synced result whose duration matches ours.
        var best: String? = null
        var bestScore = Long.MAX_VALUE
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val lrc = pick(o) ?: continue
            val synced = !o.optString("syncedLyrics").isNullOrBlank() && o.optString("syncedLyrics") != "null"
            val diff = kotlin.math.abs(o.optDouble("duration", 0.0) * 1000 - song.durationMs).toLong()
            val score = diff + if (synced) 0 else 60_000
            if (score < bestScore) { bestScore = score; best = lrc }
        }
        return best
    }

    private fun pick(o: JSONObject): String? {
        val synced = o.optString("syncedLyrics", "")
        if (synced.isNotBlank() && synced != "null") return synced
        val plain = o.optString("plainLyrics", "")
        if (plain.isNotBlank() && plain != "null") return plain
        return null
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun httpGet(url: String): String? {
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 8000
            conn.readTimeout = 10000
            conn.setRequestProperty("User-Agent", "AuroraMusicPlayer/1.0 (Android)")
            if (conn.responseCode == 200) conn.inputStream.use { it.readBytes().decodeToString() } else null
        } finally {
            conn.disconnect()
        }
    }
}
