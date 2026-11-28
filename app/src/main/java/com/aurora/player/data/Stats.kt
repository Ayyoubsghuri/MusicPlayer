package com.aurora.player.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

data class SongStats(
    val plays: Int = 0,
    val skips: Int = 0,
    val listenMs: Long = 0,
    val lastPlayed: Long = 0,
)

data class StatsSnapshot(
    val songs: Map<Long, SongStats> = emptyMap(),
    /** epoch-day -> ms listened that day */
    val daily: Map<Long, Long> = emptyMap(),
    /** hour of day (0..23) -> ms listened */
    val hourly: LongArray = LongArray(24),
    val playlists: Map<String, List<Long>> = emptyMap(),
) {
    val totalMs: Long get() = daily.values.sum()
}

/** Local listening history (play counts, skips, time per day/hour). Never leaves the device unless exported. */
object Stats {
    private lateinit var file: File
    private val _state = MutableStateFlow(StatsSnapshot())
    val state: StateFlow<StatsSnapshot> = _state.asStateFlow()
    private var dirty = false

    fun init(context: Context) {
        if (::file.isInitialized) return
        file = File(context.filesDir, "stats.json")
        runCatching { if (file.exists()) _state.value = fromJson(JSONObject(file.readText())) }
    }

    @Synchronized
    fun addListening(songId: Long, ms: Long) {
        if (ms <= 0) return
        val s = _state.value
        val now = LocalDateTime.now()
        val day = LocalDate.now().toEpochDay()
        val cur = s.songs[songId] ?: SongStats()
        val hourly = s.hourly.copyOf().also { it[now.hour] += ms }
        _state.value = s.copy(
            songs = s.songs + (songId to cur.copy(listenMs = cur.listenMs + ms, lastPlayed = System.currentTimeMillis())),
            daily = s.daily + (day to (s.daily[day] ?: 0L) + ms),
            hourly = hourly,
        )
        dirty = true
    }

    @Synchronized
    fun countPlay(songId: Long) = update(songId) { it.copy(plays = it.plays + 1, lastPlayed = System.currentTimeMillis()) }

    @Synchronized
    fun countSkip(songId: Long) = update(songId) { it.copy(skips = it.skips + 1) }

    private fun update(id: Long, f: (SongStats) -> SongStats) {
        val s = _state.value
        _state.value = s.copy(songs = s.songs + (id to f(s.songs[id] ?: SongStats())))
        dirty = true
    }

    @Synchronized
    fun addToPlaylist(name: String, songId: Long) {
        val s = _state.value
        val list = s.playlists[name].orEmpty()
        if (songId in list) return
        _state.value = s.copy(playlists = s.playlists + (name to list + songId))
        dirty = true
        flush()
    }

    @Synchronized
    fun toggleFavorite(songId: Long): Boolean {
        val s = _state.value
        val list = s.playlists["Favorites"].orEmpty()
        val liked = songId !in list
        _state.value = s.copy(playlists = s.playlists + ("Favorites" to if (liked) list + songId else list - songId))
        dirty = true
        flush()
        return liked
    }

    @Synchronized
    fun flush() {
        if (!dirty || !::file.isInitialized) return
        runCatching {
            val tmp = File(file.parentFile, "stats.json.tmp")
            tmp.writeText(toJson(_state.value).toString())
            tmp.renameTo(file)
            dirty = false
        }
    }

    /** Listening streak in days, ending today (or yesterday). */
    fun streak(snapshot: StatsSnapshot): Int {
        var day = LocalDate.now().toEpochDay()
        if ((snapshot.daily[day] ?: 0) < 60_000) day -= 1
        var n = 0
        while ((snapshot.daily[day] ?: 0) >= 60_000) { n++; day-- }
        return n
    }

    // ---- backup ----
    fun exportJson(): String = toJson(_state.value).put("version", 1).toString(2)

    @Synchronized
    fun importJson(text: String): Boolean = runCatching {
        val incoming = fromJson(JSONObject(text))
        val s = _state.value
        // merge: keep the larger numbers so importing twice doesn't double count
        val merged = (s.songs.keys + incoming.songs.keys).associateWith { id ->
            val a = s.songs[id] ?: SongStats()
            val b = incoming.songs[id] ?: SongStats()
            SongStats(maxOf(a.plays, b.plays), maxOf(a.skips, b.skips), maxOf(a.listenMs, b.listenMs), maxOf(a.lastPlayed, b.lastPlayed))
        }
        val daily = (s.daily.keys + incoming.daily.keys).associateWith { maxOf(s.daily[it] ?: 0, incoming.daily[it] ?: 0) }
        val hourly = LongArray(24) { maxOf(s.hourly[it], incoming.hourly[it]) }
        _state.value = StatsSnapshot(merged, daily, hourly, s.playlists + incoming.playlists)
        dirty = true
        flush()
        true
    }.getOrDefault(false)

    private fun toJson(s: StatsSnapshot) = JSONObject().apply {
        put("songs", JSONObject().apply {
            s.songs.forEach { (id, st) ->
                put(id.toString(), JSONArray(listOf(st.plays, st.skips, st.listenMs, st.lastPlayed)))
            }
        })
        put("daily", JSONObject().apply { s.daily.forEach { (d, ms) -> put(d.toString(), ms) } })
        put("hourly", JSONArray(s.hourly.toList()))
        put("playlists", JSONObject().apply { s.playlists.forEach { (n, ids) -> put(n, JSONArray(ids)) } })
    }

    private fun fromJson(o: JSONObject): StatsSnapshot {
        val songs = HashMap<Long, SongStats>()
        o.optJSONObject("songs")?.let { js ->
            js.keys().forEach { k ->
                val a = js.getJSONArray(k)
                songs[k.toLong()] = SongStats(a.getInt(0), a.getInt(1), a.getLong(2), a.getLong(3))
            }
        }
        val daily = HashMap<Long, Long>()
        o.optJSONObject("daily")?.let { js -> js.keys().forEach { daily[it.toLong()] = js.getLong(it) } }
        val hourly = LongArray(24)
        o.optJSONArray("hourly")?.let { a -> for (i in 0 until minOf(24, a.length())) hourly[i] = a.getLong(i) }
        val playlists = HashMap<String, List<Long>>()
        o.optJSONObject("playlists")?.let { js ->
            js.keys().forEach { k -> val a = js.getJSONArray(k); playlists[k] = (0 until a.length()).map { a.getLong(it) } }
        }
        return StatsSnapshot(songs, daily, hourly, playlists)
    }
}
