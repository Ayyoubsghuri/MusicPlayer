package com.aurora.player

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aurora.player.data.MusicRepository
import com.aurora.player.data.Overrides
import com.aurora.player.data.Settings
import com.aurora.player.data.SongDeleter
import com.aurora.player.data.Stats
import com.aurora.player.data.TagEdit
import com.aurora.player.playback.toMediaItem
import com.aurora.player.data.Song
import com.aurora.player.lyrics.LyricsRepository
import com.aurora.player.lyrics.LyricsResult
import com.aurora.player.playback.PlayerConnection
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DuplicateGroup(val songs: List<Song>, val keep: Long, val withLyrics: Set<Long>)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    val player = PlayerConnection(app, viewModelScope)
    private val lyricsRepo = LyricsRepository(app)

    /** Player style: false = floating card over the wavy blurred backdrop, true = card fills the screen. */
    val expandedCard: StateFlow<Boolean> = Settings.expandedCard
    fun setExpandedCard(value: Boolean) = Settings.setExpandedCard(value)

    val stats = Stats.state

    private val _coverProgress = MutableStateFlow<String?>(null)
    /** Status text while "fetch missing covers" runs. */
    val coverProgress: StateFlow<String?> = _coverProgress.asStateFlow()

    private val _openPlayer = MutableStateFlow(0)
    /** Bumped when something outside (widget tap) asks to show the full player. */
    val openPlayer: StateFlow<Int> = _openPlayer.asStateFlow()
    fun requestOpenPlayer() { _openPlayer.value++ }

    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()
    fun toastShown() { _toast.value = null }

    private val _songs = MutableStateFlow<List<Song>>(emptyList())
    val songs: StateFlow<List<Song>> = _songs.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    val currentSong: StateFlow<Song?> = combine(player.state, _songs) { st, list ->
        st.currentId?.let { id -> list.firstOrNull { it.id == id } }
    }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _lyrics = MutableStateFlow<LyricsResult>(LyricsResult.NotFound)
    val lyrics: StateFlow<LyricsResult> = _lyrics.asStateFlow()
    private var lyricsJob: Job? = null

    init {
        viewModelScope.launch {
            currentSong.map { it?.id }.distinctUntilChanged().collect { loadLyrics() }
        }
    }

    private var restored = false

    fun refreshLibrary() {
        viewModelScope.launch {
            _songs.value = runCatching { MusicRepository.loadSongs(getApplication()) }.getOrDefault(emptyList())
            _loaded.value = true
            restoreQueueOnce()
        }
    }

    /** On a fresh start, bring back the last queue (paused) so the mini player is ready. */
    private suspend fun restoreQueueOnce() {
        if (restored) return
        var tries = 0
        while (player.controller == null && tries++ < 40) kotlinx.coroutines.delay(50)
        val c = player.controller ?: return
        restored = true
        if (c.mediaItemCount > 0) return
        val (ids, index, pos) = Settings.savedQueue() ?: return
        val byId = _songs.value.associateBy { it.id }
        val list = ids.mapNotNull { byId[it] }
        if (list.isEmpty()) return
        c.setMediaItems(list.map { it.toMediaItem() }, index.coerceIn(0, list.size - 1), pos)
        c.prepare()
    }

    // ---- song info & covers ----
    fun editInfo(song: Song, edit: TagEdit?) {
        Overrides.setEdit(song.id, edit)
        refreshLibrary()
    }

    fun findCover(song: Song) {
        viewModelScope.launch {
            val ok = Overrides.fetchCover(song.artist, song.album, song.albumId)
            _toast.value = if (ok) "Cover updated" else "No cover found"
            if (ok) refreshLibrary()
        }
    }

    fun removeCover(song: Song) {
        Overrides.removeCover(song.albumId)
        refreshLibrary()
    }

    fun fetchMissingCovers() {
        if (_coverProgress.value != null) return
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val albums = MusicRepository.albums(_songs.value).filter { it.cover.customArt == null }
            var found = 0
            _coverProgress.value = "Checking ${albums.size} albums…"
            val missing = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                albums.filter { !Overrides.hasSystemArt(ctx, it.cover.albumId) }
            }
            missing.forEachIndexed { i, g ->
                _coverProgress.value = "Searching ${i + 1} / ${missing.size}"
                if (Overrides.fetchCover(g.subtitle, g.title, g.cover.albumId)) found++
            }
            _coverProgress.value = null
            _toast.value = if (missing.isEmpty()) "Every album already has a cover" else "Found $found of ${missing.size} missing covers"
            refreshLibrary()
        }
    }

    // ---- backup ----
    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            val ok = runCatching {
                val json = org.json.JSONObject()
                    .put("app", "aurora").put("version", 1)
                    .put("stats", org.json.JSONObject(Stats.exportJson()))
                    .put("edits", org.json.JSONObject(Overrides.exportJson()))
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(json.toString(2).toByteArray()) }
                }
            }.isSuccess
            _toast.value = if (ok) "Backup saved" else "Couldn't save backup"
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            val ok = runCatching {
                val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
                } ?: error("empty")
                val o = org.json.JSONObject(text)
                o.optJSONObject("stats")?.let { Stats.importJson(it.toString()) }
                o.optJSONObject("edits")?.let { Overrides.importJson(it.toString()) }
                true
            }.getOrDefault(false)
            _toast.value = if (ok) "Backup restored" else "That file isn't an Aurora backup"
            if (ok) refreshLibrary()
        }
    }

    // ---- deleting ----
    private val _deleteRequest = MutableStateFlow<SongDeleter.Result.NeedsConfirmation?>(null)
    /** A system confirmation dialog the UI should launch. */
    val deleteRequest: StateFlow<SongDeleter.Result.NeedsConfirmation?> = _deleteRequest.asStateFlow()

    fun delete(songs: List<Song>) {
        when (val r = SongDeleter.request(getApplication(), songs)) {
            is SongDeleter.Result.NeedsConfirmation -> _deleteRequest.value = r
            is SongDeleter.Result.Done -> afterDelete(songs, r.count)
            SongDeleter.Result.Failed -> _toast.value = "Couldn't delete"
        }
    }

    fun onDeleteDialogResult(ok: Boolean) {
        val req = _deleteRequest.value ?: return
        _deleteRequest.value = null
        if (!ok) return
        afterDelete(req.songs, SongDeleter.finishAfterConfirmation(getApplication(), req.songs))
    }

    private val _deleted = MutableStateFlow(0)
    /** Bumped after songs were actually deleted, so open screens can close. */
    val deleted: StateFlow<Int> = _deleted.asStateFlow()

    private fun afterDelete(songs: List<Song>, count: Int) {
        if (count > 0) _deleted.value++
        val ids = songs.map { it.id }.toSet()
        player.controller?.let { c ->
            for (i in c.mediaItemCount - 1 downTo 0) {
                if (c.getMediaItemAt(i).mediaId.toLongOrNull() in ids) c.removeMediaItem(i)
            }
        }
        _songs.value = _songs.value.filterNot { it.id in ids }
        _toast.value = when {
            count == 0 -> "Nothing was deleted"
            android.os.Build.VERSION.SDK_INT >= 30 -> "Moved $count song${if (count == 1) "" else "s"} to trash"
            else -> "Deleted $count song${if (count == 1) "" else "s"}"
        }
        viewModelScope.launch { kotlinx.coroutines.delay(600); refreshLibrary() }
    }

    /** Duplicate groups with the copy to keep: has lyrics first, then lossless, then highest bitrate, then biggest file. */
    suspend fun duplicateReport(): List<DuplicateGroup> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val playCounts = Stats.state.value.songs
        MusicRepository.duplicateGroups(_songs.value).map { group ->
            val lyrics = group.filter { lyricsRepo.hasLocalLyrics(it) }.map { it.id }.toSet()
            val ranked = group.sortedWith(
                compareByDescending<Song> { it.id in lyrics }
                    .thenByDescending { it.lossless }
                    .thenByDescending { it.kbps }
                    .thenByDescending { it.sizeBytes }
                    .thenByDescending { playCounts[it.id]?.plays ?: 0 }
            )
            DuplicateGroup(ranked, keep = ranked.first().id, withLyrics = lyrics)
        }
    }

    fun addToPlaylist(name: String, song: Song) {
        Stats.addToPlaylist(name, song.id)
        _toast.value = "Added to $name"
    }

    private fun loadLyrics(retry: Boolean = false) {
        val song = currentSong.value ?: run { _lyrics.value = LyricsResult.NotFound; return }
        lyricsJob?.cancel()
        _lyrics.value = LyricsResult.Loading
        lyricsJob = viewModelScope.launch {
            val res = safely { if (retry) lyricsRepo.retry(song) else lyricsRepo.load(song) }
            _lyrics.value = res
            translateIfWanted(song, res)
        }
    }

    private val _translating = MutableStateFlow(false)
    /** True while a translation (or its first-time language download) runs. */
    val translating: StateFlow<Boolean> = _translating.asStateFlow()

    private suspend fun translateIfWanted(song: Song, res: LyricsResult) {
        val found = res as? LyricsResult.Found ?: return
        if (!Settings.autoTranslate.value || !found.lyrics.synced) return
        if (found.lyrics.lines.any { it.translation != null }) return // file already has translations
        _translating.value = true
        val r = try {
            com.aurora.player.lyrics.LyricTranslator.translate(getApplication(), song.id, found.lyrics, Settings.translateTo.value)
        } finally { _translating.value = false }
        when (r) {
            is com.aurora.player.lyrics.LyricTranslator.Result.Done ->
                if (currentSong.value?.id == song.id) _lyrics.value = found.copy(lyrics = r.lyrics)
            com.aurora.player.lyrics.LyricTranslator.Result.Failed -> _toast.value = "Couldn't translate (check internet for the first download)"
            else -> Unit
        }
    }

    /** Re-run translation after the setting / language changed. */
    fun retranslate() {
        val song = currentSong.value ?: return
        loadLyrics()
    }

    private suspend fun safely(block: suspend () -> LyricsResult): LyricsResult = try {
        block()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        LyricsResult.NotFound
    }

    fun retryLyrics() = loadLyrics(retry = true)

    fun importLyrics(uri: Uri) {
        val song = currentSong.value ?: return
        viewModelScope.launch {
            _lyrics.value = safely { lyricsRepo.import(song, uri) }
        }
    }

    fun play(list: List<Song>, index: Int) = player.play(list, index)
    fun shuffle(list: List<Song>) {
        if (list.isEmpty()) return
        player.play(list, list.indices.random(), shuffle = true)
    }

    override fun onCleared() {
        player.release()
        super.onCleared()
    }
}
