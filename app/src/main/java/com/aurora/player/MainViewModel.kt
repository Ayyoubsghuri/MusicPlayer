package com.aurora.player

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aurora.player.data.MusicRepository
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

class MainViewModel(app: Application) : AndroidViewModel(app) {

    val player = PlayerConnection(app, viewModelScope)
    private val lyricsRepo = LyricsRepository(app)

    private val prefs = app.getSharedPreferences("aurora", android.content.Context.MODE_PRIVATE)
    private val _expandedCard = MutableStateFlow(prefs.getBoolean("expanded_card", false))
    /** Player style: false = floating card over the wavy blurred backdrop, true = card fills the screen. */
    val expandedCard: StateFlow<Boolean> = _expandedCard.asStateFlow()

    fun setExpandedCard(value: Boolean) {
        _expandedCard.value = value
        prefs.edit().putBoolean("expanded_card", value).apply()
    }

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

    fun refreshLibrary() {
        viewModelScope.launch {
            _songs.value = runCatching { MusicRepository.loadSongs(getApplication()) }.getOrDefault(emptyList())
            _loaded.value = true
        }
    }

    private fun loadLyrics(retry: Boolean = false) {
        val song = currentSong.value ?: run { _lyrics.value = LyricsResult.NotFound; return }
        lyricsJob?.cancel()
        _lyrics.value = LyricsResult.Loading
        lyricsJob = viewModelScope.launch {
            _lyrics.value = safely { if (retry) lyricsRepo.retry(song) else lyricsRepo.load(song) }
        }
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
